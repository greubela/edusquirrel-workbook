package it.evadid.workbook.interactions.programming.state

import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.parsing.source.{SourceParsing, SyntaxFailure}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.vm.pipeline.snapcode.BeToSnap
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage, ProgrammingLanguage}
import it.evadid.vm.simulation.turtle.{TurtleProgramAnalysis, TurtleCommandExecutionInfo}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGradingLogic, TurtleGraphic}
import java.util.concurrent.atomic.AtomicReference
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
import it.evadid.vm.conversion.structured.StructuredProgramConversions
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
    case state: ProgrammingStateJavaStructured => state.withMetaInformation(state.metaInformation.copy(
      availableDependencies = state.availableDependencies ++ added))
    case state: ProgrammingStatePythonStructured => state.copy(metaInformation = PythonStateMetaInformation(state.availableDependencies ++ added))
  }

  /** Derivations where every library exists; see [[inEnvironment]]. */
  lazy val derivations: it.evadid.vm.conversion.ProgrammingStateDerivations =
    new it.evadid.vm.conversion.ProgrammingStateDerivations(this, ProgrammingEnvironment.all)
  private val environmentDerivations = AtomicReference(Map.empty[ProgrammingEnvironment, it.evadid.vm.conversion.ProgrammingStateDerivations])

  /** Parsing, conversions and analyses of this state in an exercise providing `environment`'s libraries; calls into
    * other libraries become its unknown dependency. Each environment's derivations are computed once per state.
    */
  def inEnvironment(environment: ProgrammingEnvironment): it.evadid.vm.conversion.ProgrammingStateDerivations =
    if environment == ProgrammingEnvironment.all then derivations
    else environmentDerivations.get().getOrElse(environment, environmentDerivations.synchronized {
      environmentDerivations.get().getOrElse(environment, {
        val created = new it.evadid.vm.conversion.ProgrammingStateDerivations(this, environment)
        environmentDerivations.set(environmentDerivations.get().updated(environment, created))
        created
      })
    })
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
  def toJavaStructured: ProgrammingStateJavaStructured = derivations.javaStructured
  def toPythonStructured: ProgrammingStatePythonStructured = derivations.pythonStructured

  def associatedLanguage: ProgrammingLanguage = this match {
    case _: ProgrammingStateSnapScalaModel => SnapLanguage
    case _: ProgrammingStateJavaStructured => Java
    case _: ProgrammingStatePythonStructured => Python
    case _: ProgrammingStateBeExpression => EvaLanguage
  }

  def fingerprint(): String = this match {
    case ProgrammingStateBeExpression(expression, _) => s"expression:${expression.toString}"
    case snap: ProgrammingStateSnapScalaModel => s"snap:${snap.projectXml}"
    case state: ProgrammingStateJavaStructured => s"java:${state.toString}"
    case state: ProgrammingStatePythonStructured => s"python:${state.toString}"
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
      case java: ProgrammingStateJavaStructured => java.copy(uncommitted = None)
      case python: ProgrammingStatePythonStructured => python.copy(uncommitted = None)
      case other => other
    }
    val (before, after) = (change.lastState.value, change.newState.value)
    if committed(before) == committed(after) && before != after then TEMPORARY
    else if hasUncommitted(after) then MINOR
    else MAJOR
  }

  /** Whether an editor shows changes not yet committed to `state`. */
  def hasUncommitted(state: ProgrammingState): Boolean = state match {
    case java: ProgrammingStateJavaStructured => java.uncommitted.nonEmpty
    case python: ProgrammingStatePythonStructured => python.uncommitted.nonEmpty
    case _ => false
  }

  /** `state` with its uncommitted changes up to unreadable statements committed and the importance of that change, for
    * exercises' [[it.evadid.workbook.abstractions.WorkbookInteractionElement.withShownEditsCommitted]]; `None` when
    * nothing is uncommitted.
    */
  def withShownEditsCommitted(state: ProgrammingState): Option[(ProgrammingState, it.evadid.workbook.sync.UpdateImportance)] =
    Option.when(hasUncommitted(state)) {
      val result = committed(state, it.evadid.vm.editing.CommitSize.Unreadable)
      result -> (if hasUncommitted(result) then it.evadid.workbook.sync.UpdateImportance.MINOR else it.evadid.workbook.sync.UpdateImportance.MAJOR)
    }

  /** `state` with its uncommitted changes up to `upTo` committed; other states have none. */
  def committed(state: ProgrammingState, upTo: it.evadid.vm.editing.CommitSize): ProgrammingState = state match {
    case java: ProgrammingStateJavaStructured => java.committed(upTo)
    case python: ProgrammingStatePythonStructured => python.committed(upTo)
    case other => other
  }

  /** The explicit state of `rawString` written in `language`: Java and Python become their structured states,
    * Snap XML its project model (blank XML the empty project). Its dependencies are those the text uses, detected
    * also when it does not compile, plus `allowedDependencies`. This dispatches to the one raw-to-state converter
    * of each language (`ProgrammingStateJavaStructured.fromRaw`, …).
    * @throws IllegalArgumentException for a language without a programming state
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for unreadable Snap XML
    */
  def fromRaw(rawString: String, language: ProgrammingLanguage, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingState =
    language match {
      case Java => ProgrammingStateJavaStructured.fromRaw(rawString, allowedDependencies)
      case Python => ProgrammingStatePythonStructured.fromRaw(rawString, allowedDependencies)
      case SnapLanguage => ProgrammingStateSnapScalaModel.fromRaw(rawString, allowedDependencies)
      case other => throw IllegalArgumentException(s"$other source has no programming state.")
    }

  // One current wire schema, derived from typed payloads. No historical tags or migration paths.
  private enum Payload derives ReadWriter {
    @upickle.implicits.key("SnapModel")
    case SnapModel(value: ProgrammingStateSnapScalaModel)
    @upickle.implicits.key("JavaStructured")
    case JavaStructured(value: ProgrammingStateJavaStructured)
    @upickle.implicits.key("PythonStructured")
    case PythonStructured(value: ProgrammingStatePythonStructured)
    @upickle.implicits.key("Expression")
    case Expression(value: ProgrammingStateBeExpression)
  }
  /** Writes the current schema; reads it, or else [[LegacyPayload]]. */
  given ReadWriter[ProgrammingState] =
    readwriter[ujson.Value].bimap(state => writeJs(state match {
      case value: ProgrammingStateSnapScalaModel => Payload.SnapModel(value)
      case value: ProgrammingStateJavaStructured => Payload.JavaStructured(value)
      case value: ProgrammingStatePythonStructured => Payload.PythonStructured(value)
      case value: ProgrammingStateBeExpression => Payload.Expression(value)
    }), json => scala.util.Try(read[Payload](json)).fold(failure =>
      scala.util.Try(read[LegacyPayload](json).state).getOrElse(throw failure), {
      case Payload.SnapModel(value) => value
      case Payload.JavaStructured(value) => value
      case Payload.PythonStructured(value) => value
      case Payload.Expression(value) => value
    }))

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
      case JavaStructured(value) => ProgrammingStateJavaStructured.fromRaw(value.definedClasses.values.mkString("\n\n"), value.usesDependencies)
      case PythonStructured(value) => ProgrammingStatePythonStructured.fromRaw(
        (value.definedClasses.values.toSeq :+ value.mainScript).filter(_.trim.nonEmpty).mkString("\n\n"), value.usesDependencies)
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
  private val turtleComparisons =
    AtomicReference(Map.empty[(TurtleGraphic, TurtleDrawingPolicy), TurtleGradingLogic.TurtleGraphicComparison])

  /** Graders and previews of the same target share one comparison of this immutable state.
    * Its line matching is lazy and runs once; the first comparison stored for a key is kept.
    */
  def turtleComparison(expected: TurtleGraphic, policy: TurtleDrawingPolicy): TurtleGradingLogic.TurtleGraphicComparison = {
    val key = (expected, policy)
    turtleComparisons.get().getOrElse(key, turtleComparisons.synchronized {
      val stored = turtleComparisons.get()
      stored.getOrElse(key, {
        val comparison = TurtleGradingLogic.compare(turtleGraphic, expected, policy)
        turtleComparisons.set(stored.updated(key, comparison))
        comparison
      })
    })
  }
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
    val used = it.evadid.vm.pipeline.ControllerPipelines.snapReading(it.evadid.vm.conversion.dependencies.ProgrammingEnvironment.all)(model -> meta)
      .toOption.map(read => KnownDependencies.requiredBy(read.expression))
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
    SourceParsing.parse(xml, SourceLanguage.Snap).syntax.fold(failure => throw failure.unparsable(), identity)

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
    * ([[it.evadid.vm.pipeline.ControllerPipelines.snapWriting]]).
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for programs without a Snap form
    */
  def of(program: ProgrammingStateBeExpression, humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
      it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateSnapScalaModel = {
    val (model, meta) = it.evadid.vm.pipeline.ControllerPipelines.outcome(it.evadid.vm.pipeline.ControllerPipelines.snapWriting(humanLanguage)(program))
      .fold(error => throw error, identity)
    ProgrammingStateSnapScalaModel(model, meta)
  }

  @upickle.implicits.key("Saved")
  private case class Saved(model: snap.SnapScalaModel.Document, metaInformation: SnapStateMetaInformation) derives ReadWriter
  given ReadWriter[ProgrammingStateSnapScalaModel] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.model.withoutGeneratedImages, state.metaInformation),
    saved => ProgrammingStateSnapScalaModel(saved.model.withoutGeneratedImages, saved.metaInformation))
}

/** Class values are full source declarations, including bodies that the VM cannot yet parse. `definedClasses` are the
  * committed classes, which conversions, grading and analyses read; `uncommitted` are the classes as an editor shows
  * them while they differ ([[edited]], [[committed]]).
  */
@upickle.implicits.key("ProgrammingStateJavaStructured")
final case class ProgrammingStateJavaStructured(definedClasses: Map[BeEntityName, String], metaInformation: JavaStateMetaInformation,
    uncommitted: Option[Map[BeEntityName, String]] = None) extends ProgrammingLanguageState derives ReadWriter {
  def withMetaInformation(meta: JavaStateMetaInformation): ProgrammingStateJavaStructured = copy(metaInformation = meta)

  /** The classes as edited, committed or not. */
  def edited: ProgrammingStateJavaStructured = uncommitted.fold(this)(classes => copy(definedClasses = classes, uncommitted = None))

  /** This answer with the edited classes of `view` (itself edited or not); the committed classes stay. */
  def withEdited(view: ProgrammingStateJavaStructured): ProgrammingStateJavaStructured = {
    val classes = view.edited.definedClasses
    view.copy(definedClasses = definedClasses, uncommitted = Option.when(classes.toSeq != definedClasses.toSeq)(classes))
  }

  /** This answer with its uncommitted changes up to `upTo` committed ([[it.evadid.vm.editing.ProgramCommits]]). */
  def committed(upTo: it.evadid.vm.editing.CommitSize): ProgrammingStateJavaStructured = uncommitted.fold(this) { classes =>
    val result = it.evadid.vm.editing.ProgramCommits.committed(Java, definedClasses.toSeq, classes.toSeq, upTo)
    copy(definedClasses = scala.collection.immutable.VectorMap.from(result), uncommitted = Option.when(result != classes.toSeq)(classes))
  }
  /** The whole program replaced by edited `source`, read as raw Java keeping this state's libraries. */
  def withSource(source: String): ProgrammingStateJavaStructured = ProgrammingStateJavaStructured.fromRaw(source, availableDependencies)
  /** This program with `fullFunctionDefinition`, a method's whole source, as the method `functionName` of the class that
    * holds the program's start ([[it.evadid.vm.editing.ProgramEntryPoint]], `Main` without one): it replaces the method
    * of that name and parameter list, or the only one of that name (other than `main`), else it is added at the class's
    * end.
    * @throws IllegalArgumentException when `fullFunctionDefinition` is no method named `functionName`
    */
  def mergeInto(functionName: String, fullFunctionDefinition: String): ProgrammingStateJavaStructured = {
    import it.evadid.vm.parsing.source.SourceText
    val incoming = SourceParsing.parse(s"class Merged {\n${fullFunctionDefinition.trim}\n}", SourceLanguage.Java).declarations.allFunctions
      .filter(_.name == functionName) match {
      case Vector(function) => function
      case _ => throw IllegalArgumentException(s"The definition is not one method $functionName.")
    }
    val main = BeEntityName.fromCodeString("Main")
    val ownerName = it.evadid.vm.editing.ProgramEntryPoint.java(this) match {
      case it.evadid.vm.editing.ProgramEntryPoint.Java.Method(name, _) => name
      case it.evadid.vm.editing.ProgramEntryPoint.Java.Class(name) => name
      case it.evadid.vm.editing.ProgramEntryPoint.Java.Whole => main
    }
    val source = definedClasses.getOrElse(ownerName, "class Main {\n}")
    val owner = it.evadid.vm.editing.JavaMethodEditing.discover(source).headOption
      .getOrElse(throw IllegalArgumentException(s"The class ${ownerName.spelling(it.evadid.core.datastructures.language.AppLanguage.English)} is unfinished."))
    val named = owner.functions.filter(_.name == functionName)
    val replaced = named.find(it.evadid.vm.editing.JavaMethodEditing.sameParameters(_, incoming))
      .orElse(named match {
        case Vector(only) if functionName != "main" => Some(only)
        case _ => None
      })
    val draft = SourceText.dedent(fullFunctionDefinition)
    val merged = replaced match {
      case Some(function) =>
        val start = SourceText.indentationStart(source, function.span.start)
        val indent = source.substring(start, function.span.start)
        source.substring(0, start) + draft.linesIterator.zipWithIndex.map((line, index) =>
          if line.isEmpty then "" else indent + line).mkString("\n") + source.substring(function.span.end)
      case None =>
        val brace = owner.body.end
        val before = source.substring(0, brace).reverse.dropWhile(_.isWhitespace).reverse
        val separator = if owner.members.isEmpty then "\n" else "\n\n"
        before + separator + SourceText.indent(draft) + "\n" + source.substring(brace)
    }
    withClasses(definedClasses.updated(ownerName, merged))
  }

  /** This meta information with edited classes: dependencies stay, and those the new classes call are added. */
  def withClasses(classes: Map[BeEntityName, String]): ProgrammingStateJavaStructured =
    ProgrammingStateJavaStructured(classes, metaInformation.copy(availableDependencies =
      availableDependencies ++ ProgrammingStateJavaStructured.detected(classes.values.mkString("\n\n"))))
  override def toString: String = definedClasses.values.mkString("\n\n")
}
object ProgrammingStateJavaStructured {
  /** No classes yet: the empty program. */
  lazy val empty: ProgrammingStateJavaStructured = ProgrammingStateJavaStructured(Map.empty, JavaStateMetaInformation(Set.empty))

  /** Converter 3 for Java: `program` written as Java classes ([[it.evadid.vm.pipeline.ControllerPipelines.javaWriting]]),
    * module code as `Main` holding it.
    */
  def of(program: ProgrammingStateBeExpression, humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
      it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateJavaStructured = {
    val written = it.evadid.vm.pipeline.ControllerPipelines.outcome(it.evadid.vm.pipeline.ControllerPipelines.javaWriting(humanLanguage)(program))
      .fold(error => throw error, identity)
    ProgrammingStateJavaStructured(written.classes, JavaStateMetaInformation(program.availableDependencies))
  }
  /** Raw Java to its structured state, the one converter for Java text. Loose code, including none at all, becomes
    * `Main.main`, so an empty program is a `Main` class with an empty entry point. Verbatim library classes (the
    * `Turtle` of a downloaded project or of answers saved before libraries became dependencies) are dependencies,
    * not program classes: they leave the text and the state lists their library; edited copies stay the program's.
    */
  def fromRaw(source: String, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateJavaStructured = {
    val libraries = SourceParsing.parse(source, SourceLanguage.Java).declarations.topLevelClasses.filter(_.library)
    val program = if libraries.isEmpty then source
      else it.evadid.vm.parsing.source.SourceText.remove(source, libraries.map(owner => owner.span.start -> owner.span.end)).trim
    val libraryDependencies = libraries.flatMap(owner => KnownDependencies.ofJavaDefinition(source.substring(owner.span.start, owner.span.end))).toSet
    val parts = StructuredProgramConversions.javaParts(program)
    val classes = if parts.remaining.isEmpty && parts.definedClasses.nonEmpty then parts.definedClasses
      else StructuredProgramConversions.javaWithLooseCode(parts.definedClasses, parts.remaining)
    ProgrammingStateJavaStructured(classes, JavaStateMetaInformation(allowedDependencies ++ libraryDependencies ++ detected(program)))
  }
  private def detected(source: String) = KnownDependencies.detectedIn(source, Java, ProgrammingEnvironment.all)
}

/** Classes precede module-level variables, functions and startup code when printed. `definedClasses` and `mainScript`
  * are committed, which conversions, grading and analyses read; `uncommitted` are the sources as an editor shows them
  * while they differ ([[edited]], [[committed]]).
  */
@upickle.implicits.key("ProgrammingStatePythonStructured")
final case class ProgrammingStatePythonStructured(definedClasses: Map[BeEntityName, String], mainScript: String,
    metaInformation: PythonStateMetaInformation, uncommitted: Option[ProgrammingStatePythonStructured.Sources] = None)
    extends ProgrammingLanguageState derives ReadWriter {
  import ProgrammingStatePythonStructured.Sources

  /** The sources as edited, committed or not. */
  def edited: ProgrammingStatePythonStructured =
    uncommitted.fold(this)(sources => copy(definedClasses = sources.definedClasses, mainScript = sources.mainScript, uncommitted = None))

  /** This answer with the edited sources of `view` (itself edited or not); the committed sources stay. */
  def withEdited(view: ProgrammingStatePythonStructured): ProgrammingStatePythonStructured = {
    val sources = Sources.of(view.edited)
    view.copy(definedClasses = definedClasses, mainScript = mainScript,
      uncommitted = Option.when(sources.owners != Sources.of(this).owners)(sources))
  }

  /** This answer with its uncommitted changes up to `upTo` committed ([[it.evadid.vm.editing.ProgramCommits]]). */
  def committed(upTo: it.evadid.vm.editing.CommitSize): ProgrammingStatePythonStructured = uncommitted.fold(this) { sources =>
    val result = Sources.from(it.evadid.vm.editing.ProgramCommits.committed(Python, Sources.of(this).owners, sources.owners, upTo))
    copy(definedClasses = result.definedClasses, mainScript = result.mainScript, uncommitted = Option.when(result != sources)(sources))
  }

  /** These dependencies with edited source: dependencies stay, and those the new source calls are added. */
  def withSource(classes: Map[BeEntityName, String], script: String): ProgrammingStatePythonStructured = {
    val edited = ProgrammingStatePythonStructured(classes, script, metaInformation)
    edited.copy(metaInformation = PythonStateMetaInformation(availableDependencies ++ ProgrammingStatePythonStructured.detected(edited.toString)))
  }
  /** This program with `fullFunctionDefinition`, a function's whole source, as its module function `functionName`: it
    * replaces the function of that name, else it is added before the module code's final call that starts the program
    * (`main()`, `Main.main()`), or at its end. Python's meta information holds only the libraries, which stay.
    * @throws IllegalArgumentException when `fullFunctionDefinition` is no function named `functionName`
    */
  def mergeInto(functionName: String, fullFunctionDefinition: String): ProgrammingStatePythonStructured = {
    import it.evadid.vm.parsing.source.SourceText
    val draft = SourceText.dedent(fullFunctionDefinition)
    require(it.evadid.vm.editing.PythonMethodEditing.functions(draft, moduleScope = true).map(_.name) == Vector(functionName),
      s"The definition is not one function $functionName.")
    val script = it.evadid.vm.editing.PythonMethodEditing.functions(mainScript, moduleScope = true).find(_.name == functionName) match {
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
    withSource(definedClasses, script)
  }

  /** Execute this source on the supplied worker client, preserving stdout/stderr on the console.
    * Turtle operations print their calls; they do not create a drawing window.
    */
  def startExecution()(using client: ExecutionClient, ec: ExecutionContext): Future[RunPythonResult] = {
    val request = WorkerCommands.RunPythonRequest(toString, turtleCalls = it.evadid.vm.simulation.python.PythonTurtleCalls.Logged)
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

  /** The module's leading imports, then its classes, then the rest of the module code: class bodies may use what is
    * imported (`ClassVar` annotations are evaluated when the class is created).
    */
  override def toString: String = {
    val lines = mainScript.linesIterator.toVector
    def isImport(line: String) = line.startsWith("import ") || line.startsWith("from ")
    val leading = lines.takeWhile(line => line.trim.isEmpty || line.trim.startsWith("#") || isImport(line)).lastIndexWhere(isImport) + 1
    if definedClasses.isEmpty || leading == 0 then (definedClasses.values.toList :+ mainScript).filter(_.nonEmpty).mkString("\n\n")
    else {
      val (imports, rest) = lines.splitAt(leading)
      (Seq(imports.mkString("\n").trim) ++ definedClasses.values.toList :+ rest.mkString("\n").trim).filter(_.nonEmpty).mkString("\n\n")
    }
  }
}
object ProgrammingStatePythonStructured {
  /** A program's Python sources: its classes and its module. */
  final case class Sources(definedClasses: Map[BeEntityName, String], mainScript: String) derives ReadWriter {
    /** The classes, then the module ([[it.evadid.vm.editing.PythonMethodEditing.module]]). */
    def owners: Seq[(BeEntityName, String)] = definedClasses.toSeq :+ (it.evadid.vm.editing.PythonMethodEditing.module -> mainScript)
  }
  object Sources {
    def of(state: ProgrammingStatePythonStructured): Sources = Sources(state.definedClasses, state.mainScript)
    def from(owners: Seq[(BeEntityName, String)]): Sources = Sources(scala.collection.immutable.VectorMap.from(owners.dropRight(1)),
      owners.lastOption.fold("")(_._2))
  }

  /** The main program of an empty source: an explicit entry point, called at the end. */
  lazy val emptyMainScript: String =
    ControllerPipelines.run(ControllerPipelines.pythonWriting(it.evadid.core.datastructures.language.AppLanguage.English))(
      ProgrammingStateBeExpression.of(it.evadid.vm.BeProgram.empty.fullProgram)).globalCode.mkString.trim
  /** Converter 3 for Python: `program` written as Python ([[it.evadid.vm.pipeline.ControllerPipelines.pythonWriting]]),
    * its classes apart from its module code, keeping the program's libraries. Python shows module variables, functions,
    * classes and the entry function itself, so its meta information is only the libraries.
    */
  def of(program: ProgrammingStateBeExpression, humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
      it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStatePythonStructured = {
    val written = it.evadid.vm.pipeline.ControllerPipelines.outcome(it.evadid.vm.pipeline.ControllerPipelines.pythonWriting(humanLanguage)(program))
      .fold(error => throw error, identity)
    val script = written.globalCode.mkString("\n\n").trim
    ProgrammingStatePythonStructured(written.classes, if script.isEmpty && written.classes.isEmpty then emptyMainScript else script,
      PythonStateMetaInformation(program.availableDependencies, unshownVisibilities(program.expression)))
  }

  /** What Python cannot show of the program's visibilities: package-private members, and classes other than
    * package-private.
    */
  private def unshownVisibilities(expression: it.evadid.vm.code.abstractions.BeExpression): Map[String, it.evadid.vm.code.defining.BeVisibility] = {
    import it.evadid.vm.code.defining.BeVisibility
    BeVisibility.ofMembers(expression).filter(_._2 == BeVisibility.Package) ++ BeVisibility.ofClasses(expression).filter(_._2 != BeVisibility.Package)
  }

  /** Raw Python to its structured state, the one converter for Python text: classes are hoisted before the module code. */
  def fromRaw(source: String, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStatePythonStructured = {
    val parts = StructuredProgramConversions.pythonParts(source)
    ProgrammingStatePythonStructured(parts.definedClasses,
      if parts.remaining.isEmpty && parts.definedClasses.isEmpty then emptyMainScript else parts.remaining,
      PythonStateMetaInformation(allowedDependencies ++ detected(source)))
  }
  private def detected(source: String) = KnownDependencies.detectedIn(source, Python, ProgrammingEnvironment.all)
}
