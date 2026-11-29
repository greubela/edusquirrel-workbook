package it.evadid.workbook.interactions.programming.state

import it.evadid.vm.parsing.source.{SourceParsing, SyntaxFailure}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.vm.conversion.expressionsnap.SnapProjectXml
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
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment

/** The source representation currently edited by a programming exercise. */
sealed trait ProgrammingState {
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
  def convertToLanguage(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage): it.evadid.vm.conversion.ConversionResult = derivations.convertToLanguage(language)
  def toBeExpression: ProgrammingStateBeExpression = derivations.expression
  /** Java source text of this state. */
  def toJavaCode: String = derivations.javaCode
  /** Python source text of this state. */
  def toPythonCode: String = derivations.pythonCode
  /** Snap project XML of this state. */
  def toSnapXml: String = derivations.snapXml
  /** The Snap project of this state; unreadable or unconvertible programs fail like their conversion. */
  def toSnapScalaModel: ProgrammingStateSnapScalaModel = derivations.snapModel.fold(failure => throw failure.unparsable(), identity)
  def toJavaStructured: ProgrammingStateJavaStructured = derivations.javaStructured
  def toPythonStructured: ProgrammingStatePythonStructured = derivations.pythonStructured

  def associatedLanguage: ProgrammingLanguage = this match {
    case _: ProgrammingStateSnapScalaModel => SnapLanguage
    case _: ProgrammingStateJavaStructured => Java
    case _: ProgrammingStatePythonStructured => Python
    case _: ProgrammingStateBeExpression => EvaLanguage
  }

  def fingerprint(): String = this match {
    case ProgrammingStateBeExpression(expression) => s"expression:${expression.toString}"
    case snap: ProgrammingStateSnapScalaModel => s"snap:${snap.model.toXml}"
    case state: ProgrammingStateJavaStructured => s"java:${state.toString}"
    case state: ProgrammingStatePythonStructured => s"python:${state.toString}"
  }
}

object ProgrammingState {
  /** The explicit state of `rawString` written in `language`: Java and Python become their structured states,
    * Snap XML its project model (blank XML the empty project).
    * @throws IllegalArgumentException for a language without a programming state
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for unreadable Snap XML
    */
  def fromRaw(rawString: String, language: ProgrammingLanguage): ProgrammingState = language match {
    case Java => ProgrammingStateJavaStructured(rawString)
    case Python => ProgrammingStatePythonStructured(rawString)
    case SnapLanguage => ProgrammingStateSnapScalaModel.fromXml(rawString)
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
  given ReadWriter[ProgrammingState] =
    readwriter[Payload].bimap({
      case value: ProgrammingStateSnapScalaModel => Payload.SnapModel(value)
      case value: ProgrammingStateJavaStructured => Payload.JavaStructured(value)
      case value: ProgrammingStatePythonStructured => Payload.PythonStructured(value)
      case value: ProgrammingStateBeExpression => Payload.Expression(value)
    }, {
      case Payload.SnapModel(value) => value
      case Payload.JavaStructured(value) => value
      case Payload.PythonStructured(value) => value
      case Payload.Expression(value) => value
    })

  lazy val serializer: it.evadid.core.util.io.Serializer[ProgrammingState] =
    it.evadid.core.util.io.Serializer.fromUpickleJson

}

@upickle.implicits.key("ProgrammingStateBeExpression")
final case class ProgrammingStateBeExpression(expression: BeExpression) extends ProgrammingState derives ReadWriter {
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
  /** Startup run on the default list and sudoku. */
  lazy val programExecution: it.evadid.vm.simulation.ProgramExecution = execute()

  /** The commands `module`'s functions executed in the startup run, e.g. `moduleCommands(BeModules.Turtle)`. */
  def moduleCommands[C](module: it.evadid.vm.modules.BeModule[C]): List[C] = programExecution.moduleCommands(module)

  def execute(world: it.evadid.vm.simulation.data.DataWorld = it.evadid.vm.simulation.data.DataWorld(),
      entry: it.evadid.vm.simulation.ProgramEntry = it.evadid.vm.simulation.ProgramEntry.Startup,
      limits: it.evadid.vm.simulation.turtle.TurtleExecutionLimits = it.evadid.vm.simulation.turtle.TurtleExecutionLimits()
  ): it.evadid.vm.simulation.ProgramExecution =
    it.evadid.vm.simulation.BeProgramInterpreter.run(expression, world, entry, limits)

  override val toString: String = s"ProgrammingStateBeExpression(${expression.toString.take(300)})"

}


/** Full Snap project state. Converting representations preserves native project XML.
  * Executing or translating this state still uses the existing checked subset converters.
  */
@upickle.implicits.key("ProgrammingStateSnapScalaModel")
final case class ProgrammingStateSnapScalaModel(
    model: snap.SnapScalaModel.Document
) extends ProgrammingState {
  def persistent: ProgrammingStateSnapScalaModel = copy(model = model.withoutGeneratedImages)
  def meaningfullyEquals(other: ProgrammingStateSnapScalaModel): Boolean =
    model.meaningfullyEquals(other.model)

}

object ProgrammingStateSnapScalaModel {
  lazy val empty: ProgrammingStateSnapScalaModel = fromXml(SnapProjectXml.empty)
  lazy val mini: ProgrammingStateSnapScalaModel = fromXml(SnapProjectXml.mini)
  /** The project of `xml`; blank XML is the [[empty]] project, unreadable XML fails. */
  def fromXml(xml: String): ProgrammingStateSnapScalaModel =
    if xml.trim.isEmpty then empty
    else SourceParsing.parse(xml, SourceLanguage.Snap).syntax
      .fold(failure => throw failure.unparsable(), ProgrammingStateSnapScalaModel(_))

  @upickle.implicits.key("Saved")
  private case class Saved(model: snap.SnapScalaModel.Document) derives ReadWriter
  given ReadWriter[ProgrammingStateSnapScalaModel] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.model.withoutGeneratedImages),
    saved => ProgrammingStateSnapScalaModel(saved.model.withoutGeneratedImages))
}

/** Class values are full source declarations, including bodies that the VM cannot yet parse. */
@upickle.implicits.key("ProgrammingStateJavaStructured")
final case class ProgrammingStateJavaStructured(definedClasses: Map[BeEntityName, String]) extends ProgrammingState derives ReadWriter {
  /** The checked Java runner's program of these classes. */
  def compileForExecution = derivations.javaExecutionProgram
  override def toString: String = definedClasses.values.mkString("\n\n")
}
object ProgrammingStateJavaStructured {
  /** Loose code, including none at all, becomes `Main.main`: an empty program is a `Main` class with an empty entry point. */
  def apply(source: String): ProgrammingStateJavaStructured = {
    val parts = StructuredProgramConversions.javaParts(source)
    if parts.remaining.isEmpty && parts.definedClasses.nonEmpty then new ProgrammingStateJavaStructured(parts.definedClasses)
    else StructuredProgramConversions.javaWithLooseCode(parts.definedClasses, parts.remaining)
  }
}

/** Classes precede module-level variables, functions and startup code when printed. */
@upickle.implicits.key("ProgrammingStatePythonStructured")
final case class ProgrammingStatePythonStructured(definedClasses: Map[BeEntityName, String], mainScript: String) extends ProgrammingState derives ReadWriter {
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

  override def toString: String = (definedClasses.values.toList :+ mainScript).filter(_.nonEmpty).mkString("\n\n")
}
object ProgrammingStatePythonStructured {
  /** The main program of an empty source: an explicit entry point, called at the end. */
  lazy val emptyMainScript: String =
    it.evadid.vm.conversion.expressionpython.ExpressionToPython.convert(it.evadid.vm.BeProgram.empty.fullProgram).trim
  def apply(source: String): ProgrammingStatePythonStructured = {
    val parts = StructuredProgramConversions.pythonParts(source)
    new ProgrammingStatePythonStructured(parts.definedClasses,
      if parts.remaining.isEmpty && parts.definedClasses.isEmpty then emptyMainScript else parts.remaining)
  }
}
