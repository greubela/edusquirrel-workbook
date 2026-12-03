package it.evadid.workbook.interactions.programming.state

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
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.code.defining.BeDependency

/** The source representation currently edited by a programming exercise.
  *
  * Its [[availableDependencies]] are part of the state: they are detected when text becomes a state and are kept by
  * edits and conversions, so they remain known while the program does not compile. A language state also carries its
  * [[ProgrammingStateMetaInformation]]; the `BeExpression` state carries none.
  */
sealed trait ProgrammingState {
  /** The libraries this program uses or may use. */
  def availableDependencies: Set[BeDependency]

  /** This program, also using `added`. */
  def withDependencies(added: Set[BeDependency]): ProgrammingState = this match {
    case state: ProgrammingStateBeExpression => state.copy(availableDependencies = state.availableDependencies ++ added)
    case state: ProgrammingStateSnapScalaModel => state.copy(metaInformation = state.metaInformation.copy(
      availableDependencies = state.availableDependencies ++ added))
    case state: ProgrammingStateInternalRepresentation => state.copy(raw = state.raw.copy(dependencies = state.availableDependencies ++ added))
  }

  /** Derivations where every library exists; see [[inEnvironment]]. */
  lazy val derivations: it.evadid.vm.conversion.ProgrammingStateDerivations =
    new it.evadid.vm.conversion.ProgrammingStateDerivations(this, ProgrammingEnvironment.all)
  private lazy val environmentDerivations =
    it.evadid.core.datastructures.storage.AsyncDataCache[ProgrammingEnvironment, it.evadid.vm.conversion.ProgrammingStateDerivations](
      it.evadid.util.logging.derived.ConsoleLogger("ProgrammingState"),
      it.evadid.core.datastructures.storage.SyncCacheFunction(environment =>
        new it.evadid.vm.conversion.ProgrammingStateDerivations(this, environment)))

  /** Parsing, conversions and analyses of this state in an exercise providing `environment`'s libraries; calls into
    * other libraries become its unknown dependency. Each environment's derivations are computed once per state.
    */
  def inEnvironment(environment: ProgrammingEnvironment): it.evadid.vm.conversion.ProgrammingStateDerivations =
    if environment == ProgrammingEnvironment.all then derivations
    else environmentDerivations.tryLoadingSync(environment)(using scala.concurrent.ExecutionContext.global).get
  /** This program in `language`, its names spelled in `humanLanguage` where the exercise's name dictionary gives them
    * several spellings ([[it.evadid.vm.conversion.dependencies.ProgrammingEnvironment.names]]).
    */
  def convertToLanguage(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage = it.evadid.core.datastructures.language.AppLanguage.English)
      : it.evadid.vm.conversion.ConversionResult = derivations.convertToLanguage(language, humanLanguage)
  def toBeExpression: ProgrammingStateBeExpression = derivations.expression
  /** Java source text of this state. */
  def toJavaCode: String = derivations.javaCode
  /** Python source text of this state. */
  def toPythonCode: String = derivations.pythonCode
  /** Snap project XML of this state. */
  def toSnapXml: String = derivations.snapXml
  /** The Snap project of this state; unreadable or unconvertible programs fail like their conversion. */
  def toSnapScalaModel: ProgrammingStateSnapScalaModel = derivations.snapModel.fold(failure => throw failure, identity)
  /** This program as a Java state: a Java state itself, otherwise converter 3 of [[toBeExpression]]. */
  def toJavaState: ProgrammingStateInternalRepresentation = derivations.javaState
  /** This program as a Python state: a Python state itself, otherwise converter 3 of [[toBeExpression]]. */
  def toPythonState: ProgrammingStateInternalRepresentation = derivations.pythonState

  def associatedLanguage: ProgrammingLanguage = this match {
    case _: ProgrammingStateSnapScalaModel => SnapLanguage
    case state: ProgrammingStateInternalRepresentation => state.raw.modules.head.format.kind.language
    case _: ProgrammingStateBeExpression => EvaLanguage
  }

  def fingerprint(): String = this match {
    case ProgrammingStateBeExpression(expression, _) => s"expression:${expression.toString}"
    case snap: ProgrammingStateSnapScalaModel => s"snap:${snap.projectXml}"
    case state: ProgrammingStateInternalRepresentation => s"${state.associatedLanguage.name.toLowerCase}:${state.text}"
  }
}

/** A program in a language's own source: Java, Python or Snap, with the meta information its conversions need. */
sealed trait ProgrammingLanguageState extends ProgrammingState {
  def metaInformation: ProgrammingStateMetaInformation
  def availableDependencies: Set[BeDependency] = metaInformation.availableDependencies
}

object ProgrammingState {
  /** The importance of an answer change, from the states: a change only of the uncommitted sources an editor shows is
    * TEMPORARY, a commit leaving some of them uncommitted MINOR, everything else MAJOR.
    */
  def importance(change: it.evadid.workbook.history.InteractionState.InteractionStateChange[ProgrammingState]): it.evadid.workbook.sync.UpdateImportance = {
    import it.evadid.workbook.sync.UpdateImportance.{MAJOR, MINOR, TEMPORARY}
    def committed(state: ProgrammingState): ProgrammingState = state match {
      case value: ProgrammingStateInternalRepresentation => value.copy(uncommitted = None)
      case other => other
    }
    val (before, after) = (change.lastState.value, change.newState.value)
    if committed(before) == committed(after) && before != after then TEMPORARY
    else if hasUncommitted(after) then MINOR
    else MAJOR
  }

  /** Whether an editor shows changes not yet committed to `state`. */
  def hasUncommitted(state: ProgrammingState): Boolean = state match {
    case value: ProgrammingStateInternalRepresentation => value.uncommitted.nonEmpty
    case _ => false
  }

  /** `state` with its uncommitted changes up to unreadable statements committed and the importance of that change, for
    * exercises' [[it.evadid.workbook.abstractions.WorkbookInteractionElement.withShownEditsCommitted]]; `None` when
    * nothing is uncommitted.
    */
  def withShownEditsCommitted(state: ProgrammingState): Option[(ProgrammingState, it.evadid.workbook.sync.UpdateImportance)] =
    Option.when(hasUncommitted(state)) {
      val result = committed(state, it.evadid.vm.editing.commits.CommitSize.Unreadable)
      result -> (if hasUncommitted(result) then it.evadid.workbook.sync.UpdateImportance.MINOR else it.evadid.workbook.sync.UpdateImportance.MAJOR)
    }

  /** `state` with its uncommitted changes up to `upTo` committed; other states have none. */
  def committed(state: ProgrammingState, upTo: it.evadid.vm.editing.commits.CommitSize): ProgrammingState = state match {
    case value: ProgrammingStateInternalRepresentation => value.committed(upTo)
    case other => other
  }

  /** The explicit state of `rawString` written in `language`: Java and Python its internal representation, read by the
    * language's parse step ([[ProgrammingStateInternalRepresentation.fromRaw]]), Snap XML its project model (blank XML
    * the empty project). Its dependencies are those the text uses, detected also when it does not compile, plus
    * `allowedDependencies`. This dispatches to the one raw-to-state converter of each language.
    * @throws IllegalArgumentException for a language without a programming state
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for unreadable Snap XML
    */
  def fromRaw(rawString: String, language: ProgrammingLanguage, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingState =
    language match {
      case Java | Python => ProgrammingStateInternalRepresentation.fromRaw(rawString, language, allowedDependencies)
      case SnapLanguage => ProgrammingStateSnapScalaModel.fromRaw(rawString, allowedDependencies)
      case other => throw IllegalArgumentException(s"$other source has no programming state.")
    }

  // The current wire schema, derived from typed payloads; Java and Python are always written as their internal
  // representation.
  private enum Payload derives ReadWriter {
    @upickle.implicits.key("SnapModel")
    case SnapModel(value: ProgrammingStateSnapScalaModel)
    @upickle.implicits.key("InternalRepresentation")
    case InternalRepresentation(value: ProgrammingStateInternalRepresentation)
    @upickle.implicits.key("Expression")
    case Expression(value: ProgrammingStateBeExpression)
  }
  /** Writes the current schema; reads it, or else an earlier one ([[MetaInformationPayload]], [[LegacyPayload]]). */
  given ReadWriter[ProgrammingState] =
    readwriter[ujson.Value].bimap(state => writeJs(state match {
      case value: ProgrammingStateSnapScalaModel => Payload.SnapModel(value)
      case value: ProgrammingStateInternalRepresentation => Payload.InternalRepresentation(value.copy(uncommitted = None))
      case value: ProgrammingStateBeExpression => Payload.Expression(value)
    }), json => scala.util.Try(read[Payload](json)).fold(failure =>
      scala.util.Try(read[MetaInformationPayload](json).state)
        .orElse(scala.util.Try(read[LegacyPayload](json).state)).getOrElse(throw failure), {
      case Payload.SnapModel(value) => value
      case Payload.InternalRepresentation(value) => value
      case Payload.Expression(value) => value
    }))

  /** A legacy Java or Python answer read again from its program text ([[it.evadid.vm.conversion.ProgrammingStateConverter.fromLegacy]]). */
  private def fromLegacy(legacy: ProgrammingStateLegacy): ProgrammingState =
    it.evadid.vm.conversion.ProgrammingStateConverter.fromLegacy(legacy).orThrow

  /** The Java and Python schema before the internal representation (states saved with `metaInformation` and an editor's
    * `uncommitted` sources), read only, as an exception to the persisted-data policy: the committed program text is
    * read again with its libraries and visibilities; uncommitted drafts are dropped.
    */
  private enum MetaInformationPayload derives ReadWriter {
    @upickle.implicits.key("JavaStructured")
    case JavaStructured(value: MetaInformationState.Java)
    @upickle.implicits.key("PythonStructured")
    case PythonStructured(value: MetaInformationState.Python)

    def state: ProgrammingState = this match {
      case JavaStructured(value) => fromLegacy(ProgrammingStateJavaStructured(value.definedClasses, value.metaInformation.availableDependencies))
      case PythonStructured(value) => fromLegacy(ProgrammingStatePythonStructured(value.definedClasses, value.mainScript,
        value.metaInformation.availableDependencies, value.metaInformation.visibilities))
    }
  }
  private sealed trait MetaInformationState
  private object MetaInformationState {
    final case class Sources(definedClasses: Map[BeEntityName, String], mainScript: String) derives ReadWriter
    @upickle.implicits.key("ProgrammingStateJavaStructured")
    final case class Java(definedClasses: Map[BeEntityName, String], metaInformation: JavaStateMetaInformation,
        uncommitted: Option[Map[BeEntityName, String]] = None) extends MetaInformationState derives ReadWriter
    @upickle.implicits.key("ProgrammingStatePythonStructured")
    final case class Python(definedClasses: Map[BeEntityName, String], mainScript: String, metaInformation: PythonStateMetaInformation,
        uncommitted: Option[Sources] = None) extends MetaInformationState derives ReadWriter
  }

  /** The schema before meta information (states saved with `usesDependencies`), read only, as an exception to the
    * persisted-data policy. Java and Python states are read again from their program text with their libraries; a Snap
    * project's type headers become its meta information.
    */
  private enum LegacyPayload derives ReadWriter {
    @upickle.implicits.key("SnapModel")
    case SnapModel(value: LegacyState.Snap)
    @upickle.implicits.key("JavaStructured")
    case JavaStructured(value: LegacyState.Java)
    @upickle.implicits.key("PythonStructured")
    case PythonStructured(value: LegacyState.Python)
    @upickle.implicits.key("Expression")
    case Expression(value: LegacyState.Expression)

    def state: ProgrammingState = this match {
      // Its type headers held what the meta information holds now.
      case SnapModel(value) => ProgrammingStateSnapScalaModel(value.model.withoutGeneratedImages,
        it.evadid.vm.conversion.snapexpression.SnapLegacyHeaders.metaInformation(value.model, value.usesDependencies))
      case JavaStructured(value) => fromLegacy(ProgrammingStateJavaStructured(value.definedClasses, value.usesDependencies))
      case PythonStructured(value) => fromLegacy(ProgrammingStatePythonStructured(value.definedClasses, value.mainScript, value.usesDependencies))
      case Expression(value) => ProgrammingStateBeExpression(value.expression, value.usesDependencies)
    }
  }
  private sealed trait LegacyState
  private object LegacyState {
    // Saved without a type tag, unlike the other states.
    final case class Snap(model: snap.SnapScalaModel.Document, usesDependencies: Set[BeDependency]) derives ReadWriter
    @upickle.implicits.key("ProgrammingStateJavaStructured")
    final case class Java(definedClasses: Map[BeEntityName, String], usesDependencies: Set[BeDependency]) extends LegacyState derives ReadWriter
    @upickle.implicits.key("ProgrammingStatePythonStructured")
    final case class Python(definedClasses: Map[BeEntityName, String], mainScript: String, usesDependencies: Set[BeDependency])
        extends LegacyState derives ReadWriter
    @upickle.implicits.key("ProgrammingStateBeExpression")
    final case class Expression(expression: BeExpression, usesDependencies: Set[BeDependency]) extends LegacyState derives ReadWriter
  }

  lazy val serializer: it.evadid.core.util.io.Serializer[ProgrammingState] =
    it.evadid.core.util.io.Serializer.fromUpickleJson

}

@upickle.implicits.key("ProgrammingStateBeExpression")
final case class ProgrammingStateBeExpression(expression: BeExpression, availableDependencies: Set[BeDependency])
    extends ProgrammingState derives ReadWriter {
  /** Definitions the program calls without defining them and without a configured dependency providing them. */
  lazy val unknownDependency: Option[it.evadid.vm.code.defining.BeUnknownDependency] =
    it.evadid.vm.conversion.dependencies.UnknownDependencies.of(expression)
  lazy val turtleCommandSites = TurtleProgramAnalysis.commandSites(expression)
  lazy val turtleCommandExecutionInfo: TurtleCommandExecutionInfo[Double] = TurtleCommandExecutionInfo(
    programExecution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle), turtleCommandSites, programExecution.status)
  /** The drawing of the completed commands; its trace is computed once for all comparisons. */
  lazy val turtleGraphic: TurtleGraphic = TurtleGraphic(turtleCommandExecutionInfo.completedCommands)
  private lazy val turtleComparisons =
    it.evadid.core.datastructures.storage.AsyncDataCache[(TurtleGraphic, TurtleDrawingPolicy), TurtleGradingLogic.TurtleGraphicComparison](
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

}


object ProgrammingStateBeExpression {
  /** `expression` with the dependencies it calls into ([[KnownDependencies.requiredBy]]) and `allowedDependencies`. */
  def of(expression: BeExpression, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateBeExpression =
    ProgrammingStateBeExpression(expression, allowedDependencies ++ KnownDependencies.requiredBy(expression))
}

/** Full Snap project state. Converting representations preserves native project XML.
  * Executing or translating this state still uses the existing checked subset converters. Its meta information is an
  * attribute, as for the other languages; its project XML ([[projectXml]]) also holds it in the scene header
  * ([[it.evadid.vm.conversion.snapexpression.SnapMetaHeader]]), so the native editor keeps it.
  */
@upickle.implicits.key("ProgrammingStateSnapScalaModel")
final case class ProgrammingStateSnapScalaModel(
    model: snap.SnapScalaModel.Document,
    metaInformation: SnapStateMetaInformation
) extends ProgrammingLanguageState {
  def persistent: ProgrammingStateSnapScalaModel = copy(model = model.withoutGeneratedImages)
  def meaningfullyEquals(other: ProgrammingStateSnapScalaModel): Boolean =
    metaInformation == other.metaInformation && model.meaningfullyEquals(other.model)
  /** This project edited to `edited` (by Snap's editor): read with this state's meta information, which keeps the
    * entries of the variables and blocks the project still has; new project variables are the program's.
    */
  def withModel(edited: snap.SnapScalaModel.Document): ProgrammingStateSnapScalaModel =
    scala.util.Try(it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchModelMapper.toProject(edited)).toOption.fold(copy(model = edited)) { project =>
      val variables = project.variables.map(_.name.trim).toSet
      val blocks = project.customDefinitions.map(definition => snap.SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec)).toSet
      ProgrammingStateSnapScalaModel(edited, metaInformation.copy(variables = metaInformation.variables.filter((name, _) => variables(name)),
        functions = metaInformation.functions.filter((name, _) => blocks(name)))).resolved
    }

  /** This state with its name conflicts resolved ([[it.evadid.vm.conversion.snapexpression.SnapNameConflicts]]) and the
    * libraries its blocks call added.
    */
  private def resolved: ProgrammingStateSnapScalaModel = {
    // A project the reader cannot map (unfinished, or with unknown content) keeps its names, as its conversion fails anyway.
    val (model, meta) = scala.util.Try(it.evadid.vm.conversion.snapexpression.SnapNameConflicts.resolved(this.model, metaInformation))
      .getOrElse(this.model -> metaInformation)
    val used = it.evadid.vm.conversion.ProgrammingStateConverter.readSnap(model, meta)
      .toOption.map(KnownDependencies.requiredBy(_))
      .getOrElse(Nil)
    ProgrammingStateSnapScalaModel(model, meta.copy(availableDependencies = meta.availableDependencies ++ used))
  }

  /** The project's XML, its scene header holding this state's meta information; a project whose header already holds
    * its variables and blocks (or which needs none) stays as it is.
    */
  lazy val projectXml: String = {
    val header = it.evadid.vm.conversion.snapexpression.SnapMetaHeader.of(model).getOrElse(SnapStateMetaInformation(Set.empty))
    if header.variables == metaInformation.variables && header.functions == metaInformation.functions then model.toXml
    else it.evadid.vm.conversion.snapexpression.SnapMetaHeader.withMeta(model, metaInformation).toXml
  }
}

object ProgrammingStateSnapScalaModel {
  lazy val empty: ProgrammingStateSnapScalaModel = fromModel(BeToSnap.empty)
  lazy val mini: ProgrammingStateSnapScalaModel = fromModel(BeToSnap.mini)

  /** The project model of Snap XML, as Snap's editor saved it; unreadable XML fails. */
  def model(xml: String): snap.SnapScalaModel.Document =
    it.evadid.vm.conversion.ProgrammingStateConverter.snapDocument(xml).fold(failure => throw failure.unparsable(), identity)

  /** Raw Snap XML to its project state, the one converter for Snap text; blank XML is the [[empty]] project, unreadable
    * XML fails. Its meta information is what the scene header holds; without it, every project variable is the
    * program's and numbers are `float`. The dependencies are those its blocks call into and `allowedDependencies`.
    */
  def fromRaw(xml: String, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapScalaModel =
    if xml.trim.isEmpty then empty.withDependencies(allowedDependencies).asInstanceOf[ProgrammingStateSnapScalaModel]
    else fromModel(model(xml), allowedDependencies)

  /** A project model to its state, its meta information read from its scene header (see [[fromRaw]]). */
  private def fromModel(parsed: snap.SnapScalaModel.Document, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapScalaModel = {
    val header = it.evadid.vm.conversion.snapexpression.SnapMetaHeader.of(parsed).getOrElse(SnapStateMetaInformation(Set.empty))
    ProgrammingStateSnapScalaModel(parsed, header.copy(availableDependencies = header.availableDependencies ++ allowedDependencies)).resolved
  }

  /** Converter 3 for Snap: `program` as a Snap project, with the meta information its structure implies
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.toSnapDocument]]).
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for programs without a Snap form
    */
  def of(program: ProgrammingStateBeExpression, humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
      it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateSnapScalaModel = {
    val (model, meta) = it.evadid.vm.conversion.ProgrammingStateConverter.toSnapDocument(program, humanLanguage).toEither
      .fold(error => throw error, identity)
    ProgrammingStateSnapScalaModel(model, meta)
  }

  @upickle.implicits.key("Saved")
  private case class Saved(model: snap.SnapScalaModel.Document, metaInformation: SnapStateMetaInformation) derives ReadWriter
  given ReadWriter[ProgrammingStateSnapScalaModel] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.model.withoutGeneratedImages, state.metaInformation),
    saved => ProgrammingStateSnapScalaModel(saved.model.withoutGeneratedImages, saved.metaInformation))
}

/** A Java or Python program as THE answer state of its language: its text ([[raw]], Layer 0: one module with its meta
  * information, and the program's libraries) and, derived from it by the frontend's cached parse step, its Parsed layer
  * ([[parsed]]). Equal texts, meta information and libraries are equal states; only [[raw]] is persisted.
  *
  * Its three converters are the pipeline's: text to state is the parse step
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]), state to `BeExpression` the rest of the reading
  * route ([[it.evadid.vm.conversion.ProgrammingStateConverter.read]]), and `BeExpression` to state the language's writer
  * followed by the parse step ([[ProgrammingStateInternalRepresentation.of]]).
  *
  * The structure editors edit it as owners ([[it.evadid.vm.editing.text.ProgramOwners]]: classes, Python's module);
  * `uncommitted` holds the owners as an editor shows them while they differ from the committed text ([[edited]],
  * [[committed]]). It is not persisted (drafts may be lost on reload) and goes away with the editor's local state.
  */
final case class ProgrammingStateInternalRepresentation(raw: it.evadid.vm.conversion.project.RawProgram,
    uncommitted: Option[Vector[(BeEntityName, String)]] = None) extends ProgrammingLanguageState {
  require(raw.modules.size == 1 && Set(Java, Python)(raw.modules.head.format.kind.language),
    "An internal representation is one Java or Python module.")
  import ProgrammingStateInternalRepresentation.Owners

  override def availableDependencies: Set[BeDependency] = raw.dependencies

  /** What the text cannot show: Java's libraries; Python's libraries and the visibilities its names cannot show. */
  override def metaInformation: ProgrammingStateMetaInformation =
    if associatedLanguage == Java then JavaStateMetaInformation(raw.dependencies)
    else PythonStateMetaInformation(raw.dependencies, raw.modules.head.meta.visibilities)

  /** The program text (committed). */
  def text: String = raw.modules.head.text

  /** The Parsed layer of [[text]], read by the language's parse step (cached per text). */
  lazy val parsed: it.evadid.vm.conversion.ParsedProgram = it.evadid.vm.conversion.ProgrammingStateConverter.parse(raw).orThrow

  /** The committed text as the owners the structure editors edit, in program order. */
  lazy val owners: Owners = it.evadid.vm.editing.text.ProgramOwners.of(parsed, text)

  /** The classes: Java's owners; Python's owners without the module. */
  def definedClasses: scala.collection.immutable.VectorMap[BeEntityName, String] =
    scala.collection.immutable.VectorMap.from(owners.filterNot(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module))

  /** Python's module code: the text besides its classes; empty for Java. */
  def mainScript: String = owners.find(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module).fold("")(_._2)

  /** This program with its text replaced by `edited`, read as raw text keeping the meta information and libraries. */
  def withText(edited: String): ProgrammingStateInternalRepresentation =
    it.evadid.vm.conversion.ProgrammingStateConverter.readState(edited, associatedLanguage, availableDependencies, raw.modules.head.meta).orThrow

  /** This program with its owners replaced by `edited` ([[it.evadid.vm.editing.text.ProgramOwners.joined]]): the meta
    * information stays, and the libraries the new text calls are added.
    */
  def withOwners(edited: Owners): ProgrammingStateInternalRepresentation = {
    val joined = it.evadid.vm.editing.text.ProgramOwners.joined(associatedLanguage, edited)
    ProgrammingStateInternalRepresentation(raw.copy(modules = Vector(raw.modules.head.copy(text = joined)),
      dependencies = availableDependencies ++ KnownDependencies.detectedIn(joined, associatedLanguage, ProgrammingEnvironment.all)))
  }

  /** This program with the classes `classes` (Python's module code stays). */
  def withClasses(classes: Iterable[(BeEntityName, String)]): ProgrammingStateInternalRepresentation =
    withOwners(classes.toVector ++ owners.filter(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module))

  /** The owners as edited, committed or not. */
  def editedOwners: Owners = uncommitted.getOrElse(owners)

  /** The program as edited, committed or not. */
  def edited: ProgrammingStateInternalRepresentation = uncommitted.fold(this)(shown => copy(uncommitted = None).withOwners(shown))

  /** This answer with the edited owners of `view` (itself edited or not); the committed text stays, the view's libraries
    * are kept.
    */
  def withEdited(view: ProgrammingStateInternalRepresentation): ProgrammingStateInternalRepresentation = {
    val shown = view.editedOwners
    ProgrammingStateInternalRepresentation(raw.copy(dependencies = raw.dependencies ++ view.availableDependencies),
      Option.when(shown != owners)(shown))
  }

  /** This answer with its uncommitted changes up to `upTo` committed ([[it.evadid.vm.editing.commits.ProgramCommits]]). */
  def committed(upTo: it.evadid.vm.editing.commits.CommitSize): ProgrammingStateInternalRepresentation = uncommitted.fold(this) { shown =>
    val result = it.evadid.vm.editing.commits.ProgramCommits.committed(associatedLanguage, owners, shown, upTo).toVector
    val next = if result == owners then copy(uncommitted = None) else copy(uncommitted = None).withOwners(result)
    next.copy(uncommitted = Option.when(result != shown)(shown))
  }

  /** This program with `fullFunctionDefinition`, a function's whole source, as the function `functionName` of its start:
    * Java's method of the class holding the program's start ([[it.evadid.vm.editing.text.ProgramEntryPoint]], `Main`
    * without one), replacing the method of that name and parameter list, or the only one of that name (other than
    * `main`), else added at the class's end; Python's module function, replacing the function of that name, else added
    * before the module code's final call that starts the program (`main()`, `Main.main()`), or at its end. The meta
    * information stays.
    * @throws IllegalArgumentException when `fullFunctionDefinition` is no function named `functionName`
    */
  def mergeInto(functionName: String, fullFunctionDefinition: String): ProgrammingStateInternalRepresentation =
    if associatedLanguage == Java then mergeIntoJava(functionName, fullFunctionDefinition)
    else mergeIntoPython(functionName, fullFunctionDefinition)

  private def mergeIntoJava(functionName: String, fullFunctionDefinition: String): ProgrammingStateInternalRepresentation = {
    import it.evadid.vm.parsing.source.SourceText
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
    val source = definedClasses.getOrElse(ownerName, "class Main {\n}")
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
    val classes = definedClasses
    withClasses(if classes.contains(ownerName) then classes.toVector.map((name, code) => name -> (if name == ownerName then merged else code))
      else classes.toVector :+ (ownerName -> merged))
  }

  private def mergeIntoPython(functionName: String, fullFunctionDefinition: String): ProgrammingStateInternalRepresentation = {
    import it.evadid.vm.parsing.source.SourceText
    val draft = SourceText.dedent(fullFunctionDefinition)
    require(it.evadid.vm.editing.text.PythonMethodEditing.functions(draft, moduleScope = true).map(_.name) == Vector(functionName),
      s"The definition is not one function $functionName.")
    val script = it.evadid.vm.editing.text.PythonMethodEditing.functions(mainScript, moduleScope = true).find(_.name == functionName) match {
      case Some(function) =>
        // The function's span ends with its last line's break, which stays.
        val replaced = mainScript.substring(function.span.start, function.span.end)
        mainScript.substring(0, function.span.start) + draft + replaced.drop(replaced.stripTrailing.length) + mainScript.substring(function.span.end)
      case None =>
        val lines = mainScript.linesIterator.toVector
        val start = lines.lastIndexWhere(line => line.trim.nonEmpty && !line.startsWith(" ") && !line.startsWith("\t"))
        val startsProgram = start >= 0 && lines(start).trim.matches("([A-Za-z_][A-Za-z0-9_]*\\.)?main\\(\\)")
        if startsProgram then (lines.take(start).mkString("\n").stripTrailing + "\n\n" + draft + "\n\n" + lines.drop(start).mkString("\n")).trim + "\n"
        else (mainScript.stripTrailing + "\n\n" + draft).trim + "\n"
    }
    withOwners(definedClasses.toVector :+ (it.evadid.vm.editing.text.PythonMethodEditing.module -> script))
  }

  /** Execute this Python program on the supplied worker client, preserving stdout/stderr on the console.
    * Turtle operations print their calls; they do not create a drawing window.
    */
  def startExecution()(using client: ExecutionClient, ec: ExecutionContext): Future[RunPythonResult] = {
    require(associatedLanguage == Python, "Only Python programs run directly.")
    val request = WorkerCommands.RunPythonRequest(text, turtleCalls = it.evadid.vm.simulation.python.PythonTurtleCalls.Logged)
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
  }

  override def toString: String = text
}

object ProgrammingStateInternalRepresentation {
  type Owners = Vector[(BeEntityName, String)]

  /** The kind a text of `language` is read as. */
  def kind(language: ProgrammingLanguage): it.evadid.vm.conversion.project.SourceKind = language match {
    case Java => it.evadid.vm.conversion.project.SourceKind.JavaCompilationUnit
    case Python => it.evadid.vm.conversion.project.SourceKind.PythonModule
    case other => throw IllegalArgumentException(s"$other source has no internal representation.")
  }

  /** `text` in `language` as its program's only module, with `meta` and `dependencies`; nothing is read. */
  def single(language: ProgrammingLanguage, text: String, dependencies: Set[BeDependency],
      meta: it.evadid.vm.conversion.project.ModuleMeta = it.evadid.vm.conversion.project.ModuleMeta.empty): ProgrammingStateInternalRepresentation = {
    import it.evadid.vm.conversion.project.*
    ProgrammingStateInternalRepresentation(RawProgram(Vector(RawModule(ModuleId.forKind(kind(language)),
      ModuleFormat(kind(language), ModuleEncoding.Source), text, meta)), dependencies))
  }

  /** The empty program of `language`. */
  def empty(language: ProgrammingLanguage): ProgrammingStateInternalRepresentation = single(language, "", Set.empty)

  /** Converter 1 for Java and Python: raw text read by the language's parse step
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]], which also keeps the reading's warnings).
    */
  def fromRaw(text: String, language: ProgrammingLanguage, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateInternalRepresentation =
    it.evadid.vm.conversion.ProgrammingStateConverter.readState(text, language, allowedDependencies).orThrow

  /** The program of an empty Python module written: an explicit entry point, called at the end. */
  private lazy val emptyPythonModule: String =
    it.evadid.vm.conversion.ProgrammingStateConverter.written(ProgrammingStateBeExpression.of(it.evadid.vm.BeProgram.empty.fullProgram),
      it.evadid.vm.conversion.project.SourceKind.PythonModule).orThrow.globalCode.fold("")(_.text).trim
  private lazy val emptyPrograms: Map[ProgrammingLanguage, String] = Seq(Java, Python).map(language =>
    language -> of(ProgrammingStateBeExpression.of(it.evadid.vm.BeProgram.empty.fullProgram), language).text).toMap

  /** The text of the empty program written in `language`, which a blank text reads as: Java's `Main` class with an
    * empty entry point, Python's entry function, called at the end.
    */
  def emptyProgramText(language: ProgrammingLanguage): String = emptyPrograms(language)

  /** Converter 3 for Java and Python (D2): `program` written by `language`'s writer
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.written]]; Java's global code as `Main`, Python's classes before
    * its module code), names spelled in `humanLanguage`, keeping the program's libraries and, as Python's module meta
    * information, the visibilities Python cannot show; its tree is the parse step's.
    */
  def of(program: ProgrammingStateBeExpression, language: ProgrammingLanguage,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
        it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateInternalRepresentation = {
    val written = it.evadid.vm.conversion.ProgrammingStateConverter.written(program, kind(language), humanLanguage).toEither
      .fold(error => throw error, identity)
    language match {
      case Java => single(Java, it.evadid.vm.conversion.javacode.JavaWriter.classTexts(written).values.mkString("\n\n"), program.availableDependencies)
      case _ =>
        val (classes, writtenScript) = it.evadid.vm.conversion.pythoncode.PythonWriter.sources(written)
        val script = writtenScript.trim
        single(Python, it.evadid.vm.conversion.pythoncode.PythonModuleText.join(classes.values.toSeq,
          if script.isEmpty && classes.isEmpty then emptyPythonModule else script), program.availableDependencies,
          it.evadid.vm.conversion.project.ModuleMeta(visibilities = written.meta.visibilities))
    }
  }

  /** Persisted as its Layer 0 program (D1): module paths, kinds, texts and meta information, and the libraries. The tree
    * is read again by the cached parse step.
    */
  private final case class SavedModule(path: it.evadid.vm.conversion.project.ModuleId, kind: it.evadid.vm.conversion.project.SourceKind,
      text: String, meta: it.evadid.vm.conversion.project.ModuleMeta = it.evadid.vm.conversion.project.ModuleMeta.empty) derives ReadWriter
  private final case class Saved(modules: Vector[SavedModule], dependencies: Set[BeDependency]) derives ReadWriter

  given ReadWriter[ProgrammingStateInternalRepresentation] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.raw.modules.map(module => SavedModule(module.id, module.format.kind, module.text, module.meta)), state.raw.dependencies),
    saved => {
      import it.evadid.vm.conversion.project.*
      ProgrammingStateInternalRepresentation(RawProgram(saved.modules.map(module =>
        RawModule(module.path, ModuleFormat(module.kind, ModuleEncoding.Source), module.text, module.meta)), saved.dependencies))
    })
}

/** Java and Python answers of earlier schemas, read only by [[ProgrammingState]]'s codec (the persisted-data exception)
  * and converted by [[it.evadid.vm.conversion.ProgrammingStateConverter.fromLegacy]]: their program text is read again by
  * the parse step, keeping their libraries and Python's visibilities. They are no answer states.
  */
sealed trait ProgrammingStateLegacy {
  def availableDependencies: Set[BeDependency]
}

/** A Java answer of an earlier schema: its classes' sources. */
final case class ProgrammingStateJavaStructured(definedClasses: Map[BeEntityName, String], availableDependencies: Set[BeDependency])
    extends ProgrammingStateLegacy

/** A Python answer of an earlier schema: its classes' sources, its module code and the visibilities its names cannot show. */
final case class ProgrammingStatePythonStructured(definedClasses: Map[BeEntityName, String], mainScript: String,
    availableDependencies: Set[BeDependency], visibilities: Map[String, it.evadid.vm.code.defining.BeVisibility] = Map.empty)
    extends ProgrammingStateLegacy
