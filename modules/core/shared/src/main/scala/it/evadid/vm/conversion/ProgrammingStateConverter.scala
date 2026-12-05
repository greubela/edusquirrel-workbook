package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency, BeUnknownDependency}
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.layer.{LayerPatterns, Pipeline, PipelineDiagnostic, PipelineDiagnosticKind, PipelineLayer, PipelineMessage, PipelineResult,
  PipelineStepInfo, SourceSpan, StepResult, StructurePath}
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.snapcode.{SnapFrontend, SnapWriter}
import it.evadid.vm.conversion.project.*
import it.evadid.vm.conversion.views.ExternalUmlClasses
import it.evadid.vm.conversion.writing.{LanguageWriter, ProjectLayout, WrittenProgram}
import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased,
  SnapStateMetaInformation}
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** The public entry point of conversions: Layer 0 I/O, reading a program's modules to the shared tree, writing it back,
  * and read-only views of fixed layers. Reading is cached per program behind it; a program binds its library calls to its
  * own dependencies.
  */
object ProgrammingStateConverter {
  /** The bytes of `format` as Layer 0, the counterpart of [[writeProject]]; malformed input is a Left, never a failed
    * Future.
    */
  def readProject(bytes: Array[Byte], format: ProgrammingProjectFormat)(using ExecutionContext): Future[Either[ProjectError, RawProgram]] =
    ProjectCodec.readProject(bytes, format)

  /** `text` as the one module of `kind`, a program depending on `dependencies`. */
  def readText(text: String, kind: SourceKind, dependencies: Set[BeDependency] = Set.empty): RawProgram =
    RawProgram.single(text, kind, dependencies)

  /** `raw` as the bytes of `format`, an archive's entries modified at `modified`.
    * @throws ProjectError when `format` cannot store `raw`
    */
  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat, modified: Instant = ProjectCodec.fixedTime): Array[Byte] =
    ProjectCodec.writeProject(raw, format, modified)

  /** `program` as the modules of `format` ([[ProjectLayout]]: a single file of its own kind or a BlueJ project holds
    * its text as written, other formats its shared tree as the writers write it), names spelled in `humanLanguage`.
    */
  def toRaw(program: ProgrammingState, format: ProgrammingProjectFormat, humanLanguage: HumanLanguage = English): PipelineResult[RawProgram] =
    ProjectLayout.writing(format, humanLanguage)(program)

  /** `program` as the bytes of `format`: [[toRaw]], then [[writeProject]]; a [[ProjectError]] fails the packing step,
    * its reason (English, as storage states it) in a localized message.
    */
  def toBytes(program: ProgrammingState, format: ProgrammingProjectFormat, humanLanguage: HumanLanguage = English,
      modified: Instant = ProjectCodec.fixedTime): PipelineResult[Array[Byte]] =
    ProjectLayout.writing(format, humanLanguage).andThen(Pipeline.syncFromFunction(PipelineStepInfo("write-project-bytes", PipelineLayer.Writing,
      "Pack the project", "Das Projekt packen")) { (raw: RawProgram) =>
      try StepResult.Succeeded(writeProject(raw, format, modified))
      catch {
        case error: ProjectError => StepResult.Failed(PipelineDiagnostic.fromException(error).copy(message = PipelineMessage(
          s"The project cannot be packed: ${error.message}", s"Das Projekt lässt sich nicht packen: ${error.message}")))
      }
    })(program)

  /** Layer 1: a state of Java or of Python modules as written, by its frontend's parse step (each module's tree cached
    * by its text): what a [[ProgrammingStateTextBased]] holds besides its text.
    */
  def parse(state: ProgrammingStateTextBased): PipelineResult[ParsedProgram] = Pipelines.parse(state.raw)

  private val stateInfo = PipelineStepInfo("state-language", PipelineLayer.Raw, "Take the program's language", "Die Sprache des Programms nehmen")

  /** Converter 1, the one route from text to a state, keeping the reading's diagnostics
    * ([[it.evadid.workbook.interactions.programming.state.ProgrammingState.fromRaw]] throws its failure). Java and
    * Python: `typed` read by the language's parse step as the program's only module; the text is trimmed and
    * Python's block headers without a body receive `pass`, as students type them; a blank text is the empty program
    * ([[ProgrammingStateTextBased.emptyProgramText]]). Its libraries are `dependencies` (the text's context,
    * e.g. the exercise's) and, for Java, those whose verbatim classes it holds (the `Turtle` of a downloaded project):
    * such classes leave the text, as they are the library's, not the program's; edited copies stay the program's.
    * Libraries the text calls are not added ([[calledLibraries]]). Snap XML is its project, read by Snap's step that
    * reads a program's Snap module too ([[SnapFrontend.readXml]]); other languages have no state.
    */
  def readState(typed: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty)
      : PipelineResult[ProgrammingState] = language match {
    case AppLanguage.Java | AppLanguage.Python =>
      val text = if typed.trim.isEmpty then ProgrammingStateTextBased.emptyProgramText(language)
        else if language == AppLanguage.Python then pythoncode.PythonEmptyBodies.filled(typed).trim else typed.trim
      def state(program: String, libraries: Set[BeDependency]) = ProgrammingStateTextBased.single(language, program,
        dependencies ++ libraries)
      val read = ProgrammingStateTextBased.single(language, text, dependencies)
      Pipeline.continue(parse(read)) {
        case ParsedProgram.Java(parsed) =>
          val (program, libraries) = javacode.JavaLibraryClasses.removed(parsed)
          PipelineResult.Succeeded(state(program, libraries))
        case ParsedProgram.Python(_) => PipelineResult.Succeeded(state(text, Set.empty))
      }
    case AppLanguage.SnapLanguage => SnapFrontend.readXml(dependencies)(typed)
    case other => PipelineResult.Failed(stateInfo, PipelineDiagnostic(PipelineMessage(s"$other source has no programming state.",
      s"$other-Quelltext hat keinen Programmzustand.")))
  }

  /** Converter 1 generalised: `convertible`, which is no state yet (raw text and modules, an answer of the version
    * deployed for the GdP course, an editor's state with drafts), as a state of `language` depending on `dependencies`,
    * with what converting reports and the dependencies it yields ([[ConvertedState]]); kept per input. Raw text is read
    * by [[readState]] module by module (Java and Python modules stay text, other programs of several modules or `.jsh`
    * are read to the shared tree, an Eva module is the state it serializes; [[ConvertibleReading]]), a deployed answer
    * from its plain text, an editor's drafts committed as a forced commit; another language is reached by
    * [[convertToLanguage]].
    */
  def convert(convertible: it.evadid.workbook.interactions.programming.state.ConvertibleToProgrammingState, language: ProgrammingLanguage,
      dependencies: Set[BeDependency]): PipelineResult[ConvertedState] = ConvertibleReading.converting((convertible, language, dependencies))

  /** `state` with its module `module` converted to `language` (read alone with the state's dependencies, then written in
    * `language` under the same path), with what converting reports and the dependencies the result yields; the other
    * modules stay. Used where a module is shown in another language than its own.
    */
  def convertModule(state: ProgrammingStateTextBased, module: ModuleId, language: ProgrammingLanguage): PipelineResult[ConvertedState] =
    ConvertibleReading.convertingModule((state, module, language))

  /** All modules of `state`, of one or several languages, as one module of `language` (Java or Python): read as one
    * program and written once by the language's writer (step `modules-merge`), with a notice naming the merge and the
    * dependencies the result yields. A class or function several modules define fails it with their names. For a view
    * of the whole program as one text.
    */
  def mergeModules(state: ProgrammingStateTextBased, language: ProgrammingLanguage): PipelineResult[ConvertedState] =
    ConvertibleReading.mergingModules((state, language))

  /** `state` read to the shared tree, with the patterns reading applied, where the bound parts come from and the
    * libraries it calls: each language's modules read by its frontend, merged at the language-independent layer and
    * bound to the state's dependencies ([[Pipelines.rawToBe]]); kept per program.
    */
  def read(state: ProgrammingStateTextBased): PipelineResult[ReadProgram] = Pipelines.rawToBe(state.raw)

  /** Converter 2 of any state: a Java or Python state's program [[read]] (kept per program), a Snap project by
    * [[readSnap]] (kept per project), the shared tree as it is; a program defining a class of a library it depends on
    * fails.
    */
  def toBeExpression(state: ProgrammingState): PipelineResult[ProgrammingStateBeExpression] = StateConversion.reading(state).map(_.program)

  /** `state` in `language`, kept per state and language: in its own language itself (a Snap project without its
    * generated images); otherwise what reading it to the shared tree applied and reported ([[toBeExpression]]), then the
    * writing step of `language` (converter 3) with what that language cannot hold. Unfinished or unsupported source of
    * another language fails the writing step at the part, located in the text and described as reading reported it.
    */
  def convertToLanguage(state: ProgrammingState, language: ProgrammingLanguage): PipelineResult[ProgrammingState] =
    StateConversion.converting(state -> language)

  /** The known libraries `state`'s program calls, whether it depends on them or not ([[ReadProgram.calledLibraries]],
    * a tree's calls); none when it does not read. Reading never adds them: an editor or exercise reading text without a
    * context adds them explicitly ([[it.evadid.workbook.interactions.programming.state.ProgrammingState.updateDependencies]]).
    */
  def calledLibraries(state: ProgrammingState): Set[BeDependency] = StateConversion.reading(state).toOption.fold(Set.empty)(read =>
    read.reading.fold(dependencies.KnownDependencies.calledIn(read.program.expression).toSet)(_.calledLibraries))

  /** Every definition of each module of `state` with its path, as the module's view of its text names them
    * ([[SourceView.definitions]]), and the module's language: how conversion changes, class diagram entries and editor
    * drafts name what belongs to a definition. States of one language only.
    */
  def definitionPaths(state: ProgrammingStateTextBased): PipelineResult[Map[ModuleId, (ProgrammingLanguage, Vector[StructurePath.Defined])]] =
    Pipelines.definitionPaths(state.raw)

  /** The main methods of `state` ([[MainEntry]]), in the order the program has them: a run starts at the first one
    * unless another one is chosen ([[withEntry]]). Java: each class's start method (`static void main(String[])`, as
    * reading moves it to a global script); Python: the function its module code starts (`main()` or `Main.main()`, at
    * most one). States of one language only.
    */
  def mainEntries(state: ProgrammingStateTextBased): PipelineResult[Vector[MainEntry]] = MainEntry.step(state.raw)

  private val entryInfo = PipelineStepInfo("start-at-main", PipelineLayer.BeExpression, "Start at the chosen main method",
    "Bei der gewählten main-Methode starten")

  /** `state` as the shared tree ([[toBeExpression]]), started at its main method `main` ([[mainEntries]])
    * instead of its first one: startup runs that main, the others are not run (Java's later global scripts' starts are
    * uncalled functions, [[it.evadid.vm.conversion.printing.EntryFunction.startingAt]]). Runs of a chosen main, by the
    * interpreter and as Python to execute, start from this program. Fails for a main the program does not have.
    */
  def withEntry(state: ProgrammingStateTextBased, main: StructurePath): PipelineResult[ProgrammingStateBeExpression] =
    Pipeline.continue(mainEntries(state))(mains => Pipeline.continue(PipelineResult.of(entryInfo,
      Option(mains.indexWhere(_.path == main)).filter(_ >= 0).fold[StepResult[Int]](StepResult.Failed(PipelineDiagnostic(PipelineMessage(
        s"The program has no main method ${main.label}.", s"Das Programm hat keine main-Methode ${main.label}."))))(StepResult.Succeeded(_))))(index =>
      toBeExpression(state).map(program => program.expression match {
        case start: BeStartProgram => program.copy(expression = EntryFunction.startingAt(start,
          it.evadid.vm.naming.BeEntityName.fromCodeString(javacode.JavaToNeutral.startName(index)),
          javacode.JavaToNeutral.firstStartNames.map(it.evadid.vm.naming.BeEntityName.fromCodeString)))
        case _ => program
      })))

  /** What converting `state` to each of `targets` does ([[convertToLanguage]]): blocked, lossless or with its changes
    * located by definition, and what reading a Java or Python state changes: the relevant patterns its reading steps
    * applied before a failure (the parts made unsupported included; not its losses), each located by the innermost
    * definition holding it ([[definitionPaths]]; a change whose path lies within a definition rewrites it when the program
    * is converted). The state's own language converts losslessly. With them, where reading binds a one-module state's code
    * to shared built-ins, per line ([[IntrinsicLine]]). Workers compute it for editors ([[ConversionAnalysis]]).
    */
  def conversionAnalysis(state: ProgrammingState, targets: Seq[ProgrammingLanguage]): ConversionAnalysis = {
    val text = it.evadid.workbook.interactions.programming.state.ProgrammingState.readable(state) match {
      case value: ProgrammingStateTextBased => Some(value)
      case _ => None
    }
    val definitions = ConversionAnalysis.definitionsOf(text)
    val reading = text.map(read)
    ConversionAnalysis(reading.fold(Vector.empty)(found => ConversionAnalysis.changes(found.warnings, definitions)
        .filter(_.kind.isInstanceOf[PipelineDiagnosticKind.AppliedPattern])),
      targets.distinct.map(language => language -> ConversionAnalysis.target(convertToLanguage(state, language), definitions)).toMap,
      reading.flatMap(_.toOption).fold(Vector.empty)(ConversionAnalysis.intrinsicLines(_, definitions)))
  }

  /** The patterns reading `language` may apply, per layer in pipeline order, each layer's in the order they apply: what
    * an applied-pattern diagnostic's pattern id can name.
    */
  def readingPatterns(language: ProgrammingLanguage): Vector[LayerPatterns] = Pipelines.readingPatterns(language)

  /** The patterns writing a program in `language` may apply, in order, as its Writing layer: what the language cannot
    * hold as the shared tree has it, changed and reported ([[it.evadid.vm.conversion.writing.WritingPattern]]).
    */
  def writingPatterns(language: ProgrammingLanguage): Vector[LayerPatterns] = it.evadid.vm.conversion.writing.WritingPattern.of(language)

  /** One statement or value written in `language` (Java or Python), e.g. a block's or a flowchart node's label;
    * `withoutUnparsable` leaves unparsable source out.
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for a language without fragments
    */
  def fragment(expression: BeExpression, language: ProgrammingLanguage, humanLanguage: HumanLanguage = English,
      withoutUnparsable: Boolean = false): String = language match {
    case AppLanguage.Java => WritingSteps.javaFragment(humanLanguage)(expression).orThrow
    case AppLanguage.Python => WritingSteps.pythonFragment(humanLanguage, withoutUnparsable)(expression).orThrow
    case other => throw ProgrammingConversionException.unsupported(s"$other has no fragments.")
  }

  /** `program` as the parts the writer of `kind` writes, its classes apart from its global code, names spelled in
    * `humanLanguage`: what the language's structured state holds.
    */
  private def written(program: ProgrammingStateBeExpression, kind: SourceKind, humanLanguage: HumanLanguage = English): PipelineResult[WrittenProgram] =
    LanguageWriter.forKind(kind).fold[PipelineResult[WrittenProgram]](PipelineResult.Failed(ProjectLayout.writeInfo,
      PipelineDiagnostic(PipelineMessage(s"No writer writes ${kind.persistedName}.", s"Kein Schreiber schreibt ${kind.persistedName}."))))(
      writer => writer.written(humanLanguage)(program))

  /** `program` written as one Java or Python module, names spelled in `humanLanguage`: Java's classes (global code as
    * `Main`), Python's module code with its classes where the writer places them (an empty program as its called entry
    * function). The result reports what the writer's patterns changed or left out ([[writingPatterns]]).
    */
  def writtenModule(program: ProgrammingStateBeExpression, language: ProgrammingLanguage, humanLanguage: HumanLanguage = English)
      : PipelineResult[String] =
    if language == AppLanguage.Java then written(program, SourceKind.JavaCompilationUnit, humanLanguage)
      .map(code => javacode.JavaWriter.classTexts(code).values.mkString("\n\n"))
    else written(program, SourceKind.PythonModule, humanLanguage).map { code =>
      val module = pythoncode.PythonWriter.whole(code)
      if module.isEmpty then emptyPythonModule else module
    }

  /** The empty program written as a Python module: an explicit entry function, called at the end. */
  private lazy val emptyPythonModule: String =
    written(ProgrammingStateBeExpression.of(it.evadid.vm.BeProgram.empty.fullProgram), SourceKind.PythonModule).orThrow.globalCode.fold("")(_.text).trim

  /** `program` as a Snap document with the meta information its structure implies, names spelled in `humanLanguage`:
    * the Snap writer's document step ([[SnapWriter.document]]).
    */
  def toSnapDocument(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage = English)
      : PipelineResult[(SnapScalaModel.Document, SnapStateMetaInformation)] =
    SnapWriter.document(humanLanguage)(program)

  /** A Snap document with its meta information read to the shared tree, bound to the meta information's dependencies
    * ([[Pipelines.snapDocumentToBe]]); kept per document and meta information.
    */
  def readSnap(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): PipelineResult[ProgrammingStateBeExpression] =
    Pipelines.snapDocumentToBe(document -> meta).map(_.program)

  /** Snap XML as its lossless document model, or where the XML is broken. */
  def snapDocument(xml: String): Either[it.evadid.vm.conversion.snapcode.SyntaxFailure, SnapScalaModel.Document] =
    SourceParsing.snap(xml).syntax

  /** A Java or Python text as written, as editors read it: declarations, unreadable parts, balance; kept per text.
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for another language
    */
  def source(text: String, language: ProgrammingLanguage): SourceView = Pipelines.textReading(language)
    .fold(throw ProgrammingConversionException.unsupported(s"$language texts have no source view."))(_.sourceView(text).orThrow)

  /** The statements of a Java or Python text as written, nested as they run, each on its line with its code
    * ([[FlowStatement]]), as control-flow charts draw them; `None` while the text holds other control flow (`break`,
    * `try`, `switch`, …), unreadable code or, for Python, a part that reading `text` as a program depending on
    * `dependencies` leaves unsupported, and for other languages. A Java text may be a program of classes, one class or
    * class members on their own; Java's support is a matter of its syntax, so its dependencies do not change it.
    * Library definitions are left out.
    */
  def controlFlow(text: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): Option[List[FlowStatement]] =
    language match {
      case AppLanguage.Java => ControlFlow.java(text)
      case AppLanguage.Python => ControlFlow.python(text, dependencies)
      case _ => None
    }

  /** Where the text of `state` (one Java or Python module) uses one of the dotted `paths`: a call's callee, an
    * assignment's target or an attribute read, each with its path and span, parents first in source order. A use is
    * found as a whole: its receivers are not searched, its arguments and value are.
    */
  def uses(state: ProgrammingStateTextBased, paths: Set[Seq[String]]): Vector[(Seq[String], SourceSpan)] =
    parse(state).toOption.fold(Vector.empty)(SourceUses.of(_, paths))

  /** Where the text of `state` (one Java module) declares a local again while one of that name is in scope, which Java
    * does not allow and reading takes as assigning the earlier one ([[javacode.JavaRedeclaredLocals]]): each name with
    * the span it is written at, in source order; none for Python.
    */
  def redeclaredLocals(state: ProgrammingStateTextBased): Vector[(String, SourceSpan)] = parse(state).toOption.fold(Vector.empty) {
    case ParsedProgram.Java(read) => read.program.classDefinitions.toVector.flatMap(javacode.JavaRedeclaredLocals.of)
    case ParsedProgram.Python(_) => Vector.empty
  }

  /** The parts of the text of `state` (one Java or Python module) that reading keeps without a shared form, before
    * binding ([[UnsupportedPart]]); a reading that fails there is one part where it fails, if it names a place.
    */
  def unsupportedParts(state: ProgrammingStateTextBased): Vector[UnsupportedPart] = UnsupportedPart.of(state.raw)

  /** The classes of a Java state, or the module code and classes of a Python state, as a UML class diagram, each box
    * keyed by the owner that stores it.
    */
  def umlDiagram(state: ProgrammingStateTextBased): UmlClassDiagram =
    Pipelines.textReading(state.associatedLanguage).fold(UmlClassDiagram(Nil))(_.stateDiagram(state))

  /** Read-only «library» boxes of a program in `language` (Java or Python) depending on `dependencies`: their classes or
    * modules, as the language calls them ([[ExternalUmlClasses.libraries]]), whether or not the program reads.
    */
  def libraryUmlDiagram(language: ProgrammingLanguage, dependencies: Set[BeDependency]): UmlClassDiagram =
    ExternalUmlClasses.libraries(language, dependencies)

  /** Read-only «unknown» boxes of what a program implies but nothing defines ([[ExternalUmlClasses.unknown]]). */
  def unknownUmlDiagram(unknown: BeUnknownDependency): UmlClassDiagram = ExternalUmlClasses.unknown(unknown)

  /** The entry function of `program` (`main`, called last at startup), if it has one
    * ([[it.evadid.vm.conversion.printing.EntryFunction.of]]).
    */
  def entryFunction(program: BeStartProgram): Option[BeDefineFunction] = EntryFunction.of(program)

  /** `program` with its entry function's body run by startup in place of the call, as Snap and the block editor show a
    * program ([[it.evadid.vm.conversion.printing.EntryFunction.lowered]]).
    */
  def withoutEntryFunction(program: BeStartProgram): BeStartProgram = EntryFunction.lowered(program)

  /** `edited`, an edit of `original` [[withoutEntryFunction]], with `original`'s entry function again while the edit
    * keeps what ran before it ([[it.evadid.vm.conversion.printing.EntryFunction.raised]]).
    */
  def withEntryFunction(original: BeStartProgram, edited: BeStartProgram): BeStartProgram = EntryFunction.raised(original, edited)
}

