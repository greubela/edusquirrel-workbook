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
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.code.defining.BeDependency

/** The source representation currently edited by a programming exercise.
  *
  * Its [[usesDependencies]] are part of the state: they are detected when text becomes a state and are kept by
  * edits and conversions, so they remain known while the program does not compile.
  */
sealed trait ProgrammingState {
  /** The libraries this program uses or may use. */
  def usesDependencies: Set[BeDependency]
  def getDependencies: Set[BeDependency] = usesDependencies

  /** This program, also using `added`. */
  def withDependencies(added: Set[BeDependency]): ProgrammingState = this match {
    case state: ProgrammingStateBeExpression => state.copy(usesDependencies = state.usesDependencies ++ added)
    case state: ProgrammingStateSnapScalaModel => state.copy(usesDependencies = state.usesDependencies ++ added)
    case state: ProgrammingStateJavaStructured => state.copy(usesDependencies = state.usesDependencies ++ added)
    case state: ProgrammingStatePythonStructured => state.copy(usesDependencies = state.usesDependencies ++ added)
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
  def convertToLanguage(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage): it.evadid.vm.conversion.ConversionResult = derivations.convertToLanguage(language)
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
    case snap: ProgrammingStateSnapScalaModel => s"snap:${snap.model.toXml}"
    case state: ProgrammingStateJavaStructured => s"java:${state.toString}"
    case state: ProgrammingStatePythonStructured => s"python:${state.toString}"
  }
}

object ProgrammingState {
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
final case class ProgrammingStateBeExpression(expression: BeExpression, usesDependencies: Set[BeDependency])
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


object ProgrammingStateBeExpression {
  /** `expression` with the dependencies it calls into ([[KnownDependencies.requiredBy]]) and `allowedDependencies`. */
  def of(expression: BeExpression, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateBeExpression =
    ProgrammingStateBeExpression(expression, allowedDependencies ++ KnownDependencies.requiredBy(expression))
}

/** Full Snap project state. Converting representations preserves native project XML.
  * Executing or translating this state still uses the existing checked subset converters.
  */
@upickle.implicits.key("ProgrammingStateSnapScalaModel")
final case class ProgrammingStateSnapScalaModel(
    model: snap.SnapScalaModel.Document,
    usesDependencies: Set[BeDependency]
) extends ProgrammingState {
  def persistent: ProgrammingStateSnapScalaModel = copy(model = model.withoutGeneratedImages)
  def meaningfullyEquals(other: ProgrammingStateSnapScalaModel): Boolean =
    model.meaningfullyEquals(other.model)

}

object ProgrammingStateSnapScalaModel {
  lazy val empty: ProgrammingStateSnapScalaModel = fromRaw(SnapProjectXml.empty)
  lazy val mini: ProgrammingStateSnapScalaModel = fromRaw(SnapProjectXml.mini)

  /** Raw Snap XML to its project state, the one converter for Snap text; blank XML is the [[empty]] project, unreadable
    * XML fails. The dependencies are those its blocks call into, plus `allowedDependencies`.
    */
  def fromRaw(xml: String, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapScalaModel =
    if xml.trim.isEmpty then empty.copy(usesDependencies = empty.usesDependencies ++ allowedDependencies)
    else {
      val model = SourceParsing.parse(xml, SourceLanguage.Snap).syntax.fold(failure => throw failure.unparsable(), identity)
      val used = scala.util.Try(KnownDependencies.requiredBy(it.evadid.vm.conversion.snapexpression.SnapToExpression.convert(model).expression))
        .getOrElse(Nil)
      ProgrammingStateSnapScalaModel(model, allowedDependencies ++ used)
    }

  @upickle.implicits.key("Saved")
  private case class Saved(model: snap.SnapScalaModel.Document, usesDependencies: Set[BeDependency]) derives ReadWriter
  given ReadWriter[ProgrammingStateSnapScalaModel] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.model.withoutGeneratedImages, state.usesDependencies),
    saved => ProgrammingStateSnapScalaModel(saved.model.withoutGeneratedImages, saved.usesDependencies))
}

/** Class values are full source declarations, including bodies that the VM cannot yet parse. */
@upickle.implicits.key("ProgrammingStateJavaStructured")
final case class ProgrammingStateJavaStructured(definedClasses: Map[BeEntityName, String], usesDependencies: Set[BeDependency])
    extends ProgrammingState derives ReadWriter {
  /** These dependencies with edited classes: dependencies stay, and those the new classes call are added. */
  def withClasses(classes: Map[BeEntityName, String]): ProgrammingStateJavaStructured =
    ProgrammingStateJavaStructured(classes, usesDependencies ++ ProgrammingStateJavaStructured.detected(classes.values.mkString("\n\n")))
  override def toString: String = definedClasses.values.mkString("\n\n")
}
object ProgrammingStateJavaStructured {
  /** Raw Java to its structured state, the one converter for Java text. Loose code, including none at all, becomes
    * `Main.main`: an empty program is a `Main` class with an empty entry point. Verbatim library classes (the
    * `Turtle` of a downloaded project or of answers saved before libraries became dependencies) are dependencies,
    * not program classes: they leave the text and the state lists their library; edited copies stay the program's.
    */
  def fromRaw(source: String, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStateJavaStructured = {
    val libraries = SourceParsing.parse(source, SourceLanguage.Java).structured.topLevelClasses.filter(_.library)
    val program = if libraries.isEmpty then source
      else it.evadid.vm.parsing.source.SourceText.remove(source, libraries.map(owner => owner.span.start -> owner.span.end)).trim
    val libraryDependencies = libraries.flatMap(owner => KnownDependencies.all.find(_.structureName.universalInterpretation() ==
      BeEntityName.fromCodeString(owner.name).universalInterpretation())).toSet
    val parts = StructuredProgramConversions.javaParts(program)
    val classes = if parts.remaining.isEmpty && parts.definedClasses.nonEmpty then parts.definedClasses
      else StructuredProgramConversions.javaWithLooseCode(parts.definedClasses, parts.remaining)
    ProgrammingStateJavaStructured(classes, allowedDependencies ++ libraryDependencies ++ detected(program))
  }
  private def detected(source: String) = KnownDependencies.detectedIn(source, Java, ProgrammingEnvironment.all)
}

/** Classes precede module-level variables, functions and startup code when printed. */
@upickle.implicits.key("ProgrammingStatePythonStructured")
final case class ProgrammingStatePythonStructured(definedClasses: Map[BeEntityName, String], mainScript: String,
    usesDependencies: Set[BeDependency]) extends ProgrammingState derives ReadWriter {
  /** These dependencies with edited source: dependencies stay, and those the new source calls are added. */
  def withSource(classes: Map[BeEntityName, String], script: String): ProgrammingStatePythonStructured = {
    val edited = ProgrammingStatePythonStructured(classes, script, usesDependencies)
    edited.copy(usesDependencies = usesDependencies ++ ProgrammingStatePythonStructured.detected(edited.toString))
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

  override def toString: String = (definedClasses.values.toList :+ mainScript).filter(_.nonEmpty).mkString("\n\n")
}
object ProgrammingStatePythonStructured {
  /** The main program of an empty source: an explicit entry point, called at the end. */
  lazy val emptyMainScript: String =
    it.evadid.vm.conversion.expressionpython.ExpressionToPython.convert(it.evadid.vm.BeProgram.empty.fullProgram).trim
  /** Raw Python to its structured state, the one converter for Python text: classes are hoisted before the module code. */
  def fromRaw(source: String, allowedDependencies: Set[BeDependency] = Set.empty): ProgrammingStatePythonStructured = {
    val parts = StructuredProgramConversions.pythonParts(source)
    ProgrammingStatePythonStructured(parts.definedClasses,
      if parts.remaining.isEmpty && parts.definedClasses.isEmpty then emptyMainScript else parts.remaining,
      allowedDependencies ++ detected(source))
  }
  private def detected(source: String) = KnownDependencies.detectedIn(source, Python, ProgrammingEnvironment.all)
}
