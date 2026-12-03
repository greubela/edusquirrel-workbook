package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, SnapLanguage}
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.vm.conversion.project.{ArchiveLayout, ModuleEncoding, ModuleFormat, ModuleId, ModuleMeta, ModuleSplitting,
  ProgrammingProjectFormat, RawModule, RawProgram, SourceKind}
import it.evadid.vm.conversion.layer.{Pipeline, PipelineDiagnostic, PipelineLayer, PipelineMessage, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import scala.collection.immutable.VectorMap

/** Writing a program as a project (B.4 of the layered pipeline): every writer the format names writes the program
  * ([[LanguageWriter]]), then the layout selects their parts as modules — one module for a single file; one per class
  * or per part (classes of one format, global code) for an archive, each class in the format its
  * [[ArchiveLayout.classOverrides]] entry names. The result is Layer 0 ([[RawProgram]]), which
  * [[it.evadid.vm.conversion.ProgrammingStateConverter.writeProject]] packs.
  *
  * Writers keep detached scripts as `unused_code` functions of the global code, so [[ArchiveLayout.unusedCode]] has no
  * modules to place yet.
  */
object ProjectLayout {
  /** The writers' output for one program, by source kind, in the order the format names the kinds. */
  final case class Written(program: ProgrammingStateBeExpression, byKind: VectorMap[SourceKind, WrittenProgram])

  private[conversion] val writeInfo = PipelineStepInfo("write-parts", PipelineLayer.Writing, "Write the program's parts", "Die Teile des Programms schreiben")
  private val layoutInfo = PipelineStepInfo("project-layout", PipelineLayer.Writing, "Lay the parts out as modules", "Die Teile als Module anordnen")

  /** `program` as the modules of `format`, names spelled in `humanLanguage`. */
  def writing(format: ProgrammingProjectFormat, humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, RawProgram] =
    parts(format, humanLanguage).andThen(Pipeline.syncFromFunction(layoutInfo)(layout(format)))

  /** Each kind the format names, written by its writer. */
  def parts(format: ProgrammingProjectFormat, humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, Written] =
    Pipeline.syncFromFunction(writeInfo) { program =>
      val kinds = this.kinds(format)
      kinds.find(LanguageWriter.forKind(_).isEmpty) match {
        case Some(kind) => StepResult.Failed(unwritable(kind))
        case None => StepResult.Succeeded(Written(program,
          VectorMap.from(kinds.map(kind => kind -> LanguageWriter.forKind(kind).get.write(program, humanLanguage)))))
      }
    }

  def kinds(format: ProgrammingProjectFormat): Vector[SourceKind] = format match {
    case ProgrammingProjectFormat.SingleFile(module) => Vector(module.kind)
    case ProgrammingProjectFormat.Archive(layout) =>
      (layout.classes.kind +: layout.classOverrides.values.toVector.map(_.kind) :+ layout.globalCode.kind).distinct
  }

  /** The written parts laid out as `format`'s modules. */
  def layout(format: ProgrammingProjectFormat)(written: Written): StepResult[RawProgram] = format match {
    case ProgrammingProjectFormat.SingleFile(moduleFormat) =>
      val output = written.byKind(moduleFormat.kind)
      val module = RawModule(ModuleId.forKind(moduleFormat.kind), moduleFormat, writer(moduleFormat.kind).whole(output), output.meta)
      singleFile(RawProgram(Vector(module), written.program.availableDependencies))
    case ProgrammingProjectFormat.Archive(layout) => archive(layout, written)
  }

  private def writer(kind: SourceKind): LanguageWriter = LanguageWriter.forKind(kind).get

  private def failed(english: String, german: String): StepResult.Failed = StepResult.Failed(PipelineDiagnostic(PipelineMessage(english, german)))

  private def unwritable(kind: SourceKind): PipelineDiagnostic = kind match {
    case SourceKind.JavaStatements => PipelineDiagnostic(PipelineMessage(
      "Java loose code (.jsh) is not written yet; Java's global code is written as the compilation unit Main.java.",
      "Losen Java-Code (.jsh) schreibt noch kein Writer; Javas globaler Code wird als Übersetzungseinheit Main.java geschrieben."))
    case other => PipelineDiagnostic(PipelineMessage(s"No writer writes ${other.persistedName}.", s"Kein Writer schreibt ${other.persistedName}."))
  }

  /** Plain source holds no meta information or dependencies besides those its text implies: a single file drops them
    * with a warning, as the codec stores only annotated modules' ([[ModuleEncoding.Annotated]]).
    */
  private def singleFile(raw: RawProgram): StepResult[RawProgram] = {
    val module = raw.modules.head
    if module.format.encoding == ModuleEncoding.Annotated then StepResult.Succeeded(raw)
    else {
      val language = module.format.kind.language
      val implied = if language == SnapLanguage then raw.dependencies
        else KnownDependencies.detectedIn(module.text, language, ProgrammingEnvironment.all)
      val lostDependencies = raw.dependencies -- implied
      val warnings = Option.when(module.meta != ModuleMeta.empty)(PipelineDiagnostic(PipelineMessage(
        s"Plain .${module.format.fileExtension} source cannot keep the program's meta information (such as visibilities); write an annotated module to keep it.",
        s"Reiner .${module.format.fileExtension}-Quelltext kann die Metainformationen des Programms (etwa Sichtbarkeiten) nicht halten; ein annotiertes Modul behält sie."))).toVector ++
        Option.when(lostDependencies.nonEmpty)(PipelineDiagnostic(PipelineMessage(
          s"Plain source cannot list libraries its text does not call: ${names(lostDependencies)}.",
          s"Reiner Quelltext kann Bibliotheken, die er nicht aufruft, nicht angeben: ${names(lostDependencies)}.")))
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
        val warnings = Option.when(unknown.nonEmpty)(PipelineDiagnostic(PipelineMessage(
          s"The program has no class ${unknown.map(_.universalInterpretation()).toVector.sorted.mkString(", ")} to write in another format.",
          s"Das Programm hat keine Klasse ${unknown.map(_.universalInterpretation()).toVector.sorted.mkString(", ")}, die in einem anderen Format zu schreiben wäre."))).toVector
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
        val planned = classModules ++ global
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
}
