package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.conversion.ParsedProgram
import it.evadid.vm.conversion.dependencies.{JavaTurtleLibrary, KnownDependencies}
import it.evadid.vm.conversion.javacode.{JavaClassDef, JavaComment, JavaEmptyStatement, JavaImport, JavaPackage, JavaUnparsable}
import it.evadid.vm.conversion.project.{ArchiveLayout, ModuleEncoding, ModuleFormat, ModuleId, ModuleMeta, ModuleSplitting,
  ProgrammingProjectFormat, RawModule, RawProgram, SourceKind}
import it.evadid.vm.conversion.layer.{Pipeline, PipelineDiagnostic, PipelineLayer, PipelineMessage, PipelineResult, PipelineStepInfo, SourceText,
  StepResult, SyncPipeline}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation,
  ProgrammingStateSnapScalaModel}
import scala.collection.immutable.VectorMap
import scala.util.Try

/** Writing a program as a project (B.4 of the layered pipeline): a single file of the program's own kind holds it as
  * written ([[asWritten]]), a BlueJ project its Java classes as written ([[blueJ]]); otherwise every writer the format
  * names writes the program's shared tree ([[LanguageWriter]]), then the layout selects their parts as modules — one
  * module for a single file; one per class or per part (classes of one format, global code) for an archive, each class
  * in the format its [[ArchiveLayout.classOverrides]] entry names. The result is Layer 0 ([[RawProgram]]), which
  * [[it.evadid.vm.conversion.ProgrammingStateConverter.writeProject]] packs.
  *
  * An archive's writers write the unused code (detached scripts, the `unused_code` functions) apart
  * ([[LanguageWriter.writeWithUnusedCodeApart]]): it is the last module, in the format [[ArchiveLayout.unusedCode]]
  * names (`UnusedCode.java`, `unused_code.py`), or not written (with a warning) without one. A single file keeps it
  * as the functions.
  */
private[conversion] object ProjectLayout {
  /** The writers' output for one program, by source kind, in the order the format names the kinds. */
  private final case class Written(program: ProgrammingStateBeExpression, byKind: VectorMap[SourceKind, WrittenProgram])

  private[conversion] val writeInfo = PipelineStepInfo("write-parts", PipelineLayer.Writing, "Write the program's parts", "Die Teile des Programms schreiben")
  private val layoutInfo = PipelineStepInfo("project-layout", PipelineLayer.Writing, "Lay the parts out as modules", "Die Teile als Module anordnen")
  private val sourceInfo = PipelineStepInfo("project-source", PipelineLayer.Writing, "Take the program as written, else its shared tree",
    "Das Programm wie geschrieben nehmen, sonst seinen gemeinsamen Baum")
  private val blueJInfo = PipelineStepInfo("bluej-project", PipelineLayer.Writing, "Lay the classes out as a BlueJ project",
    "Die Klassen als BlueJ-Projekt anordnen")

  /** `program` as the modules of `format`, names spelled in `humanLanguage`. */
  def writing(format: ProgrammingProjectFormat, humanLanguage: HumanLanguage): SyncPipeline[ProgrammingState, RawProgram] = format match {
    case ProgrammingProjectFormat.BlueJ(_) => Pipeline.syncFromFunction(blueJInfo)(blueJ)
    case _ =>
      val source = Pipeline.syncFromFunction(sourceInfo)((program: ProgrammingState) => StepResult.Succeeded(asWritten(program, format).toLeft(shared(program))))
      val written = parts(format, humanLanguage).andThen(Pipeline.syncFromFunction(layoutInfo)(layout(format)))
      new SyncPipeline[ProgrammingState, RawProgram] {
        override val steps: Vector[PipelineStepInfo] = source.steps ++ written.steps
        override def apply(program: ProgrammingState): PipelineResult[RawProgram] = Pipeline.continue(source(program)) {
          case Left(raw) => PipelineResult.of(layoutInfo, singleFile(raw))
          case Right(tree) => written(tree)
        }
      }
  }

  /** Converter 2 of `program`: the shared tree the writers write. */
  private def shared(program: ProgrammingState): ProgrammingStateBeExpression = program match {
    case expression: ProgrammingStateBeExpression => expression
    case other => other.toBeExpression
  }

  /** `program` as the one module of a single file of its own kind, as written: a Java or Python state's text (trimmed,
    * ending in a line break), a Snap state's project; Eva's text is the shared tree's state
    * ([[ProgrammingState.serializer]]) of any program.
    */
  private def asWritten(program: ProgrammingState, format: ProgrammingProjectFormat): Option[RawProgram] = format match {
    case ProgrammingProjectFormat.SingleFile(module) =>
      def single(text: String, meta: ModuleMeta = ModuleMeta.empty) =
        RawProgram(Vector(RawModule(ModuleId.forKind(module.kind), module, text, meta)), program.availableDependencies)
      (program, module.kind) match {
        case (state: ProgrammingStateInternalRepresentation, kind) if state.raw.modules.head.format.kind == kind =>
          Some(single(state.text.trim + "\n", state.raw.modules.head.meta))
        case (state: ProgrammingStateSnapScalaModel, SourceKind.SnapProject) => Some(single(state.projectXml))
        case (_, SourceKind.EvaExpression) => Some(single(ProgrammingState.serializer.serialize(shared(program))))
        case _ => None
      }
    case _ => None
  }

  /** Each kind the format names, written by its writer. */
  private def parts(format: ProgrammingProjectFormat, humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, Written] =
    Pipeline.syncFromFunction(writeInfo) { program =>
      val kinds = this.kinds(format)
      def written(writer: LanguageWriter) = format match {
        case _: ProgrammingProjectFormat.Archive => writer.writeWithUnusedCodeApart(program, humanLanguage)
        case _ => writer.write(program, humanLanguage)
      }
      kinds.find(LanguageWriter.forKind(_).isEmpty) match {
        case Some(kind) => StepResult.Failed(unwritable(kind))
        case None => StepResult.Succeeded(Written(program, VectorMap.from(kinds.map(kind => kind -> written(LanguageWriter.forKind(kind).get)))))
      }
    }

  private def kinds(format: ProgrammingProjectFormat): Vector[SourceKind] = format match {
    case ProgrammingProjectFormat.SingleFile(module) => Vector(module.kind)
    case ProgrammingProjectFormat.Archive(layout) =>
      ((layout.classes.kind +: layout.classOverrides.values.toVector.map(_.kind) :+ layout.globalCode.kind) ++ layout.unusedCode.map(_.kind)).distinct
    case ProgrammingProjectFormat.BlueJ(_) => Vector(SourceKind.JavaCompilationUnit)
  }

  /** The written parts laid out as `format`'s modules. */
  private def layout(format: ProgrammingProjectFormat)(written: Written): StepResult[RawProgram] = format match {
    case ProgrammingProjectFormat.SingleFile(moduleFormat) =>
      val output = written.byKind(moduleFormat.kind)
      val module = RawModule(ModuleId.forKind(moduleFormat.kind), moduleFormat, writer(moduleFormat.kind).whole(output), output.meta)
      singleFile(RawProgram(Vector(module), written.program.availableDependencies))
    case ProgrammingProjectFormat.Archive(layout) => archive(layout, written)
    case ProgrammingProjectFormat.BlueJ(_) => blueJ(written.program)
  }

  private def writer(kind: SourceKind): LanguageWriter = LanguageWriter.forKind(kind).get

  private def failed(english: String, german: String): StepResult.Failed = StepResult.Failed(PipelineDiagnostic(PipelineMessage(english, german)))

  private def unwritable(kind: SourceKind): PipelineDiagnostic = kind match {
    case SourceKind.JavaStatements => PipelineDiagnostic(PipelineMessage(
      "Java loose code (.jsh) is not written yet; Java's global code is written as the compilation unit Main.java.",
      "Losen Java-Code (.jsh) schreibt noch kein Writer; Javas globaler Code wird als Übersetzungseinheit Main.java geschrieben."))
    case other => PipelineDiagnostic(PipelineMessage(s"No writer writes ${other.persistedName}.", s"Kein Writer schreibt ${other.persistedName}."))
  }

  /** Kinds whose text keeps the program's dependencies: Snap's project in its scene header
    * ([[it.evadid.vm.conversion.snapexpression.SnapMetaHeader]]), Eva's state in its JSON.
    */
  private val keepsDependencies = Set(SourceKind.SnapProject, SourceKind.EvaExpression)

  /** Plain source holds no meta information and no dependencies (text read without a context has none): a single file
    * drops them with a warning, as the codec stores only annotated modules' ([[ModuleEncoding.Annotated]]).
    */
  private def singleFile(raw: RawProgram): StepResult[RawProgram] = {
    val module = raw.modules.head
    if module.format.encoding == ModuleEncoding.Annotated then StepResult.Succeeded(raw)
    else {
      val lostDependencies = if keepsDependencies(module.format.kind) then Set.empty else raw.dependencies
      val warnings = Option.when(module.meta != ModuleMeta.empty)(PipelineDiagnostic(PipelineMessage(
        s"Plain .${module.format.fileExtension} source cannot keep the program's meta information (such as visibilities); write an annotated module to keep it.",
        s"Reiner .${module.format.fileExtension}-Quelltext kann die Metainformationen des Programms (etwa Sichtbarkeiten) nicht halten; ein annotiertes Modul behält sie."))).toVector ++
        Option.when(lostDependencies.nonEmpty)(PipelineDiagnostic(PipelineMessage(
          s"Plain source cannot keep the program's libraries: ${names(lostDependencies)}.",
          s"Reiner Quelltext kann die Bibliotheken des Programms nicht halten: ${names(lostDependencies)}.")))
      StepResult.Succeeded(RawProgram(Vector(module.copy(meta = ModuleMeta.empty)), Set.empty), warnings)
    }
  }

  private def names(dependencies: Set[it.evadid.vm.code.defining.BeDependency]): String =
    dependencies.map(_.structureName.universalInterpretation()).toVector.sorted.mkString(", ")

  private def archive(layout: ArchiveLayout, written: Written): StepResult[RawProgram] = {
    val kinds = written.byKind.keys.toVector
    if kinds.exists(!writer(_).splittable) then
      if kinds.size > 1 then failed(
        s"${kinds.filterNot(writer(_).splittable).map(_.persistedName).mkString(", ")} holds the whole program and cannot share it with other kinds.",
        s"${kinds.filterNot(writer(_).splittable).map(_.persistedName).mkString(", ")} enthält das ganze Programm und teilt es mit keiner anderen Art.")
      else {
        val output = written.byKind(layout.globalCode.kind)
        val stem = output.globalCode.fold("main")(_.fileStem)
        StepResult.Succeeded(RawProgram(Vector(RawModule(ModuleId(s"$stem.${layout.globalCode.fileExtension}"), layout.globalCode,
          writer(layout.globalCode.kind).whole(output), output.meta)), written.program.availableDependencies))
      }
    else {
      val classNames = written.byKind.values.map(_.classNames.toSet).toSet
      if classNames.size > 1 then failed(
        s"The writers of ${kinds.map(_.persistedName).mkString(", ")} write different classes (a class of static members only is module code in Python), so they cannot share one program.",
        s"Die Writer von ${kinds.map(_.persistedName).mkString(", ")} schreiben verschiedene Klassen (eine Klasse nur aus statischen Elementen ist in Python Modulcode) und können kein Programm teilen.")
      else {
        val reference = written.byKind(layout.classes.kind)
        val unknown = layout.classOverrides.keySet -- reference.classNames
        val unwritten = layout.unusedCode.isEmpty && written.byKind.values.exists(_.unusedCode.nonEmpty)
        val warnings = Option.when(unknown.nonEmpty)(PipelineDiagnostic(PipelineMessage(
          s"The program has no class ${unknown.map(_.universalInterpretation()).toVector.sorted.mkString(", ")} to write in another format.",
          s"Das Programm hat keine Klasse ${unknown.map(_.universalInterpretation()).toVector.sorted.mkString(", ")}, die in einem anderen Format zu schreiben wäre."))).toVector ++
          Option.when(unwritten)(PipelineDiagnostic(PipelineMessage(
            "The layout writes no unused code: the program's detached scripts are left out.",
            "Das Layout schreibt keinen ungenutzten Code: Die losen Skripte des Programms fehlen.")))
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
        val ids = uniqueIds(planned.map((stem, format, _) => s"$stem.${format.fileExtension}"))
        val modules = planned.zip(ids).map { case ((_, format, parts), id) =>
          RawModule(ModuleId(id), format, writer(format.kind).module(written.byKind(format.kind), parts))
        }
        StepResult.Succeeded(RawProgram(withMeta(modules, written), written.program.availableDependencies), warnings)
      }
    }
  }

  /** Each writer's meta information on its global code's module, else on its first module. */
  private def withMeta(modules: Vector[RawModule], written: Written): Vector[RawModule] =
    written.byKind.foldLeft(modules) { case (done, (kind, output)) =>
      val ofKind = done.indices.filter(done(_).format.kind == kind)
      val target = ofKind.find(index => output.globalCode.exists(part => done(index).id.path.startsWith(part.fileStem + "."))).orElse(ofKind.headOption)
      target.fold(done)(index => done.updated(index, done(index).copy(meta = output.meta)))
    }

  /** File names unique ignoring case (archives are unpacked on case-insensitive file systems): later duplicates get
    * `_2`, `_3`, … before their extension.
    */
  private def uniqueIds(paths: Vector[String]): Vector[String] = paths.foldLeft(Vector.empty[String]) { (done, path) =>
    val taken = done.map(_.toLowerCase(java.util.Locale.ROOT)).toSet
    val (stem, extension) = path.splitAt(path.lastIndexOf('.'))
    done :+ (Iterator.single(path) ++ Iterator.from(2).map(number => s"${stem}_$number$extension"))
      .find(candidate => !taken(candidate.toLowerCase(java.util.Locale.ROOT))).get
  }

  private val javaSource = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)

  /** A BlueJ project ([[ProgrammingProjectFormat.BlueJ]]) of `program`'s Java classes as written ([[classes]]); a
    * program of another language, or Java with loose code, is written as classes first (converter 3). Then a class
    * for each library the program requires (the turtle class with forwarding methods for the spellings it calls),
    * unless the program defines a class of that name: these libraries are the project's dependencies.
    */
  private def blueJ(program: ProgrammingState): StepResult[RawProgram] = {
    val structured = inClasses(program.toJavaState)
    val own = classes(structured)
    if own.isEmpty then failed("The program has no Java class to export.", "Das Programm hat keine Java-Klasse zum Exportieren.")
    else {
      val defined = own.map(_._1).toSet
      val turtleCalls = own.flatMap((_, text) => turtleCall.findAllMatchIn(text).map(_.group(1))).toSet
      val expression = Try(structured.toBeExpression.expression).orElse(Try(program.toBeExpression.expression)).toOption
      val libraries = expression.toVector.flatMap(KnownDependencies.requiredBy).flatMap { dependency =>
        val source = if dependency == KnownDependencies.turtle then Some(JavaTurtleLibrary.exportSource(turtleCalls)) else dependency.definition(Java)
        KnownDependencies.javaClass(dependency).zip(source).filterNot((name, _) => defined(name)).map((name, text) => (dependency, name, text.trim + "\n"))
      }
      StepResult.Succeeded(RawProgram((own ++ libraries.map((_, name, text) => name -> text)).map((name, text) =>
        RawModule(ModuleId(s"$name.${SourceKind.JavaCompilationUnit.extension}"), javaSource, text)), libraries.map(_._1).toSet))
    }
  }

  /** `state`, or, when it holds loose code (statements of `main` outside a class), the program written as classes. */
  private def inClasses(state: ProgrammingStateInternalRepresentation): ProgrammingStateInternalRepresentation = state.parsed match {
    case ParsedProgram.Java(read) if read.program.classDefinitions.flatMap(_.statements).exists {
        case _: JavaClassDef[?] | _: JavaImport[?] | _: JavaPackage[?] | _: JavaComment[?] | _: JavaEmptyStatement[?] | _: JavaUnparsable[?] => false
        case _ => true
      } => ProgrammingStateInternalRepresentation.of(state.toBeExpression, Java)
    case _ => state
  }

  /** The program's classes by name, each with every import of the program and the comments before it, without
    * `package` declarations: read from the program's Parsed tree, as its owners are. A class defined twice keeps both
    * definitions.
    */
  private def classes(structured: ProgrammingStateInternalRepresentation): Vector[(String, String)] = structured.parsed match {
    case ParsedProgram.Java(read) => read.program.classDefinitions.flatMap { unit =>
      val text = read.textOf(unit)
      val imports = unit.statements.collect { case value: JavaImport[?] => value.span.text(text).trim.replaceAll("\\s+", " ") }.distinct
      val declarations = unit.statements.collect { case value @ (_: JavaImport[?] | _: JavaPackage[?]) => value.span }
      val owners = unit.statements.collect { case owner: JavaClassDef[?] => owner }
      owners.zip(0 +: owners.map(_.span.end)).map { (owner, from) =>
        val preamble = SourceText.remove(text.substring(from, owner.span.start), declarations
          .filter(span => from <= span.start && span.end <= owner.span.start).map(span => (span.start - from, span.end - from)))
        val comments = preamble.linesIterator.filterNot(_.trim.isEmpty).mkString("\n")
        val header = Seq(imports.mkString("\n"), comments).filter(_.nonEmpty).mkString("\n\n")
        // The last class keeps the text after it, as its owner does.
        val body = text.substring(owner.span.start, if owner eq owners.last then text.length else owner.span.end).trim
        owner.name -> ((if header.isEmpty then body else s"$header\n\n$body") + "\n")
      }
    }.foldLeft(Vector.empty[(String, String)]) { (files, file) =>
      files.indexWhere(_._1 == file._1) match {
        case -1 => files :+ file
        case index => files.updated(index, files(index)._1 -> (files(index)._2 + "\n" + file._2))
      }
    }
    case ParsedProgram.Python(_) => Vector.empty
  }

  private val turtleCall = """\bTurtle\s*\.\s*([A-Za-z_]\w*)\s*\(""".r
}
