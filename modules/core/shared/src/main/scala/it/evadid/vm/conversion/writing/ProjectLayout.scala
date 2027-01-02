package it.evadid.vm.conversion.writing

import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.{AtomarModules, ParsedProgram, ProgrammingStateConverter}
import it.evadid.vm.conversion.dependencies.{LibraryFilesUsed, RobotStartWorld}
import it.evadid.vm.conversion.javacode.{JavaClassDef, JavaComment, JavaEmptyStatement, JavaFrontend, JavaImport, JavaPackage, JavaUnparsable}
import it.evadid.vm.conversion.project.{
  ArchiveLayout, ModuleEncoding, ModuleFormat, ModuleId, ModuleIdPathBased, ModuleSplitting,
  ProgrammingProjectFormat, ProjectCodec, ProjectError, TextBasedProgramModule, RawProgram, SourceKind
}
import it.evadid.vm.conversion.layer.{Pipeline, PipelineLayer, Messages, PipelineResult, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.state.{
  ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased,
  ProgrammingStateSnapStructured
}
import scala.collection.immutable.VectorMap
import it.evadid.vm.code.defining.BeDependency
import java.time.Instant

/** Writing a program as a project (B.4 of the layered pipeline): a single file of the program's own kind holds it as
  * written ([[asWritten]]), a BlueJ project its Java classes as written ([[blueJ]]), a Python folder its modules ([[pythonFolder]]); otherwise every writer the format
  * names writes the program's shared tree ([[LanguageWriter]]), then the layout selects their parts as modules — one
  * module for a single file; one per class or per part (classes of one format, global code) for an archive, each class
  * in the format its [[ArchiveLayout.classOverrides]] entry names. The result is Layer 0 ([[RawProgram]]), which
  * [[it.evadid.vm.conversion.ProgrammingStateConverter.writeProject]] packs.
  *
  * An archive's writers write the unused code (detached scripts, the `unused_code` functions) apart
  * ([[LanguageWriter.writeWithUnusedCodeApart]]): it is the last module, in the format [[ArchiveLayout.unusedCode]]
  * names (`UnusedCode.java`, `UnusedCode.jsh`, `unused_code.py`), or not written (with a warning) without one. A single file keeps it
  * as the functions.
  */
private[conversion] object ProjectLayout {
  /** The writers' output for one program, by source kind, in the order the format names the kinds. */
  private final case class Written(program: ProgrammingStateBeExpression, byKind: VectorMap[SourceKind, WrittenProgram])

  private val writeInfo = PipelineStepInfo("write-parts", PipelineLayer.Writing)
  private val layoutInfo = PipelineStepInfo("project-layout", PipelineLayer.Writing)
  private val sourceInfo = PipelineStepInfo("project-source", PipelineLayer.Writing)
  private val blueJInfo = PipelineStepInfo("bluej-project", PipelineLayer.Writing)
  private val pythonFolderInfo = PipelineStepInfo("python-folder", PipelineLayer.Writing)

  /** `program` as the modules of `format`, names spelled in `humanLanguage`; the files of its libraries start from `inputs`
    * ([[RobotStartWorld]]).
    */
  def writing(format: ProgrammingProjectFormat, humanLanguage: HumanLanguage, inputs: ModuleInputs = ModuleInputs.none): SyncPipeline[ProgrammingState, RawProgram] = format match {
    case ProgrammingProjectFormat.BlueJ(_) => Pipeline.syncFromFunction(blueJInfo)(blueJ(_, inputs))
    case ProgrammingProjectFormat.PythonFolder(_) => Pipeline.syncFromFunction(pythonFolderInfo)(program => StepResult.Succeeded(pythonFolder(program, inputs)))
    case _ =>
      val source = Pipeline.syncFromFunction(sourceInfo)((program: ProgrammingState) => StepResult.Succeeded(asWritten(program, format).toLeft(shared(program))))
      val written = parts(format, humanLanguage).andThen(Pipeline.syncFromFunction(layoutInfo)(layout(format, inputs)))
      new SyncPipeline[ProgrammingState, RawProgram] {
        override val steps: Vector[PipelineStepInfo] = source.steps ++ written.steps

        override def apply(program: ProgrammingState): PipelineResult[RawProgram] = Pipeline.continue(source(program)) {
          case Left(raw) => PipelineResult.of(layoutInfo, singleFile(raw))
          case Right(tree) => written(tree)
        }
      }
  }

  private val packInfo = PipelineStepInfo("write-project-bytes", PipelineLayer.Writing)

  /** Laid out modules packed as the bytes of `format` ([[ProjectCodec.writeProject]]), an archive's entries modified at
    * `modified`; a [[ProjectError]] fails the step, its reason (English, as storage states it) in a localized message.
    */
  def packing(format: ProgrammingProjectFormat, modified: Instant): SyncPipeline[RawProgram, Array[Byte]] =
    Pipeline.syncFromFunction(packInfo) { (raw: RawProgram) =>
      try StepResult.Succeeded(ProjectCodec.writeProject(raw, format, modified))
      catch {
        case error: ProjectError => StepResult.Failed(Diagnostic.failure(DiagnosticKind.Notice, Messages("ProjectNotPacked", Messages.code(error.message))))
      }
    }

  /** Converter 2 of `program`: the shared tree the writers write. */
  private def shared(program: ProgrammingState): ProgrammingStateBeExpression = program match {
    case expression: ProgrammingStateBeExpression => expression
    case other => other.toBeExpression
  }

  /** `program` as the one module of a single file of its own kind, as written: a Java or Python module's text (trimmed,
    * ending in a line break), a Snap state's project; Eva's text is the shared tree's state
    * ([[ProgrammingState.serializer]]) of any program.
    */
  private def asWritten(program: ProgrammingState, format: ProgrammingProjectFormat): Option[RawProgram] = format match {
    case ProgrammingProjectFormat.SingleFile(module) =>
      def single(text: String) =
        RawProgram.of(TextBasedProgramModule(ModuleId.forKind(module.kind), module, text), dependencies = program.availableDependencies)

      val ownText = program match {
        case state: ProgrammingStateTextBased => state.singleModules match {
          case Vector(only) if only.module.format.kind == module.kind => Some(only.text)
          case _ => None
        }
        case _ => None
      }
      ownText.map(text => single(text.trim + "\n")).orElse((program, module.kind) match {
        case (state: ProgrammingStateSnapStructured, SourceKind.SnapProject) => Some(single(state.projectXml))
        case (_, SourceKind.EvaExpression) => Some(single(ProgrammingState.serializer.serialize(shared(program))))
        case _ => None
      })
    case _ => None
  }

  /** Each kind the format names, written by its writer, reporting what each writer's patterns changed. */
  private def parts(format: ProgrammingProjectFormat, humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, Written] =
    Pipeline.syncFromFunction(writeInfo) { program =>
      val kinds = this.kinds(format)

      def written(writer: LanguageWriter) =
        writer.written(humanLanguage, unusedCodeApart = format.isInstanceOf[ProgrammingProjectFormat.Archive])(program)

      kinds.find(LanguageWriter.forKind(_).isEmpty) match {
        case Some(kind) => StepResult.Failed(unwritable(kind))
        case None =>
          val results = kinds.map(kind => kind -> written(LanguageWriter.forKind(kind).get))
          StepResult.Succeeded(Written(program, VectorMap.from(results.map((kind, result) => kind -> result.orThrow))),
            results.flatMap(_._2.diagnostics))
      }
    }

  private def kinds(format: ProgrammingProjectFormat): Vector[SourceKind] = format match {
    case ProgrammingProjectFormat.SingleFile(module) => Vector(module.kind)
    case ProgrammingProjectFormat.Archive(layout) =>
      ((layout.classes.kind +: layout.classOverrides.values.toVector.map(_.kind) :+ layout.globalCode.kind) ++ layout.unusedCode.map(_.kind)).distinct
    case ProgrammingProjectFormat.BlueJ(_) => Vector(SourceKind.JavaCompilationUnit)
    case ProgrammingProjectFormat.PythonFolder(_) => Vector(SourceKind.PythonModule)
  }

  /** The written parts laid out as `format`'s modules. */
  private def layout(format: ProgrammingProjectFormat, inputs: ModuleInputs)(written: Written): StepResult[RawProgram] = format match {
    case ProgrammingProjectFormat.SingleFile(moduleFormat) =>
      val output = written.byKind(moduleFormat.kind)
      val module = TextBasedProgramModule(ModuleId.forKind(moduleFormat.kind), moduleFormat, writer(moduleFormat.kind).whole(output))
      singleFile(RawProgram.of(module, dependencies = written.program.availableDependencies))
    case ProgrammingProjectFormat.Archive(layout) => archive(layout, written)
    case ProgrammingProjectFormat.BlueJ(_) => blueJ(written.program, inputs)
    case ProgrammingProjectFormat.PythonFolder(_) => StepResult.Succeeded(pythonFolder(written.program, inputs))
  }

  private def writer(kind: SourceKind): LanguageWriter = LanguageWriter.forKind(kind).get

  private def failed(message: MessageText): StepResult.Failed = StepResult.Failed(Diagnostic.failure(DiagnosticKind.Notice, message))

  private def unwritable(kind: SourceKind): Diagnostic =
    Diagnostic.failure(DiagnosticKind.Notice, Messages("NoWriter", Messages.code(upickle.default.writeJs(kind).str)))

  /** Kinds whose text keeps the program's dependencies: Snap's project in its scene header
    * ([[it.evadid.vm.conversion.snapcode.SnapMetaHeader]]), Eva's state in its JSON.
    */
  private val keepsDependencies = Set(SourceKind.SnapProject, SourceKind.EvaExpression)

  /** Plain source holds no dependencies (text read without a context has none): a single file drops them with a
    * warning, as the codec stores only annotated modules' ([[ModuleEncoding.Annotated]]).
    */
  private def singleFile(raw: RawProgram): StepResult[RawProgram] = {
    val module = raw.modules.head
    if module.format.encoding == ModuleEncoding.Annotated then StepResult.Succeeded(raw)
    else {
      val lostDependencies = if keepsDependencies(module.format.kind) then Set.empty else raw.dependencies
      val warnings = Option.when(lostDependencies.nonEmpty)(Diagnostic.notice(Messages("LibrariesLost", Messages.code(names(lostDependencies))))).toVector
      StepResult.Succeeded(RawProgram.of(module), warnings)
    }
  }

  private def names(dependencies: Set[BeDependency]): String =
    dependencies.map(_.structureName.universalInterpretation()).toVector.sorted.mkString(", ")

  private def archive(layout: ArchiveLayout, written: Written): StepResult[RawProgram] = {
    val kinds = written.byKind.keys.toVector
    if kinds.exists(!writer(_).splittable) then
      if kinds.size > 1 then failed(Messages("WholeProgramKinds", Messages.code(kinds.filterNot(writer(_).splittable).map(upickle.default.writeJs(_).str).mkString(", "))))
      else {
        val output = written.byKind(layout.globalCode.kind)
        val stem = output.globalCode.fold("main")(_.fileStem)
        StepResult.Succeeded(RawProgram.of(TextBasedProgramModule(ModuleIdPathBased(s"$stem.${layout.globalCode.fileExtension}"), layout.globalCode,
          writer(layout.globalCode.kind).whole(output)), dependencies = written.program.availableDependencies))
      }
    else {
      val classNames = written.byKind.values.map(_.classNames.toSet).toSet
      if classNames.size > 1 then failed(Messages("WritersDiffer", Messages.code(kinds.map(upickle.default.writeJs(_).str).mkString(", "))))
      else {
        val reference = written.byKind(layout.classes.kind)
        val unknown = layout.classOverrides.keySet -- reference.classNames
        val unwritten = layout.unusedCode.isEmpty && written.byKind.values.exists(_.unusedCode.nonEmpty)
        val warnings = Option.when(unknown.nonEmpty)(Diagnostic.notice(Messages("NoClassToWrite", Messages.code(unknown.map(_.universalInterpretation()).toVector.sorted.mkString(", "))))).toVector ++
          Option.when(unwritten)(Diagnostic.notice(Messages("DetachedScriptsLeftOut")))
        val classes = reference.classNames.map { name =>
          val format = layout.classOverrides.getOrElse(name, layout.classes)
          format -> written.byKind(format.kind).parts.find(_.role == PartRole.ClassDefinition(name)).get
        }
        val classModules = layout.splitting match {
          case ModuleSplitting.OneModulePerClass => classes.map((format, part) => (part.fileStem, format, Vector(part)))
          case ModuleSplitting.OneModulePerPart =>
            classes.map(_._1).distinct.map(format => ("classes", format, classes.filter(_._1 == format).map(_._2)))
        }
        val global = written.byKind(layout.globalCode.kind).globalCode.map(part => (part.fileStem, layout.globalCode, Vector(part)))
        val unused = layout.unusedCode.flatMap(format => written.byKind(format.kind).unusedCode.map(part => (part.fileStem, format, Vector(part))))
        val planned = classModules ++ global ++ unused
        val ids = ModuleId.unique(planned.map((stem, format, _) => s"$stem.${format.fileExtension}"))
        val modules = planned.zip(ids).map { case ((_, format, parts), id) =>
          TextBasedProgramModule(ModuleIdPathBased(id), format, writer(format.kind).module(written.byKind(format.kind), parts))
        }
        RawProgram.fromModules(modules, written.program.availableDependencies).fold[StepResult[RawProgram]](
          failed(Messages("NothingToWrite")))(StepResult.Succeeded(_, warnings))
      }
    }
  }

  private val javaSource = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)

  /** A BlueJ project ([[ProgrammingProjectFormat.BlueJ]]) of `program`'s Java classes as written ([[classes]]); a
    * program of another language, or Java with loose code, is written as classes first (converter 3). Then the
    * libraries' files ([[withLibraryFiles]]).
    */
  private def blueJ(program: ProgrammingState, inputs: ModuleInputs): StepResult[RawProgram] =
    withLibraryFiles(classes(inClasses(program.toJavaState)).map((name, text) =>
      TextBasedProgramModule(ModuleIdPathBased(s"$name.${SourceKind.JavaCompilationUnit.extension}"), javaSource, text)), Java, inputs)
      .fold[StepResult[RawProgram]](failed(Messages("NoJavaClassToExport")))(StepResult.Succeeded(_))

  /** A folder of `program`'s Python modules as written ([[ProgrammingProjectFormat.PythonFolder]]), each ending in a line
    * break, with the libraries' files ([[withLibraryFiles]]); a program of another language is written as Python first
    * (converter 3).
    */
  def pythonFolder(program: ProgrammingState, inputs: ModuleInputs = ModuleInputs.none): RawProgram = {
    val written = program.toPythonState.raw
    withLibraryFiles(written.modules.map(module => module.copy(id = ModuleIdPathBased(module.id.fileName(module.format.kind)), text = module.text.trim + "\n")), Python, inputs)
      .getOrElse(written)
  }

  /** `own`, a program's modules in `language`, with the libraries' files they use beside them
    * ([[LibraryFilesUsed.delivered]]), unless the program has a file of that name; these libraries are the project's
    * dependencies. The start world among them is that of `inputs` ([[RobotStartWorld.startingIn]]). None without a module
    * of its own.
    */
  private def withLibraryFiles(own: Vector[TextBasedProgramModule], language: ProgrammingLanguage, inputs: ModuleInputs): Option[RawProgram] = {
    val files = LibraryFilesUsed.delivered(own.map(_.text), language).filterNot(file => own.exists(_.id.importedAs.contains(file.name)))
    Option.when(own.nonEmpty)(own ++ SourceKind.ofText(language).toVector.flatMap(kind => files.map(RobotStartWorld.startingIn(_, inputs)).map(file =>
      TextBasedProgramModule(ModuleIdPathBased(s"${file.name}.${kind.extension}"), ModuleFormat(kind, ModuleEncoding.Source), file.text.trim + "\n"))))
      .flatMap(RawProgram.fromModules(_, files.flatMap(LibraryFilesUsed.libraryOf).toSet))
  }

  /** `state`, or, when it holds loose code (statements of `main` outside a class), the program written as classes. */
  private def inClasses(state: ProgrammingStateTextBased): ProgrammingStateTextBased =
    if state.parsed.of(JavaFrontend).exists(_.program.classDefinitions.flatMap(_.statements).exists {
      case _: JavaClassDef[?] | _: JavaImport[?] | _: JavaPackage[?] | _: JavaComment[?] | _: JavaEmptyStatement[?] | _: JavaUnparsable[?] => false
      case _ => true
    }) then ProgrammingStateTextBased.of(state.toBeExpression, Java)
    else state

  /** The program's classes by name, each as its module's atomic module holds it ([[AtomarModules.split]]: as written,
    * with the module's imports and the comments before it), without `package` declarations. A class defined twice keeps
    * both definitions.
    */
  private def classes(structured: ProgrammingStateTextBased): Vector[(String, String)] =
    structured.modules.flatMap(module => AtomarModules.split(module, keepPackage = false).toVector.flatMap(_.classes))
      .map(found => found.name -> found.text).foldLeft(Vector.empty[(String, String)]) { (files, file) =>
        files.indexWhere(_._1 == file._1) match {
          case -1 => files :+ file
          case index => files.updated(index, files(index)._1 -> (files(index)._2 + "\n" + file._2))
        }
      }
}
