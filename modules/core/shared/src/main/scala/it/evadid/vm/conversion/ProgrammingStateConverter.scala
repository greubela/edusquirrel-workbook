package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.uml.UmlClassDiagram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency, BeUnknownDependency}
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{
  LayerPatterns, Pipeline, PipelineLayer, Messages, PipelineResult,
  PipelineStepInfo, SourceSpan, StructurePath, StructureType
}
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.snapcode.{SnapFrontend, SnapWriter, SyntaxFailure}
import it.evadid.vm.conversion.project.*
import it.evadid.vm.conversion.views.ExternalUmlClasses
import it.evadid.vm.conversion.writing.{ProjectLayout, WritingPattern}
import it.evadid.vm.execution.ProgramFile
import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.vm.state.{
  ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased,
  SnapStateMetaInformation
}
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import it.evadid.vm.state.{ConvertibleToProgrammingState, ProgrammingState}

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
    *
    * @throws ProjectError when `format` cannot store `raw`
    */
  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat, modified: Instant = ProjectCodec.fixedTime): Array[Byte] =
    ProjectCodec.writeProject(raw, format, modified)

  /** `program` as the modules of `format` ([[ProjectLayout]]: a single file of its own kind or a BlueJ project holds
    * its text as written, other formats its shared tree as the writers write it), names spelled in `humanLanguage`.
    */
  def toRaw(program: ProgrammingState, format: ProgrammingProjectFormat, humanLanguage: HumanLanguage = English): PipelineResult[RawProgram] =
    ProjectLayout.writing(format, humanLanguage)(program)

  /** `program` as the bytes of `format`: [[toRaw]], then [[writeProject]] ([[ProjectLayout.packing]]); a
    * [[ProjectError]] fails the packing step, its reason (English, as storage states it) in a localized message.
    */
  def toBytes(program: ProgrammingState, format: ProgrammingProjectFormat, humanLanguage: HumanLanguage = English,
      modified: Instant = ProjectCodec.fixedTime): PipelineResult[Array[Byte]] =
    ProjectLayout.writing(format, humanLanguage).andThen(ProjectLayout.packing(format, modified))(program)

  /** `program` as a download in `language`, the bytes of its `format`: a program of another language is first converted as
    * a language switch converts it ([[convertToLanguage]]), so a download fails exactly where the switch is blocked, for
    * the same reason. In its own language it is saved as it is, without the switch's clean-up (a Snap project keeps its
    * generated images), unless part of it cannot be read ([[unreadable]]): code with an error is not downloaded. Code
    * that only has no shared form is no error and is saved as written.
    */
  def downloaded(program: ProgrammingState, language: ProgrammingLanguage, format: ProgrammingProjectFormat, modified: Instant): PipelineResult[Array[Byte]] = {
    val written = if language != program.associatedLanguage then convertToLanguage(program, language)
    else unreadable(program).headOption.fold(PipelineResult.Succeeded(program))(PipelineResult.Failed(stateInfo, _))
    Pipeline.continue(written)(toBytes(_, format, modified = modified))
  }

  /** Layer 1: a state of Java or of Python modules as written, by its frontend's parse step (each module's tree cached
    * by its text): what a [[ProgrammingStateTextBased]] holds besides its text.
    */
  def parse(state: ProgrammingStateTextBased): PipelineResult[ParsedProgram] = Pipelines.parse(state.raw)

  private val stateInfo = PipelineStepInfo("state-language", PipelineLayer.Raw)

  /** Converter 1, the one route from text to a state, keeping the reading's diagnostics
    * ([[it.evadid.vm.state.ProgrammingState.fromRaw]] throws its failure). Java and
    * Python: `typed` read by the language's parse step as the program's only module; the text is trimmed and
    * Python's block headers without a body receive `pass`, as students type them; a blank text is the empty program
    * ([[ProgrammingStateTextBased.emptyProgramText]]). Its libraries are `dependencies` (the text's context,
    * e.g. the exercise's) and those whose verbatim classes it holds (the `Turtle` of a downloaded Java project, the
    * `Robot` of a downloaded Python file):
    * such classes leave the text, as they are the library's, not the program's; edited copies stay the program's.
    * Libraries the text calls are not added ([[calledLibraries]]). Snap XML is its project, read by Snap's step that
    * reads a program's Snap module too ([[SnapFrontend.readXml]]); other languages have no state.
    */
  def readState(typed: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty)
  : PipelineResult[ProgrammingState] = LanguageProfile.of(language).fold(noState(language))(_.stateReading(typed, dependencies))

  /** Converter 1 for no state of `language`. */
  private[conversion] def noState(language: ProgrammingLanguage): PipelineResult[ProgrammingState] =
    PipelineResult.Failed(stateInfo, Diagnostic.failure(DiagnosticKind.Notice, Messages("NoProgrammingState", Messages.code(language.toString))))

  /** Converter 1 for a text language ([[readState]], its profile's [[LanguageProfile.stateReading]]): the text as its
    * language prepares it ([[layer.ParsedReading.prepared]]; an empty text is the language's empty program) without the
    * library classes it holds verbatim ([[layer.ParsedReading.withoutLibraryClasses]]).
    */
  private[conversion] def textState(typed: String, language: ProgrammingLanguage, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    Pipelines.textReading(language).fold(noState(language)) { reading =>
      val text = if typed.trim.isEmpty then ProgrammingStateTextBased.emptyProgramText(language) else reading.frontend.trees.prepared(typed)

      def state(program: String, libraries: Set[BeDependency]) = ProgrammingStateTextBased.single(language, program,
        dependencies ++ libraries)

      Pipeline.continue(parse(ProgrammingStateTextBased.single(language, text, dependencies)))(parsed =>
        PipelineResult.Succeeded(parsed.frontend.trees.withoutLibraryClasses(text, parsed.read).fold(state(text, Set.empty))(state)))
    }

  /** Converter 1 generalised: `convertible`, which is no state yet (raw text and modules, an answer of the version
    * deployed for the GdP course, an editor's state with drafts), as a state of `language` depending on `dependencies`,
    * with what converting reports and the dependencies it yields ([[ConvertedState]]); kept per input. Raw text is read
    * by [[readState]] module by module (Java and Python modules stay text, other programs of several modules or `.jsh`
    * are read to the shared tree, an Eva module is the state it serializes; [[ConvertibleReading]]), a deployed answer
    * from its plain text, an editor's drafts committed as a forced commit; another language is reached by
    * [[convertToLanguage]].
    */
  def convert(convertible: ConvertibleToProgrammingState, language: ProgrammingLanguage,
      dependencies: Set[BeDependency]): PipelineResult[ConvertedState] = ConvertibleReading.converting((convertible, language, dependencies))

  /** `state` with its module `module` converted to `language` (read alone with the state's dependencies, then written in
    * `language` under the same path), with what converting reports and the dependencies the result yields; the other
    * modules stay. Used where a module is shown in another language than its own.
    */
  def convertModule(state: ProgrammingStateTextBased, module: ModuleId, language: ProgrammingLanguage): PipelineResult[ConvertedState] =
    ModuleConversion.converting((state, module, language))

  /** All modules of `state`, of one or several languages, as one module of `language` (Java or Python): read as one
    * program and written once by the language's writer (step `modules-merge`), with a notice naming the merge and the
    * dependencies the result yields. A class or function several modules define fails it with their names. For a view
    * of the whole program as one text.
    */
  def mergeModules(state: ProgrammingStateTextBased, language: ProgrammingLanguage): PipelineResult[ConvertedState] =
    ModuleConversion.merging((state, language))

  /** The modules of `state` in the order the program runs them: modules of definitions only first, the others after
    * them in the program's order ([[ModuleConversion.runOrder]]), as merging writes them and Pyodide runs them.
    */
  def runOrder(state: ProgrammingStateTextBased): Vector[TextBasedProgramModule] = ModuleConversion.runOrder(state)

  /** `state` read to the shared tree, with the patterns reading applied, where the bound parts come from and the
    * libraries it calls: each language's modules read by its frontend, merged at the language-independent layer and
    * bound to the state's dependencies ([[Pipelines.rawToBe]]); kept per program.
    */
  def read(state: ProgrammingStateTextBased): PipelineResult[ReadProgram] = Pipelines.rawToBe(state.raw)

  /** Converter 2 of any state: a Java or Python state's program [[read]] (kept per program), a Snap project by
    * [[readSnap]] (kept per project), the shared tree as it is; a program defining a class of a library it depends on
    * fails.
    */
  def toBeExpression(state: ProgrammingState): PipelineResult[ProgrammingStateBeExpression] = reading(state).map(_.program)

  /** Converter 2 of any state as [[toBeExpression]] reads it, with a text state's reading ([[read]]) and the state:
    * one value for all that derives from one reading, such as a run's tree ([[withEntry]]) and the places of its parts.
    */
  def reading(state: ProgrammingState): PipelineResult[ReadState] = StateConversion.reading(state)

  /** `state` in `language`, kept per state and language: in its own language itself (a Snap project without its
    * generated images); otherwise what reading it to the shared tree applied and reported ([[toBeExpression]]), then the
    * writing step of `language` (converter 3) with what that language cannot hold. Unfinished or unsupported source of
    * another language fails the writing step at the part, located in the text and described as reading reported it.
    */
  def convertToLanguage(state: ProgrammingState, language: ProgrammingLanguage): PipelineResult[ProgrammingState] =
    StateConversion.converting(state -> language)

  /** The known libraries `state`'s program calls, whether it depends on them or not ([[ReadProgram.calledLibraries]],
    * a tree's calls); none when it does not read. Reading never adds them: an editor or exercise reading text without a
    * context adds them explicitly ([[it.evadid.vm.state.ProgrammingState.updateDependencies]]).
    */
  def calledLibraries(state: ProgrammingState): Set[BeDependency] = StateConversion.reading(state).toOption.fold(Set.empty)(read =>
    read.reading.fold(dependencies.KnownDependencies.calledIn(read.program.expression).toSet)(_.calledLibraries))

  /** Every definition of each module of `state` with its path, as the module's view of its text names them
    * ([[SourceView.definitions]]), and the module's kind: how conversion changes, class diagram entries and editor
    * drafts name what belongs to a definition. States of one language only.
    */
  def definitionPaths(state: ProgrammingStateTextBased): PipelineResult[Map[ModuleId, (SourceKind, Vector[StructurePath.Defined])]] =
    Pipelines.definitionPaths(state.raw)

  /** `module` with only the whitespace between its tokens laid out in its language's [[it.evadid.vm.conversion.layer.LayoutStyle]]
    * ([[Pipelines.TextReading.formatting]]): the definition at `at` (its first line stays where it is) or, for
    * [[StructurePath.program]], the whole module. Formatting edits the text and converts nothing: the module keeps its
    * tokens and comments and reads as the same program. Fails where the code there cannot be read.
    */
  def formatted(module: ProgrammingStateTextBased.SingleModule, at: StructurePath = StructurePath.program)
  : PipelineResult[ProgrammingStateTextBased.SingleModule] =
    Pipelines.textReading(module.associatedLanguage).fold[PipelineResult[ProgrammingStateTextBased.SingleModule]](
      PipelineResult.Failed(stateInfo, Diagnostic.failure(DiagnosticKind.Notice, Messages("NotFormattable", Messages.code(module.associatedLanguage.toString)))))(
      _.formatting((module.module, at)).map(module.withModuleText))

  /** The main methods of `state` ([[MainEntry]]), in the order the program has them: a run starts at the first one
    * unless another one is chosen ([[withEntry]]). Java: each class's start method (`static void main(String[])`, as
    * reading moves it to a global script); Python: the function its module code starts (`main()` or `Main.main()`, at
    * most one), else a module function `main()` it does not call, which a run calls. States of one language only.
    */
  def mainEntries(state: ProgrammingStateTextBased): PipelineResult[Vector[MainEntry]] = MainEntry.step(state.raw)

  /** A state read to the shared tree ([[reading]]), started at its main method `main` ([[mainEntries]])
    * instead of its first one: startup runs that main, the others are not run (Java's later global scripts' starts are
    * uncalled functions, [[it.evadid.vm.conversion.printing.EntryFunction.startingAt]]). Runs of a chosen main, by the
    * interpreter and as Python to execute, start from this program. Fails for a main the program does not have; a state that is no text has none.
    */
  def withEntry(read: ReadState, main: StructurePath): PipelineResult[ProgrammingStateBeExpression] =
    MainEntry.starting((read, main))

  /** What converting `state` to each of `targets` does ([[convertToLanguage]]): blocked, lossless or with its changes
    * located by definition, and what reading a Java or Python state changes: the relevant patterns its reading steps
    * applied before a failure (the parts made unsupported included; not its losses), each located by the innermost
    * definition holding it ([[definitionPaths]]; a change whose path lies within a definition rewrites it when the program
    * is converted). The state's own language converts losslessly. With them, where reading binds a one-module state's code
    * to shared built-ins, per line ([[IntrinsicLine]]), and, when `normalize`, what normalizing it changes
    * ([[normalization]]). Workers compute it for editors ([[ConversionAnalysis]]).
    */
  def conversionAnalysis(state: ProgrammingState, targets: Seq[ProgrammingLanguage], normalize: Boolean = false): ConversionAnalysis = {
    val text = ProgrammingState.readable(state) match {
      case value: ProgrammingStateTextBased => Some(value)
      case _ => None
    }
    val definitions = ConversionAnalysis.definitionsOf(text)
    val reading = text.map(read)
    ConversionAnalysis(reading.fold(Vector.empty)(found => ConversionAnalysis.changes(found.warnings, definitions)
      .filter(_.kind.isInstanceOf[DiagnosticKind.AppliedPattern])),
      targets.distinct.map(language => language -> consequence(state, convertToLanguage(state, language), definitions)).toMap,
      reading.flatMap(_.toOption).fold(Vector.empty)(ConversionAnalysis.intrinsicLines(_, definitions)),
      if normalize then text.flatMap(normalization) else None,
      reading.fold(Vector.empty)(found => ConversionAnalysis.differences(found.warnings, definitions)), unreadable(state))
  }

  /** What converting `state` did, given the conversion's `result` ([[Consequence]]), as [[conversionAnalysis]] tells it
    * before: blocked by `state`'s errors, or the changes the conversion reported, located in `state`. The notices row
    * shows a switch's outcome so ([messages](../../../../../../../../docs/lookandfeel/messages.md#notices-row-after-an-action)).
    */
  def consequence(state: ProgrammingState, result: PipelineResult[?]): Consequence = {
    val text = ProgrammingState.readable(state) match {
      case value: ProgrammingStateTextBased => Some(value)
      case _ => None
    }
    consequence(state, result, ConversionAnalysis.definitionsOf(text))
  }

  private def consequence(state: ProgrammingState, result: PipelineResult[?], definitions: ConversionAnalysis.Definitions): Consequence = {
    // A program of one text, whose errors and failures are located in it.
    val single = ProgrammingState.readable(state) match {
      case value: ProgrammingStateTextBased if value.modules.size == 1 => Some(value)
      case _ => None
    }
    ConversionAnalysis.target(result, definitions, single.fold(Vector.empty)(found => UnsupportedCode.kept(found.raw)),
      single.fold(Map.empty)(found => found.modules.map(module => module.id -> module.text).toMap))
  }

  /** `state` normalized: read into the shared tree and written again by its own language's writer, laid out as
    * [[formatted]] lays it out, with what that changes ([[Normalization]]); none for a program of several modules, one
    * that does not read or write, or one that normalizing does not change.
    */
  def normalization(state: ProgrammingStateTextBased): Option[Normalization] = Normalization.of(state)

  /** The patterns reading `language` may apply, per layer in pipeline order, each layer's in the order they apply: what
    * an applied-pattern diagnostic's pattern id can name.
    */
  def readingPatterns(language: ProgrammingLanguage): Vector[LayerPatterns] = Pipelines.readingPatterns(language)

  /** The patterns writing a program in `language` may apply, in order, as its Writing layer: what the language cannot
    * hold as the shared tree has it, changed and reported ([[it.evadid.vm.conversion.writing.WritingPattern]]).
    */
  def writingPatterns(language: ProgrammingLanguage): Vector[LayerPatterns] = WritingPattern.of(language)

  /** One statement or value written in `language`, e.g. a block's or a flowchart node's label; none for a language
    * without source ([[WritingSteps.fragment]]).
    */
  def fragment(expression: BeExpression, language: ProgrammingLanguage, humanLanguage: HumanLanguage = English): Option[String] =
    WritingSteps.fragment(language, humanLanguage).map(_(expression).orThrow)

  /** `program` written as one Java or Python module, names spelled in `humanLanguage`: Java's classes (global code as
    * `Main`), Python's module code with its classes where the writer places them (an empty program as its called entry
    * function; [[WritingSteps.module]]). The result reports what the writer's patterns changed or left out
    * ([[writingPatterns]]); a language without text modules fails.
    */
  def writtenModule(program: ProgrammingStateBeExpression, language: ProgrammingLanguage, humanLanguage: HumanLanguage = English)
  : PipelineResult[String] = WritingSteps.module(language, humanLanguage)(program)

  /** `program` written as one Python module that runs as far as it can, as students see it run: as [[writtenModule]],
    * each part Python cannot run (source of another language) raising where a run reaches it ([[RunnableSource]]).
    * What runs is its [[executionModule]].
    */
  def runnableModule(program: ProgrammingStateBeExpression): PipelineResult[String] =
    RunnableSource.module(pythoncode.PythonWriter)(RunnableSource.prepared(program))

  /** `program` as execution Python ([[ExecutionRecording.converted]]): one Python module that runs as far as it can,
    * each part Python cannot run (source of another language) raising where a run reaches it ([[RunnableSource]]),
    * its module calls going to the recording stubs.
    */
  def executionModule(program: ProgrammingStateBeExpression): PipelineResult[ExecutionModule] =
    ExecutionRecording.converted(program)(())

  /** Python as written, the program's `files`, as execution Python ([[ExecutionRecording.written]]): their texts after
    * the prelude that binds the recording stubs.
    */
  def executionModule(files: Vector[ProgramFile]): PipelineResult[ExecutionModule] = ExecutionRecording.written(files)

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
  def snapDocument(xml: String): Either[SyntaxFailure, SnapScalaModel.Document] =
    SourceParsing.snap(xml).syntax

  /** A Java or Python text as written, as editors read it: declarations, unreadable parts, balance; kept per text.
    *
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for another language
    */
  def source(text: String, language: ProgrammingLanguage): SourceView = Pipelines.textReading(language)
    .fold(throw ProgrammingConversionException.technical(s"$language texts have no source view."))(_.sourceView(text).orThrow)

  /** The statements of a Java or Python text as written, nested as they run, each on its line with its code
    * ([[FlowStatement]]), as control-flow charts draw them; `None` while the text holds other control flow (`break`,
    * `try`, `switch`, …), unreadable code or, for Python, a part that reading `text` as a program depending on
    * `dependencies` leaves unsupported, and for other languages. A Java text may be a program of classes, one class or
    * class members on their own; Java's support is a matter of its syntax, so its dependencies do not change it.
    * Library definitions are left out.
    */
  def controlFlow(text: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): Option[List[FlowStatement]] =
    Pipelines.textReading(language).flatMap(_.frontend.trees.controlFlow(text, dependencies))

  /** Where the text of `state` (one Java or Python module) uses one of the dotted `paths`: a call's callee, an
    * assignment's target or an attribute read, each with its path and span, parents first in source order. A use is
    * found as a whole: its receivers are not searched, its arguments and value are.
    */
  def uses(state: ProgrammingStateTextBased, paths: Set[Seq[String]]): Vector[(Seq[String], SourceSpan)] =
    parse(state).toOption.fold(Vector.empty)(SourceUses.of(_, paths))

  /** The library members the code of `state` uses, as the dotted paths their class diagram boxes name them by
    * ([[it.evadid.vm.uml.UmlMember.paths]]), searched in its normalized text ([[StateConversion.normalized]]), which
    * writes every spelling of a command as the boxes do, verbatim: a library's import tells whose a name is. None for a
    * state of another than a text language, or one that does not read or write.
    */
  def libraryUses(state: ProgrammingState): Set[Seq[String]] = state match {
    case text: ProgrammingStateTextBased =>
      val members = libraryUmlDiagram(text.associatedLanguage, KnownDependencies.all.toSet).classes.flatMap(_.members).flatMap(_.paths).toSet
      val modules = StateConversion.normalized(text).toOption.toSeq.flatMap(_.modules)
      Pipelines.textReading(text.associatedLanguage).toSet.flatMap(reading => modules.flatMap(reading.frontend.trees.verbatim(_))
        .flatMap(read => SourceUses.ofLibraries(ParsedProgram(reading.frontend)(read), members)))
    case _ => Set.empty
  }

  /** The names that can be written at `offset` of the module `module` of `state`, read as written
    * ([[Pipelines.completions]], [[views.MemberCompletion]]). After a receiver and a dot, the members of the receiver's
    * declared type: a class's from the program's and its libraries' declarations, a built-in value's those with a
    * shared form; none where the receiver's type is not declared. Elsewhere the names in scope there and the language's
    * keywords ([[views.MemberCompletion.names]]); none within a comment, a literal or a number.
    */
  def completions(state: ProgrammingStateTextBased, module: ModuleId, offset: Int): Vector[views.CodeCompletion] =
    Pipelines.completions((state, module, offset)).toOption.getOrElse(Vector.empty)

  /** Where the text of `state` (one Java module) declares a local again while one of that name is in scope, which Java
    * does not allow and reading takes as assigning the earlier one ([[javacode.JavaLocals.redeclared]]): each name with
    * the span it is written at, in source order; none for Python.
    */
  def redeclaredLocals(state: ProgrammingStateTextBased): Vector[(String, SourceSpan)] =
    parse(state).toOption.fold(Vector.empty)(parsed => parsed.frontend.trees.redeclaredLocals(parsed.read))

  /** Where the text of `state` (one Java or Python module) defines a function or method again at a path an earlier one
    * has ([[StructurePath.definitions]]: by name, in Java also by parameter types), which replaces the earlier one: each
    * name with the first line of its later definition, in source order.
    */
  def redefinedFunctions(state: ProgrammingStateTextBased): Vector[(String, SourceSpan)] = state.modules match {
    case Vector(module) if Pipelines.textReading(state.associatedLanguage).nonEmpty =>
      val text = module.text
      val functions = Try(source(text, state.associatedLanguage).definitions).getOrElse(Vector.empty)
        .filter(_.path.definitions.lastOption.exists(_.typeToDefine == StructureType.Function))
      functions.zipWithIndex.collect { case (defined, index) if functions.take(index).exists(_.path == defined.path) =>
        val end = text.indexOf('\n', defined.span.start) match {
          case -1 => defined.span.end;
          case found => found.min(defined.span.end)
        }
        defined.path.definitions.last.identifierGiven -> defined.span.copy(end = end, endLine = defined.span.startLine)
      }
    case _ => Vector.empty
  }

  /** The parts of the text of `state` (one Java or Python module) that reading keeps without a shared form, before
    * binding, as unreadable or unsupported diagnostics ([[UnsupportedCode]]); a reading that fails there is one
    * unsupported part where it fails, if it names a place.
    */
  def unsupported(state: ProgrammingStateTextBased): Vector[Diagnostic] = UnsupportedCode.of(state.raw)

  /** The parts of `state`'s text that cannot be read, its syntax errors, in each of its modules ([[unsupported]]); none
    * for a program that is no text.
    */
  def unreadable(state: ProgrammingState): Vector[Diagnostic] = ProgrammingState.readable(state) match {
    case text: ProgrammingStateTextBased =>
      text.singleModules.toVector.flatMap(module => unsupported(module.state)).filter(_.kind == DiagnosticKind.Unreadable)
    case _ => Vector.empty
  }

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

