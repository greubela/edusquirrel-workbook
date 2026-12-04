package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, HumanLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineLayer, PipelineMessage, PipelineResult, PipelineStepInfo}
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, RawProgram, SourceKind}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation,
  ProgrammingStateSnapScalaModel}

import scala.concurrent.{ExecutionContext, Future}

/** Importing a program into an answer from outside the editor: a project file or pasted text, read as Layer 0
  * ([[ProgrammingStateConverter.readProject]], [[ProgrammingStateConverter.readText]]), then made a state by the
  * converters with the answer's libraries and converted to the answer's language as a language switch converts
  * ([[ProgrammingStateConverter.convertToLanguage]]). Nothing here writes the answer: [[ProgramImport.Plan]] says what
  * an import would write.
  */
object ProgramImport {
  /** What importing a program does: the `language` it is read in, its `reading` (the state with the answer's libraries,
    * or why it does not read), the parts that reading keeps without a shared form (Java and Python text), the libraries
    * it uses that the answer does not depend on (`notAllowed`: reported, never added), and, for the answer's language
    * `target`, the answer to write (`converted`) with what converting does (`conversion`, as a language tab reports it)
    * and the relevant patterns reading applies (`changes`).
    */
  final case class Plan(language: ProgrammingLanguage, reading: PipelineResult[ProgrammingState], unsupported: Vector[UnsupportedPart],
      notAllowed: Set[BeDependency], target: ProgrammingLanguage, converted: PipelineResult[ProgrammingState],
      conversion: TargetConversion, changes: Vector[ConversionChange]) {
    /** The answer an import writes; none when the program does not read or does not convert to `target`. */
    def answer: Option[ProgrammingState] = converted.toOption
  }

  /** The languages pasted text can be read in, in the order the import offers them. */
  val textLanguages: Vector[ProgrammingLanguage] = Vector(Java, Python, SnapLanguage)

  private def kind(language: ProgrammingLanguage): SourceKind = language match {
    case Java => SourceKind.JavaCompilationUnit
    case Python => SourceKind.PythonModule
    case SnapLanguage => SourceKind.SnapProject
    case other => throw IllegalArgumentException(s"Text in $other cannot be imported.")
  }

  /** `text` as a program of one module in `language` (one of [[textLanguages]]). */
  def text(text: String, language: ProgrammingLanguage): RawProgram = ProgrammingStateConverter.readText(text, kind(language))

  /** The language `text` reads best in:
    *  - text starting with `<` whose XML holds a Snap project ([[ProgrammingStateConverter.readState]]) is Snap;
    *  - otherwise Java or Python, whichever parse leaves the fewest unparsable nodes: the text as converter 1 reads it
    *    (trimmed, Python's empty blocks with `pass`), parsed by the language's parse step, its Parsed layer's nodes the
    *    grammar cannot read counted ([[ProgrammingStateConverter.source]], `unreadable`); later layers (parts without
    *    a shared form) do not count;
    *  - ties (blank text, or text neither grammar reads better) go to `preferred` (the answer's language) if it is Java
    *    or Python, then to Java.
    * Every text parses in the tolerant grammars, so whether parsing fails decides nothing on its own.
    */
  def detect(text: String, preferred: ProgrammingLanguage): ProgrammingLanguage = {
    def snap = text.trim.startsWith("<") && ProgrammingStateConverter.readState(text, SnapLanguage).toOption.exists {
      case project: ProgrammingStateSnapScalaModel => project.model.project.nonEmpty
      case _ => false
    }
    def unparsable(language: ProgrammingLanguage): Int = ProgrammingStateConverter.readState(text, language).toOption match {
      case Some(state: ProgrammingStateInternalRepresentation) => ProgrammingStateConverter.source(state.text, language).unreadable.size
      case _ => Int.MaxValue
    }
    if snap then SnapLanguage
    else (preferred +: Vector(Java, Python)).distinct.filter(Set(Java, Python)).minBy(unparsable)
  }

  private val fileInfo = PipelineStepInfo("import-file", PipelineLayer.Raw, "Read the imported file", "Die importierte Datei lesen")

  /** The file `name` with `bytes` as Layer 0, in the format its name gives ([[ProgrammingProjectFormat.forFileName]]):
    * a ZIP is read as a BlueJ project, which also reads an archive with its manifest at the root; Left why it cannot be
    * read (an unknown extension, or the storage error).
    */
  def readFile(name: String, bytes: Array[Byte])(using ExecutionContext): Future[Either[LanguageMap[HumanLanguage], RawProgram]] =
    ProgrammingProjectFormat.forFileName(name) match {
      case None => Future.successful(Left(PipelineMessage(
        s"$name cannot be imported: only .java, .py, Snap .xml, .evacode and .zip projects (BlueJ or downloaded) can.",
        s"$name lässt sich nicht importieren: nur .java-, .py-, Snap-.xml-, .evacode- und .zip-Projekte (BlueJ oder heruntergeladen).")))
      case Some(format) =>
        val reading = format match {
          case _: ProgrammingProjectFormat.Archive => ProgrammingProjectFormat.BlueJ(name)
          case other => other
        }
        ProgrammingStateConverter.readProject(bytes, reading).map(_.left.map(error =>
          PipelineMessage(s"$name cannot be read: ${error.message}", s"$name lässt sich nicht lesen: ${error.message}")))
    }

  /** What importing `raw` into an answer in `target` depending on `allowed` does. One Java compilation unit, Python
    * module or Snap project is read by converter 1 ([[ProgrammingStateConverter.readState]]) with its meta information;
    * other programs (several modules, Java's loose code `.jsh`, which no state holds, Eva's tree) by the reading route
    * to the shared tree ([[ProgrammingStateConverter.toBeExpression]]), Java modules holding a library's class verbatim (a downloaded project's `Turtle`) left out as that library, as
    * converter 1 leaves such classes out. The state depends on `allowed` only: libraries the program holds or calls
    * ([[ProgrammingStateConverter.calledLibraries]]) beyond them are `notAllowed`.
    */
  def plan(raw: RawProgram, allowed: Set[BeDependency], target: ProgrammingLanguage): Plan = {
    val (libraryModules, modules) = raw.modules.partition(module => module.format.kind == SourceKind.JavaCompilationUnit &&
      KnownDependencies.ofJavaDefinition(module.text).nonEmpty)
    val held = raw.dependencies ++ libraryModules.flatMap(module => KnownDependencies.ofJavaDefinition(module.text))
    val program = RawProgram(modules, allowed)
    val language = program.languages.toVector match {
      case Vector(only) => only
      case _ => EvaLanguage
    }
    val reading: PipelineResult[ProgrammingState] = modules match {
      case Vector(module) if Set(SourceKind.JavaCompilationUnit, SourceKind.PythonModule, SourceKind.SnapProject)(module.format.kind) =>
        ProgrammingStateConverter.readState(module.text, module.format.kind.language, allowed, module.meta)
      case Vector(module) if module.format.kind == SourceKind.EvaExpression =>
        ProgrammingState.serializer.tryDeserialize(module.text).fold(error => PipelineResult.Failed(fileInfo,
          PipelineDiagnostic(PipelineMessage(s"The Eva program cannot be read: ${error.msg}",
            s"Das Eva-Programm lässt sich nicht lesen: ${error.msg}"))), PipelineResult.Succeeded(_))
      case Vector() => PipelineResult.Failed(fileInfo, PipelineDiagnostic(PipelineMessage("The import holds no program.",
        "Der Import enthält kein Programm.")))
      case _ => ProgrammingStateConverter.toBeExpression(program)
    }
    val read = reading.toOption
    val text = read.collect { case state: ProgrammingStateInternalRepresentation => state.raw }
    val called = ProgrammingStateConverter.calledLibraries(text.getOrElse(program))
    val notAllowed = (held ++ called ++ read.fold(Set.empty)(_.availableDependencies)) -- allowed
    val limited = reading.map(limitedTo(_, allowed))
    val converted = limited.toOption.fold(limited)(ProgrammingStateConverter.convertToLanguage(_, target))
    val (conversion, changes) = limited.toOption match {
      case Some(state) =>
        val analysis = ProgrammingStateConverter.conversionAnalysis(state, Seq(target))
        (analysis.targets(target), analysis.reading)
      case None => (ConversionAnalysis.target(limited, Map.empty), Vector.empty)
    }
    Plan(language, limited, text.fold(Vector.empty)(ProgrammingStateConverter.unsupportedParts), notAllowed, target, converted,
      conversion, changes)
  }

  /** `state` depending on exactly `allowed`. */
  private def limitedTo(state: ProgrammingState, allowed: Set[BeDependency]): ProgrammingState = state match {
    case program: ProgrammingStateBeExpression => program.copy(availableDependencies = allowed)
    case snap: ProgrammingStateSnapScalaModel => snap.copy(metaInformation = snap.metaInformation.copy(availableDependencies = allowed))
    case text: ProgrammingStateInternalRepresentation => text.copy(raw = text.raw.copy(dependencies = allowed))
  }
}
