package it.evadid.workbook.interactions.programming.state

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.vm.conversion.snapcode.BeToSnap
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage, ProgrammingLanguage}
import it.evadid.vm.simulation.turtle.{TurtleProgramAnalysis, TurtleCommandExecutionInfo}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGradingLogic, TurtleGraphic}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.workbook.interactions.programming.*
import it.evadid.workbook.interactions.programming.state.snap.SnapGeneratedImages
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.*
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.RunPythonResult
import it.evadid.util.logging.BasicLogger
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.layer.PipelineResult

/** Something that can be converted into a [[ProgrammingState]] but is not one: raw text and modules
  * ([[ConvertibleToProgrammingState.RawText]]), an answer written by the version deployed for the GdP course
  * ([[ConvertibleToProgrammingState.LegacyProgrammingState]]) and an editor's state with its drafts
  * ([[ConvertibleToProgrammingState.CodeEditorState]]). Converting is a pipeline
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]), never an editor's or a reader's own logic.
  */
sealed trait ConvertibleToProgrammingState {
  /** The languages its parts are written in. */
  def associatedLanguages: Set[ProgrammingLanguage]
  /** The language it converts to without changing language: the one an editor shows it in. */
  def associatedLanguage: ProgrammingLanguage
  /** The libraries it depends on, which its state keeps. */
  def availableDependencies: Set[BeDependency]

  /** This converted to a state of `language` depending on `dependencies`
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]], which also reports the dependencies it yields).
    */
  final def convertToLanguage(language: ProgrammingLanguage, dependencies: Set[BeDependency] = availableDependencies)
      : PipelineResult[ProgrammingState] =
    it.evadid.vm.conversion.ProgrammingStateConverter.convert(this, language, dependencies).map(_.state)
}

object ConvertibleToProgrammingState {
  /** Text not yet read as a state: a module ([[it.evadid.vm.conversion.project.TextBasedProgramModule]]) or a program's
    * modules ([[it.evadid.vm.conversion.project.RawProgram]], Layer 0).
    */
  trait RawText extends ConvertibleToProgrammingState {
    def raw: it.evadid.vm.conversion.project.RawProgram
    override def associatedLanguages: Set[ProgrammingLanguage] = raw.languages
    /** The first module's language: a raw program holds at least one module by construction ([[it.evadid.vm.conversion.project.RawProgram.of]]). */
    override def associatedLanguage: ProgrammingLanguage = raw.modules.head.format.kind.language
    override def availableDependencies: Set[BeDependency] = raw.dependencies
  }

  /** An answer in a format written by the version deployed for the GdP course (`DEPLOYED_FOR_GDP_DO_NOT_CHANGE`), the
    * only exception to the persisted-data policy ([[GdpDeployedData.DeployedAnswer]]): what it holds as plain text or as
    * a tree, which the conversion reads ([[LegacySource]]).
    */
  trait LegacyProgrammingState extends ConvertibleToProgrammingState {
    def source: LegacySource
    /** The fingerprint the deployed version's feedback uses for it. */
    def hash: String
    override def associatedLanguages: Set[ProgrammingLanguage] = Set(associatedLanguage)
    /** Its text's language; a language-independent tree converts to Java, which always has a main class to show. */
    override def associatedLanguage: ProgrammingLanguage = source match {
      case LegacySource.Text(_, language) => language
      case LegacySource.Tree(_) => Java
    }
  }

  /** What a legacy answer holds: a program's plain text in a language, or a block program's tree. */
  enum LegacySource {
    case Text(text: String, language: ProgrammingLanguage)
    case Tree(expression: BeExpression)
  }

  /** An editor's state: a committed program and drafts not yet committed, which converting commits
    * ([[it.evadid.vm.editing.commits.CodeComponentEditorState]]).
    */
  trait CodeEditorState extends ConvertibleToProgrammingState {
    def fullProgram: ProgrammingStateTextBased
    def uncommittedChanges: Map[it.evadid.vm.conversion.layer.StructurePath, String]
    override def associatedLanguages: Set[ProgrammingLanguage] = fullProgram.associatedLanguages
    override def associatedLanguage: ProgrammingLanguage = fullProgram.associatedLanguage
    override def availableDependencies: Set[BeDependency] = fullProgram.availableDependencies
  }
}

/** The source representation of a programming exercise's answer: a Java or Python program's text
  * ([[ProgrammingStateTextBased]]), a Snap project ([[ProgrammingStateSnapStructured]]) or the shared tree
  * ([[ProgrammingStateBeExpression]]); data that is no state yet but has to be held as an answer (a GdP answer, an
  * editor's temporary drafts) is a [[PseudoProgrammingState]].
  *
  * A state is self-contained: its [[availableDependencies]] are the libraries its library calls bind to, given when
  * text becomes a state (the exercise's, or none) and kept by edits and conversions, so they remain known while the
  * program does not compile; nothing else gives the program its meaning. A Java or Python state is its text; only Snap,
  * whose blocks show no types, keeps [[SnapStateMetaInformation]] (in its project's scene header).
  */
sealed trait ProgrammingState {
  /** The libraries this program depends on: its calls of their functions bind to them. */
  def availableDependencies: Set[BeDependency]

  /** This program depending on `change` of its dependencies.
    * @throws UnsupportedOperationException for a [[PseudoProgrammingState]], which is converted first
    */
  def updateDependencies(change: Set[BeDependency] => Set[BeDependency]): ProgrammingState = this match {
    case state: ProgrammingStateBeExpression => state.copy(availableDependencies = change(state.availableDependencies))
    case state: ProgrammingStateSnapStructured =>
      state.copy(metaInformation = state.metaInformation.copy(availableDependencies = change(state.availableDependencies)))
    case state: ProgrammingStateTextBased => state.copy(availableDependencies = change(state.availableDependencies))
    case _: PseudoProgrammingState => throw UnsupportedOperationException("A pseudo state changes its dependencies once converted.")
  }

  /** This program as the shared tree ([[it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression]], read once
    * per program or Snap project); a program that does not read throws its failure. Calls into libraries it does not
    * depend on are its unknown dependency.
    */
  def toBeExpression: ProgrammingStateBeExpression = it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression(this).orThrow
  /** Java source text of this state ([[toJavaState]]): its module texts, separated by a blank line. */
  def toJavaCode: String = toJavaState.toString
  /** Python source text of this state ([[toPythonState]]): its module texts, separated by a blank line. */
  def toPythonCode: String = toPythonState.toString
  /** Snap project XML of this state ([[toSnapStructured]]). */
  def toSnapXml: String = toSnapStructured.projectXml
  /** The Snap project of this state: a Snap state itself, otherwise its conversion. */
  def toSnapStructured: ProgrammingStateSnapStructured = in(SnapLanguage) { case state: ProgrammingStateSnapStructured => state }
  /** This program as a Java state: a Java state itself, otherwise its conversion. */
  def toJavaState: ProgrammingStateTextBased = in(Java) { case state: ProgrammingStateTextBased => state }
  /** This program as a Python state: a Python state itself, otherwise its conversion. */
  def toPythonState: ProgrammingStateTextBased = in(Python) { case state: ProgrammingStateTextBased => state }

  /** This program in `language` as that language's state: itself in its own language, otherwise
    * [[it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage]] (kept per state; a pseudo state's
    * conversion), whose failure it throws.
    */
  private def in[S](language: ProgrammingLanguage)(state: PartialFunction[ProgrammingState, S]): S =
    state(if language == associatedLanguage && !isInstanceOf[PseudoProgrammingState] then this
      else it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage(this, language).orThrow)

  /** The languages its parts are written in: a text-based program's modules', Snap, Eva for the shared tree. */
  def associatedLanguages: Set[ProgrammingLanguage] = this match {
    case state: ProgrammingStateTextBased => state.modules.map(_.format.kind.language).toSet
    case state: PseudoProgrammingState => state.convertible.associatedLanguages
    case _ => Set(associatedLanguage)
  }

  /** The language its editor shows it in: a text-based program's first module's, Snap, Eva for the shared tree, a
    * pseudo state's convertible's.
    */
  def associatedLanguage: ProgrammingLanguage = this match {
    case _: ProgrammingStateSnapStructured => SnapLanguage
    case state: ProgrammingStateTextBased => state.modules.head.format.kind.language
    case _: ProgrammingStateBeExpression => EvaLanguage
    case state: PseudoProgrammingState => state.convertible.associatedLanguage
  }
}

object ProgrammingState {
  /** The explicit state of `rawString` written in `language`, converter 1
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]], which keeps the reading's diagnostics): Java and
    * Python their text-based state, read by the language's parse step, Snap XML its project model (blank XML the
    * empty project). Its dependencies are `dependencies`, the text's context (e.g. the exercise's): text without a
    * context has none, and calls of a library it does not depend on are its unknown dependency
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.calledLibraries]] reports them).
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for unreadable Snap XML and a language without a
    *   programming state
    */
  def fromRaw(rawString: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): ProgrammingState =
    it.evadid.vm.conversion.ProgrammingStateConverter.readState(rawString, language, dependencies).orThrow

  /** The reference feedback uses for `state` ([[it.evadid.workbook.abstractions.InteractionFormat.referenceOf]]): a
    * pseudo state's hash; `None` for states whose fingerprint is the content key of their JSON.
    */
  def reference(state: ProgrammingState): Option[it.evadid.workbook.abstractions.StateReference] = state match {
    case pseudo: PseudoProgrammingState => Some(it.evadid.workbook.abstractions.StateReference(pseudo.hash))
    case _ => None
  }

  /** `state` as graders, runs and analyses read it: a pseudo state's conversion to its own language
    * ([[PseudoProgrammingState.converted]], kept per input; itself when it does not convert), which is not written
    * back; any other state itself.
    */
  def readable(state: ProgrammingState): ProgrammingState = state match {
    case pseudo: PseudoProgrammingState => pseudo.converted.toOption.fold(state)(_.state)
    case other => other
  }

  /** `state` as an explicit save writes it: a pseudo state holding an editor's drafts converted
    * ([[ConvertibleToProgrammingState.convertToLanguage]]), anything else as it is (a GdP answer is converted only when
    * the student asks).
    */
  def settled(state: ProgrammingState): ProgrammingState = state match {
    case PseudoProgrammingState(editor: ConvertibleToProgrammingState.CodeEditorState, _) =>
      editor.convertToLanguage(editor.associatedLanguage).toOption.getOrElse(state)
    case other => other
  }

  // The current wire schema, derived from typed payloads; persisted names are explicit literals.
  private enum Payload derives ReadWriter {
    @upickle.implicits.key("SnapStructured")
    case SnapStructured(value: ProgrammingStateSnapStructured)
    @upickle.implicits.key("TextBased")
    case TextBased(value: ProgrammingStateTextBased)
    @upickle.implicits.key("Expression")
    case Expression(value: ProgrammingStateBeExpression)
    @upickle.implicits.key("Pseudo")
    case Pseudo(value: PseudoProgrammingState)
  }
  /** Writes the current schema; reads it, or else an answer written by the version deployed for the GdP course as a
    * [[PseudoProgrammingState]] ([[GdpDeployedData.programmingState]], the persisted-data policy's single exception).
    */
  given ReadWriter[ProgrammingState] =
    readwriter[ujson.Value].bimap(state => writeJs(state match {
      case value: ProgrammingStateSnapStructured => Payload.SnapStructured(value)
      case value: ProgrammingStateTextBased => Payload.TextBased(value)
      case value: ProgrammingStateBeExpression => Payload.Expression(value)
      case value: PseudoProgrammingState => Payload.Pseudo(value)
    }), json => scala.util.Try(JsonText.read[Payload](json)).fold(failure => GdpDeployedData.programmingState(json).getOrElse(throw failure), {
      case Payload.SnapStructured(value) => value
      case Payload.TextBased(value) => value
      case Payload.Expression(value) => value
      case Payload.Pseudo(value) => value
    }))

  lazy val serializer: it.evadid.core.util.io.Serializer[ProgrammingState] =
    it.evadid.core.util.io.Serializer.fromUpickleJson

}

/** Something held as an answer that is no state yet: an answer written by the version deployed for the GdP course or a
  * code editor's TEMPORARY state with its drafts. Its use is discouraged: it exists only for that legacy data and for
  * temporary editor states; every other answer is a real state. Reading it (graders, runs, conversions) reads its
  * conversion ([[converted]]) without writing it; the answer changes only when the student converts it (Eva's dialog,
  * a save; [[ProgrammingState.settled]] for an editor's state).
  *
  * `hash` is its identity, the reference feedback uses for it ([[ProgrammingState.reference]]): for a deployed answer
  * the fingerprint that version derived ([[ConvertibleToProgrammingState.LegacyProgrammingState.hash]]), for an editor
  * state the content key of its JSON ([[PseudoProgrammingState.of]]).
  */
final case class PseudoProgrammingState(convertible: ConvertibleToProgrammingState, hash: String) extends ProgrammingState {
  override def availableDependencies: Set[BeDependency] = convertible.availableDependencies

  /** Its conversion to its own language, with what converting changes and the dependencies it yields. */
  def converted: PipelineResult[it.evadid.vm.conversion.ConvertedState] =
    it.evadid.vm.conversion.ProgrammingStateConverter.convert(convertible, associatedLanguage, availableDependencies)
}

object PseudoProgrammingState {
  /** A deployed GdP answer held as it was written, identified by that version's fingerprint. */
  def of(legacy: ConvertibleToProgrammingState.LegacyProgrammingState): PseudoProgrammingState = PseudoProgrammingState(legacy, legacy.hash)

  /** An editor's state held as a TEMPORARY answer, identified by the content key of its JSON. */
  def of(editor: it.evadid.vm.editing.commits.CodeComponentEditorState): PseudoProgrammingState =
    PseudoProgrammingState(editor, it.evadid.core.util.crypto.ContentIdentity.key(writeJs(editor)))

  // Only a deployed answer and an editor's state are persisted as pseudo states; raw text becomes a state first.
  private enum Saved derives ReadWriter {
    @upickle.implicits.key("GdpDeployedAnswer")
    case Deployed(value: GdpDeployedData.DeployedAnswer)
    @upickle.implicits.key("CodeComponentEditorState")
    case Editor(value: it.evadid.vm.editing.commits.CodeComponentEditorState)
  }
  private final case class SavedPseudo(hash: String, convertible: Saved) derives ReadWriter

  given ReadWriter[PseudoProgrammingState] = readwriter[SavedPseudo].bimap(
    pseudo => SavedPseudo(pseudo.hash, pseudo.convertible match {
      case deployed: GdpDeployedData.DeployedAnswer => Saved.Deployed(deployed)
      case editor: it.evadid.vm.editing.commits.CodeComponentEditorState => Saved.Editor(editor)
      case other => throw IllegalArgumentException(s"${other.getClass.getSimpleName} is not persisted as a pseudo state.")
    }),
    saved => PseudoProgrammingState(saved.convertible match {
      case Saved.Deployed(value) => value
      case Saved.Editor(value) => value
    }, saved.hash))
}

@upickle.implicits.key("ProgrammingStateBeExpression")
final case class ProgrammingStateBeExpression(expression: BeExpression, availableDependencies: Set[BeDependency])
    extends ProgrammingState derives ReadWriter {
  /** Definitions the program calls without defining them and without a configured dependency providing them. */
  lazy val unknownDependency: Option[it.evadid.vm.code.defining.BeUnknownDependency] =
    it.evadid.vm.conversion.dependencies.UnknownDependencies.of(expression)
  /** The first class the program defines with the name of a class of a library it depends on, and that library: calls of
    * the name would be ambiguous, so reading such a state fails
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression]]).
    */
  lazy val libraryClassConflict: Option[(it.evadid.vm.code.defining.BeDefineClass, BeDependency)] = {
    val libraries = availableDependencies.flatMap(dependency =>
      dependency.definedClasses.map(_.name.universalInterpretation() -> dependency)).toMap
    expression.subtree.collectFirst {
      case owner: it.evadid.vm.code.defining.BeDefineClass if libraries.contains(owner.name.universalInterpretation()) =>
        owner -> libraries(owner.name.universalInterpretation())
    }
  }
  lazy val turtleCommandSites = TurtleProgramAnalysis.commandSites(expression)
  lazy val turtleCommandExecutionInfo: TurtleCommandExecutionInfo[Double] = TurtleCommandExecutionInfo(
    programExecution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle), turtleCommandSites, programExecution.status)
  /** The drawing of the completed commands; its trace is computed once for all comparisons. */
  lazy val turtleGraphic: TurtleGraphic = TurtleGraphic(turtleCommandExecutionInfo.completedCommands)
  private lazy val turtleComparisons =
    it.evadid.core.datastructures.storage.EvaDataCache[(TurtleGraphic, TurtleDrawingPolicy), TurtleGradingLogic.TurtleGraphicComparison](
      it.evadid.util.logging.derived.ConsoleLogger("TurtleComparisons"),
      it.evadid.core.datastructures.storage.SyncCacheFunction((expected, policy) =>
        TurtleGradingLogic.compare(turtleGraphic, expected, policy)))

  /** Graders and previews of the same target share one comparison of this immutable state; its line matching is lazy
    * and runs once.
    */
  def turtleComparison(expected: TurtleGraphic, policy: TurtleDrawingPolicy): TurtleGradingLogic.TurtleGraphicComparison =
    turtleComparisons.tryLoadingSync((expected, policy))(using scala.concurrent.ExecutionContext.global).get
  /** The startup run. */
  lazy val programExecution: it.evadid.vm.simulation.ProgramExecution = execute()

  /** The commands `module`'s functions executed in the startup run, e.g. `moduleCommands(BeModules.Turtle)`. */
  def moduleCommands[C](module: it.evadid.vm.modules.BeModule[C]): List[C] = programExecution.moduleCommands(module)

  def execute(entry: it.evadid.vm.simulation.ProgramEntry = it.evadid.vm.simulation.ProgramEntry.Startup,
      limits: it.evadid.vm.simulation.turtle.TurtleExecutionLimits = it.evadid.vm.simulation.turtle.TurtleExecutionLimits()
  ): it.evadid.vm.simulation.ProgramExecution =
    it.evadid.vm.simulation.BeProgramInterpreter.run(expression, entry, limits)

  override val toString: String = s"ProgrammingStateBeExpression(${expression.toString.take(300)})"
  /** Hashed once: conversions are cached per state ([[it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage]]),
    * and a block answer's tree is large.
    */
  override lazy val hashCode: Int = scala.util.hashing.MurmurHash3.caseClassHash(this)

}


object ProgrammingStateBeExpression {
  /** `expression` with the dependencies it calls into ([[KnownDependencies.requiredBy]]) and `dependencies`. */
  def of(expression: BeExpression, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateBeExpression =
    ProgrammingStateBeExpression(expression, dependencies ++ KnownDependencies.requiredBy(expression))
}

/** Full Snap project state. Converting representations preserves native project XML.
  * Executing or translating it reads it to the shared tree (converter 2, [[toBeExpression]]). Its meta information is an
  * attribute; its project XML ([[projectXml]]) also holds it in the scene header
  * ([[it.evadid.vm.conversion.snapexpression.SnapMetaHeader]]), so the native editor keeps it.
  */
@upickle.implicits.key("SnapStructured")
final case class ProgrammingStateSnapStructured(
    model: snap.SnapScalaModel.Document,
    metaInformation: SnapStateMetaInformation
) extends ProgrammingState {
  override def availableDependencies: Set[BeDependency] = metaInformation.availableDependencies
  def persistent: ProgrammingStateSnapStructured = copy(model = model.withoutGeneratedImages)
  def meaningfullyEquals(other: ProgrammingStateSnapStructured): Boolean =
    metaInformation == other.metaInformation && model.meaningfullyEquals(other.model)
  /** This project edited to `edited` (by Snap's editor): read with this state's meta information, which keeps the
    * entries of the variables and blocks the project still has; new project variables are the program's.
    */
  def withModel(edited: snap.SnapScalaModel.Document): ProgrammingStateSnapStructured =
    scala.util.Try(it.evadid.vm.conversion.snapexpression.SnapMetaHeader.kept(edited, metaInformation)).toOption
      .fold(copy(model = edited))(kept => ProgrammingStateSnapStructured(edited, kept).resolved)

  /** This state with its name conflicts resolved ([[it.evadid.vm.conversion.snapexpression.SnapNameConflicts]]). */
  private def resolved: ProgrammingStateSnapStructured = {
    // A project the reader cannot map (unfinished, or with unknown content) keeps its names, as its conversion fails anyway.
    val (model, meta) = scala.util.Try(it.evadid.vm.conversion.snapexpression.SnapNameConflicts.resolved(this.model, metaInformation))
      .getOrElse(this.model -> metaInformation)
    ProgrammingStateSnapStructured(model, meta)
  }

  /** The project's XML, its scene header holding this state's meta information; a project whose header already holds
    * its libraries, variables and blocks (or which needs none) stays as it is.
    */
  lazy val projectXml: String = {
    val header = it.evadid.vm.conversion.snapexpression.SnapMetaHeader.of(model).getOrElse(SnapStateMetaInformation(Set.empty))
    if header.availableDependencies == metaInformation.availableDependencies && header.variables == metaInformation.variables &&
      header.functions == metaInformation.functions then model.toXml
    else it.evadid.vm.conversion.snapexpression.SnapMetaHeader.withMeta(model, metaInformation).toXml
  }
}

object ProgrammingStateSnapStructured {
  lazy val empty: ProgrammingStateSnapStructured = fromModel(BeToSnap.empty)
  lazy val mini: ProgrammingStateSnapStructured = fromModel(BeToSnap.mini)

  /** The project model of Snap XML, as Snap's editor saved it; unreadable XML fails. */
  def model(xml: String): snap.SnapScalaModel.Document =
    it.evadid.vm.conversion.ProgrammingStateConverter.snapDocument(xml).fold(failure => throw failure.unparsable(), identity)

  /** Raw Snap XML to its project state, the one converter for Snap text; blank XML is the [[empty]] project, unreadable
    * XML fails. Its meta information is what the scene header holds; without it, every project variable is the
    * program's and numbers are `float`. Its dependencies are `dependencies`, the project's context (e.g. the exercise's).
    */
  def fromRaw(xml: String, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapStructured =
    if xml.trim.isEmpty then empty.copy(metaInformation = empty.metaInformation.copy(availableDependencies = empty.availableDependencies ++ dependencies))
    else fromModel(model(xml), dependencies)

  /** A project model to its state, its meta information read from its scene header (see [[fromRaw]]). */
  private def fromModel(parsed: snap.SnapScalaModel.Document, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapStructured = {
    val header = it.evadid.vm.conversion.snapexpression.SnapMetaHeader.of(parsed).getOrElse(SnapStateMetaInformation(Set.empty))
    ProgrammingStateSnapStructured(parsed, header.copy(availableDependencies = header.availableDependencies ++ dependencies)).resolved
  }

  /** Converter 3 for Snap: `program` as a Snap project, with the meta information its structure implies
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.toSnapDocument]]).
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for programs without a Snap form
    */
  def of(program: ProgrammingStateBeExpression, humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
      it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateSnapStructured = {
    val (model, meta) = it.evadid.vm.conversion.ProgrammingStateConverter.toSnapDocument(program, humanLanguage).toEither
      .fold(error => throw error, identity)
    ProgrammingStateSnapStructured(model, meta)
  }

  @upickle.implicits.key("Saved")
  private case class Saved(model: snap.SnapScalaModel.Document, metaInformation: SnapStateMetaInformation) derives ReadWriter
  given ReadWriter[ProgrammingStateSnapStructured] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.model.withoutGeneratedImages, state.metaInformation),
    saved => ProgrammingStateSnapStructured(saved.model.withoutGeneratedImages, saved.metaInformation))
}

/** A Java or Python program as THE answer state of its languages: its text ([[modules]], Java or Python source modules,
  * whose languages may be mixed) and its libraries, the state's central form. Derived from it, by the frontend's cached
  * parse step, is its Parsed layer ([[parsed]]), which adds nothing the text does not hold (D9); [[raw]] is the same
  * program as the pipeline's Layer 0. Equal texts and libraries are equal states; only they are persisted.
  *
  * Its three converters are the pipeline's: text to state is the parse step
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]), state to `BeExpression` the rest of the reading
  * route ([[it.evadid.vm.conversion.ProgrammingStateConverter.read]]), and `BeExpression` to state the language's writer
  * followed by the parse step ([[ProgrammingStateTextBased.of]]).
  *
  * The structure editors edit one module at a time ([[singleModules]]: each a
  * [[ProgrammingStateTextBased.SingleModule]] with its one text, read as owners,
  * [[it.evadid.vm.editing.text.ProgramOwners]]: classes, Python's module); their drafts stay in the editor until
  * committed ([[it.evadid.vm.editing.commits.CodeComponentEditorState]]). The program as a whole has a text per module
  * ([[moduleTexts]]).
  */
final case class ProgrammingStateTextBased(modules: Vector[it.evadid.vm.conversion.project.TextBasedProgramModule],
    availableDependencies: Set[BeDependency]) extends ProgrammingState {
  require(modules.nonEmpty && modules.forall(module => Set(Java, Python)(module.format.kind.language) &&
    module.format.encoding == it.evadid.vm.conversion.project.ModuleEncoding.Source), "A text-based state is Java or Python source modules.")
  import ProgrammingStateTextBased.SingleModule

  /** The program as the pipeline's Layer 0 (checks that module ids are unique); its hash is computed once. */
  lazy val raw: it.evadid.vm.conversion.project.RawProgram = it.evadid.vm.conversion.project.RawProgram.of(modules.head, modules.tail, availableDependencies)

  /** The case class hash, computed once: histories and caches hash answers whenever they look one up. */
  override lazy val hashCode: Int = scala.util.hashing.MurmurHash3.caseClassHash(this)

  /** Each module's text, in module order. */
  def moduleTexts: Vector[String] = modules.map(_.text)

  /** Each module as a program of its own, with the libraries: the structure editors edit and draw one module at a
    * time.
    */
  lazy val singleModules: Vector[SingleModule] = modules.map(SingleModule(_, availableDependencies))

  /** The module a Python program's module box shows and edits as its module code: the first one holding module code,
    * else the first module (a state has one by construction).
    */
  private lazy val scriptSingleModule: SingleModule = singleModules.find(_.mainScript.trim.nonEmpty).getOrElse(singleModules.head)

  /** The id of the module whose module code a Python program's module box shows and edits ([[scriptSingleModule]]). */
  lazy val scriptModule: it.evadid.vm.conversion.project.ModuleId = scriptSingleModule.module.id

  /** Its modules written in `language`, with its libraries: what an editor of `language` shows of a program whose
    * modules are written in several languages; `None` without one.
    */
  def modulesIn(language: ProgrammingLanguage): Option[ProgrammingStateTextBased] =
    Some(modules.filter(_.format.kind.language == language)).filter(_.nonEmpty).map(found => copy(modules = found))

  /** Its modules not written in `language`, which an editor of `language` does not show. */
  def modulesNotIn(language: ProgrammingLanguage): Vector[it.evadid.vm.conversion.project.TextBasedProgramModule] =
    modules.filterNot(_.format.kind.language == language)

  /** This program with its modules in `language` replaced by `edited`'s modules (where the first of them was), and
    * `edited`'s libraries: what an editor of `language` writes. The other modules stay.
    */
  def withModulesIn(language: ProgrammingLanguage, edited: ProgrammingStateTextBased): ProgrammingStateTextBased = {
    val first = modules.indexWhere(_.format.kind.language == language)
    val others = modulesNotIn(language)
    val position = if first < 0 then 0 else modules.take(first).count(_.format.kind.language != language)
    ProgrammingStateTextBased(others.take(position) ++ edited.modules ++ others.drop(position), edited.availableDependencies)
  }

  /** This program with `edited` in the place of its module of the same id (a module of another id added after the
    * others), and `edited`'s libraries.
    */
  def withModule(edited: SingleModule): ProgrammingStateTextBased = ProgrammingStateTextBased(
    if modules.exists(_.id == edited.module.id) then modules.map(module => if module.id == edited.module.id then edited.module else module)
    else modules :+ edited.module, edited.availableDependencies)

  /** The Parsed layer of its modules, read by the languages' parse steps (cached per program). */
  lazy val parsed: it.evadid.vm.conversion.ParsedProgram = it.evadid.vm.conversion.ProgrammingStateConverter.parse(this).orThrow

  /** The classes of all modules ([[SingleModule.definedClasses]]) in module order; of a class several modules define,
    * the first module's.
    */
  lazy val definedClasses: scala.collection.immutable.VectorMap[BeEntityName, String] =
    singleModules.flatMap(_.definedClasses).foldLeft(scala.collection.immutable.VectorMap.empty[BeEntityName, String]) { (found, owner) =>
      if found.contains(owner._1) then found else found + owner
    }

  /** The module code of its [[scriptModule]] (Python's module code, a `.jsh` module's loose statements); empty without
    * module code.
    */
  def mainScript: String = scriptSingleModule.mainScript

  /** This Python program with its module code's definitions moved above its script statements where its module code
    * sits on both sides of a class and that changes the text ([[SingleModule.inDefinitionOrder]]), as an editor saves
    * it once on opening; `None` otherwise. Only a program of one module is reordered so.
    */
  def inDefinitionOrder: Option[ProgrammingStateTextBased] = singleModules match {
    case Vector(only) => only.inDefinitionOrder.map(withModule)
    case _ => None
  }

  /** This program with `fullFunctionDefinition`, a function's whole source, as the function `functionName` of its start:
    * Java's method of the class holding the program's start ([[it.evadid.vm.editing.text.ProgramEntryPoint]], `Main`
    * without one) in the module defining that class (else the first), replacing the method of that name and parameter
    * list, or the only one of that name (other than `main`), else added at the class's end; Python's module function in
    * its [[scriptModule]], replacing the function of that name, else added before the module code's statement that
    * starts the program's main (`main()`, `Main.main()` or the main guard holding it,
    * [[it.evadid.vm.conversion.ProgrammingStateConverter.mainEntries]]), or at its end. The other modules and the
    * libraries stay.
    * @throws IllegalArgumentException when `fullFunctionDefinition` is no function named `functionName`, or the Java
    *   class to hold it is unfinished
    */
  def mergeInto(functionName: String, fullFunctionDefinition: String): ProgrammingStateTextBased =
    if associatedLanguage == Java then mergeIntoJava(functionName, fullFunctionDefinition)
    else mergeIntoPython(functionName, fullFunctionDefinition)

  private def mergeIntoJava(functionName: String, fullFunctionDefinition: String): ProgrammingStateTextBased = {
    import it.evadid.vm.conversion.layer.SourceText
    val incoming = it.evadid.vm.conversion.ProgrammingStateConverter.source(s"class Merged {\n${fullFunctionDefinition.trim}\n}", Java).declarations.allFunctions
      .filter(_.name == functionName) match {
      case Vector(function) => function
      case _ => throw IllegalArgumentException(s"The definition is not one method $functionName.")
    }
    val main = BeEntityName.fromCodeString("Main")
    val ownerName = it.evadid.vm.editing.text.ProgramEntryPoint.java(this) match {
      case it.evadid.vm.editing.text.ProgramEntryPoint.Java.Method(name, _) => name
      case it.evadid.vm.editing.text.ProgramEntryPoint.Java.Class(name) => name
      case it.evadid.vm.editing.text.ProgramEntryPoint.Java.Whole => main
    }
    // A state has a module by construction; a new class goes to the first.
    val target = singleModules.find(_.definedClasses.contains(ownerName)).getOrElse(singleModules.head)
    val source = target.definedClasses.getOrElse(ownerName, "public class Main {\n}")
    val owner = it.evadid.vm.editing.text.JavaMethodEditing.discover(source).headOption
      .getOrElse(throw IllegalArgumentException(s"The class ${ownerName.spelling(it.evadid.core.datastructures.language.AppLanguage.English)} is unfinished."))
    val named = owner.functions.filter(_.name == functionName)
    val replaced = named.find(it.evadid.vm.editing.text.JavaMethodEditing.sameParameters(_, incoming))
      .orElse(named match {
        case Vector(only) if functionName != "main" => Some(only)
        case _ => None
      })
    val draft = SourceText.dedent(fullFunctionDefinition)
    val merged = replaced match {
      case Some(function) =>
        val start = SourceText.indentationStart(source, function.span.start)
        val indent = source.substring(start, function.span.start)
        source.substring(0, start) + draft.linesIterator.map(line => if line.isEmpty then "" else indent + line).mkString("\n") +
          source.substring(function.span.end)
      case None =>
        val brace = owner.body.end
        val before = source.substring(0, brace).reverse.dropWhile(_.isWhitespace).reverse
        val separator = if owner.members.isEmpty then "\n" else "\n\n"
        before + separator + SourceText.indent(draft) + "\n" + source.substring(brace)
    }
    val classes = target.definedClasses
    withModule(target.withClasses(if classes.contains(ownerName) then classes.toVector.map((name, code) => name -> (if name == ownerName then merged else code))
      else classes.toVector :+ (ownerName -> merged)))
  }

  private def mergeIntoPython(functionName: String, fullFunctionDefinition: String): ProgrammingStateTextBased = {
    import it.evadid.vm.conversion.layer.SourceText
    val draft = SourceText.dedent(fullFunctionDefinition)
    require(it.evadid.vm.editing.text.PythonMethodEditing.functions(draft, moduleScope = true).map(_.name) == Vector(functionName),
      s"The definition is not one function $functionName.")
    val target = scriptSingleModule
    val mainScript = target.mainScript
    val script = it.evadid.vm.editing.text.PythonMethodEditing.functions(mainScript, moduleScope = true).find(_.name == functionName) match {
      case Some(function) =>
        // The function's span ends with its last line's break, which stays.
        val replaced = mainScript.substring(function.span.start, function.span.end)
        mainScript.substring(0, function.span.start) + draft + replaced.drop(replaced.stripTrailing.length) + mainScript.substring(function.span.end)
      case None =>
        import it.evadid.vm.conversion.ProgrammingStateConverter
        val startsMain = ProgrammingStateConverter.mainEntries(this).toOption.exists(_.nonEmpty)
        // Then the module code's last statement besides comments and imports starts it: the call, or the main guard.
        val start = if !startsMain then None else ProgrammingStateConverter.source(mainScript, Python).statements.lastOption.map(_.start)
        start.fold((mainScript.stripTrailing + "\n\n" + draft).trim + "\n")(offset =>
          (mainScript.substring(0, offset).stripTrailing + "\n\n" + draft + "\n\n" + mainScript.substring(offset)).trim + "\n")
    }
    withModule(target.withOwners(target.definedClasses.toVector :+ (it.evadid.vm.editing.text.PythonMethodEditing.module -> script)))
  }

  /** Execute this Python program of one module on the supplied worker client, preserving stdout/stderr on the console;
    * another program fails, as the worker runs one Python text. Turtle operations print their calls; they do not create
    * a drawing window.
    */
  def startExecution()(using client: ExecutionClient, ec: ExecutionContext): Future[RunPythonResult] = singleModules match {
    case Vector(only) if only.associatedLanguage == Python =>
      val request = WorkerCommands.RunPythonRequest(only.text, turtleCalls = it.evadid.vm.simulation.python.PythonTurtleCalls.Logged)
      val command = ExecutionCommand(WorkerCommands.runPython.name, upickle.default.writeJs(request))
      val logger = BasicLogger()
      client.executeResponse(logger, command).map { response =>
        response.result match {
          case Right(encoded) =>
            val result = encoded.getAs[RunPythonResult]
            print(result.stdout)
            Console.err.print(result.stderr)
            result
          case Left(error) =>
            print(response.additionalOutput.loggerOut)
            Console.err.print(response.additionalOutput.loggerError)
            throw error
        }
      }
    case _ => Future.failed(UnsupportedOperationException("Only a Python program of one module runs directly."))
  }

  /** Its module texts, separated by a blank line. */
  override def toString: String = moduleTexts.mkString("\n\n")
}

object ProgrammingStateTextBased {
  type Owners = Vector[(BeEntityName, String)]

  /** One module of a text-based program as a program of its own, with the program's libraries: what the structure
    * editors edit and draw, read as its text's owners ([[it.evadid.vm.editing.text.ProgramOwners]]: classes, Python's
    * module code). It has exactly one text, so its owners are always defined.
    */
  final case class SingleModule(module: it.evadid.vm.conversion.project.TextBasedProgramModule, availableDependencies: Set[BeDependency]) {
    /** The module as a text-based state of its own (what the pipeline reads). */
    lazy val state: ProgrammingStateTextBased = ProgrammingStateTextBased(Vector(module), availableDependencies)

    /** Its text, as the structure editors edit it. */
    def text: String = module.text

    def associatedLanguage: ProgrammingLanguage = module.format.kind.language

    /** The Parsed layer of its text, read by the language's parse step (cached per text). */
    def parsed: it.evadid.vm.conversion.ParsedProgram = state.parsed

    /** Whether it holds module code beside its classes (Python's, Java's loose statements `.jsh`), which the structure
      * editors edit as an owner of its own.
      */
    def holdsModuleCode: Boolean = module.format.kind.holdsModuleCode

    /** The text as the owners the structure editors edit, in program order. */
    lazy val owners: Owners = it.evadid.vm.editing.text.ProgramOwners.of(parsed, text, holdsModuleCode)

    /** The classes: the owners without the module code. */
    def definedClasses: scala.collection.immutable.VectorMap[BeEntityName, String] =
      scala.collection.immutable.VectorMap.from(owners.filterNot(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module))

    /** The module code: the text besides its classes (Python's, a `.jsh` module's loose statements); empty for a Java
      * compilation unit.
      */
    def mainScript: String = owners.find(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module).fold("")(_._2)

    /** This module with its text replaced by `edited`, nothing read. */
    def withModuleText(edited: String): SingleModule = copy(module = module.copy(text = edited))

    /** This module with its text replaced by `edited`, read as raw text keeping the libraries ([[readModule]]); a `.jsh`
      * module's loose statements stay its text, trimmed.
      */
    def withText(edited: String): SingleModule =
      if module.format.kind == it.evadid.vm.conversion.project.SourceKind.JavaStatements then withModuleText(edited.trim)
      else {
        val read = readModule(edited, associatedLanguage, availableDependencies)
        SingleModule(module.copy(text = read.text), read.availableDependencies)
      }

    /** This module with its owners replaced by `edited`, each where it was read from, the rest of the text as written
      * ([[it.evadid.vm.editing.text.ProgramOwners.written]]): the libraries stay.
      */
    def withOwners(edited: Owners): SingleModule =
      withModuleText(it.evadid.vm.editing.text.ProgramOwners.written(parsed, text, edited, holdsModuleCode).text)

    /** This module with the classes `classes` (Python's module code stays). */
    def withClasses(classes: Iterable[(BeEntityName, String)]): SingleModule =
      withOwners(classes.toVector ++ owners.filter(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module))

    /** This Python module with its module code's definitions moved above its script statements where its module code
      * sits on both sides of a class and that changes the text
      * ([[it.evadid.vm.editing.text.ProgramOwners.inDefinitionOrder]]); `None` otherwise.
      */
    def inDefinitionOrder: Option[SingleModule] =
      it.evadid.vm.editing.text.ProgramOwners.inDefinitionOrder(parsed, text).map(withModuleText)

    /** Its text, as a state's is its module texts. */
    override def toString: String = text
  }

  object SingleModule {
    /** `text` in `language` as a module of its own, with `dependencies`; nothing is read. */
    def of(language: ProgrammingLanguage, text: String, dependencies: Set[BeDependency]): SingleModule =
      SingleModule(it.evadid.vm.conversion.project.TextBasedProgramModule(it.evadid.vm.conversion.project.ModuleId.forKind(kind(language)),
        it.evadid.vm.conversion.project.ModuleFormat(kind(language), it.evadid.vm.conversion.project.ModuleEncoding.Source), text), dependencies)
  }

  /** The kind a text of `language` is read as. */
  def kind(language: ProgrammingLanguage): it.evadid.vm.conversion.project.SourceKind =
    it.evadid.vm.conversion.project.SourceKind.ofText(language).filter(_ => language == Java || language == Python)
      .getOrElse(throw IllegalArgumentException(s"$language source has no text-based state."))

  /** `text` in `language` as its program's only module, with `dependencies`; nothing is read. */
  def single(language: ProgrammingLanguage, text: String, dependencies: Set[BeDependency]): ProgrammingStateTextBased =
    SingleModule.of(language, text, dependencies).state

  /** The empty program of `language`. */
  def empty(language: ProgrammingLanguage): ProgrammingStateTextBased = single(language, "", Set.empty)

  /** Converter 1 for Java and Python: raw text read by the language's parse step as the only module
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]], which also keeps the reading's warnings).
    * @throws IllegalArgumentException for another language
    */
  def fromRaw(text: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateTextBased =
    it.evadid.vm.conversion.ProgrammingStateConverter.readState(text, language, dependencies).orThrow match {
      case state: ProgrammingStateTextBased => state
      case _ => throw IllegalArgumentException(s"$language source has no text-based state.")
    }

  /** Raw text read as by [[fromRaw]], as the one module it reads (with the libraries reading keeps). */
  def readModule(text: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): SingleModule =
    // The parse step reads raw text as its program's only module.
    fromRaw(text, language, dependencies).singleModules.head

  private lazy val emptyPrograms: Map[ProgrammingLanguage, String] = Seq(Java, Python).map(language =>
    language -> it.evadid.vm.conversion.ProgrammingStateConverter.writtenModule(
      ProgrammingStateBeExpression.of(it.evadid.vm.BeProgram.empty.fullProgram), language,
      it.evadid.core.datastructures.language.AppLanguage.English).orThrow).toMap

  /** The text of the empty program written in `language`, which a blank text reads as: Java's `Main` class with an
    * empty entry point, Python's entry function, called at the end.
    */
  def emptyProgramText(language: ProgrammingLanguage): String = emptyPrograms(language)

  /** Converter 3 for Java and Python (D2): `program` written as `language`'s module text
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.writtenModule]], the writer's patterns applied), names spelled
    * in `humanLanguage`, keeping the program's libraries; its tree is the parse step's.
    */
  def of(program: ProgrammingStateBeExpression, language: ProgrammingLanguage,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
        it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateTextBased = {
    single(language, it.evadid.vm.conversion.ProgrammingStateConverter.writtenModule(program, language, humanLanguage).orThrow,
      program.availableDependencies)
  }

  /** Persisted as its text (D1, D9): each module's id, kind and text, and the libraries (by name where the registry
    * has them). The tree is read again by the cached parse step.
    */
  private final case class SavedModule(id: it.evadid.vm.conversion.project.ModuleId, kind: it.evadid.vm.conversion.project.SourceKind,
      text: String) derives ReadWriter
  private final case class Saved(modules: Vector[SavedModule], dependencies: Set[BeDependency]) derives ReadWriter

  given ReadWriter[ProgrammingStateTextBased] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.modules.map(module => SavedModule(module.id, module.format.kind, module.text)), state.availableDependencies),
    saved => {
      import it.evadid.vm.conversion.project.*
      val state = ProgrammingStateTextBased(saved.modules.map(module =>
        TextBasedProgramModule(module.id, ModuleFormat(module.kind, ModuleEncoding.Source), module.text)), saved.dependencies)
      state.raw // module ids are unique
      state
    })
}

