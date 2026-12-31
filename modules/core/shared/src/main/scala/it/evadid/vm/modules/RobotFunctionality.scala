package it.evadid.vm.modules

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.execution.robot.Heading
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.types.BeDataType

/** The robot library ([[BeModules.Robot]]): every operation in one table ([[operations]]), from which the library class
  * programs call ([[library]]), the spellings ([[it.evadid.vm.conversion.intrinsics.RobotIntrinsics]]), the recorded
  * commands ([[RobotCommand]]), the stubs of execution Python and the Snap blocks follow. An operation is named like a
  * turtle command: an English canonical name and a German second spelling of its `BeEntityName` (`move`, `schritt`).
  * Python and Java call an operation as a static method of the class `Robot` (`Robot.turn_left()`, `Robot.turnLeft()`),
  * Snap as a block of its own ([[Operation.snapSelector]]). What an operation does to the world is [[it.evadid.vm.execution.robot.RobotWorld]]'s.
  */
object RobotFunctionality {
  /** The module's name: the class Java calls, and the key of its input, the start world, in a run's request
    * ([[it.evadid.vm.execution.ModuleInputs]]).
    */
  val moduleName = "Robot"

  /** What the robot does: each changes the world or fails ([[it.evadid.vm.execution.robot.RobotWorld.apply]]). */
  enum Action {
    case Move, TurnLeft, TurnRight, PutBrick, PickUpBrick, SetMark, RemoveMark
  }

  /** What the robot asks of the world, answered with a truth value
    * ([[it.evadid.vm.execution.robot.RobotWorld.answer]]): a wall or cube ahead, bricks ahead, a mark below it, its
    * heading.
    */
  enum Query {
    case Wall, Brick, Mark
    case Facing(heading: Heading)
  }

  enum Kind {
    case Does(action: Action)
    case Asks(query: Query)
  }

  /** One operation: its `name` in English and German, written in parts (`turn left`), and what it does. */
  final case class Operation(name: BeEntityName, kind: Kind) {
    /** The canonical name, as recorded commands and the interpreter know it: `turn_left`. */
    def canonical: String = name.universalInterpretation()

    def result: Option[BeDataType] = kind match {
      case Kind.Asks(_) => Some(BeDataType.Boolean)
      case Kind.Does(_) => None
    }

    /** The name a program of `language` writes in `style`. */
    def spelled(language: HumanLanguage, style: NamingStyle): String = name.getNameIn(language, style)

    /** The selector of the operation's Snap block, which Snap lacks and the editor injects: `robotTurnLeft`. */
    def snapSelector: String = "robot" + spelled(English, NamingStyle.CamelCase).capitalize

    /** The label of the operation's Snap block in `language`: `turn left`, a question for a query (`is wall?`). */
    def snapSpec(language: HumanLanguage): String = spelled(language, NamingStyle.SnakeCase).replace("_", " ") + result.fold("")(_ => "?")

    /** Every spelling a program may write, in any of the languages and styles. */
    def spellings: Seq[String] = Seq(English, German).flatMap(language =>
      Seq(NamingStyle.SnakeCase, NamingStyle.CamelCase).map(spelled(language, _))).distinct
  }

  private def operation(english: String, german: String, kind: Kind) =
    Operation(BeEntityName.fromMapInCodeNotation(Map[HumanLanguage, String](English -> english, German -> german)), kind)

  val operations: Seq[Operation] = Seq(
    operation("move", "schritt", Kind.Does(Action.Move)),
    operation("turn left", "links drehen", Kind.Does(Action.TurnLeft)),
    operation("turn right", "rechts drehen", Kind.Does(Action.TurnRight)),
    operation("put brick", "hinlegen", Kind.Does(Action.PutBrick)),
    operation("pick up brick", "aufheben", Kind.Does(Action.PickUpBrick)),
    operation("set mark", "marke setzen", Kind.Does(Action.SetMark)),
    operation("remove mark", "marke loeschen", Kind.Does(Action.RemoveMark)),
    operation("is wall", "ist wand", Kind.Asks(Query.Wall)),
    operation("is brick", "ist ziegel", Kind.Asks(Query.Brick)),
    operation("is mark", "ist marke", Kind.Asks(Query.Mark)),
    operation("is north", "ist norden", Kind.Asks(Query.Facing(Heading.North))),
    operation("is east", "ist osten", Kind.Asks(Query.Facing(Heading.East))),
    operation("is south", "ist sueden", Kind.Asks(Query.Facing(Heading.South))),
    operation("is west", "ist westen", Kind.Asks(Query.Facing(Heading.West))))

  private val bySpelling: Map[String, Operation] =
    operations.flatMap(operation => operation.spellings.map(_.toLowerCase -> operation)).toMap

  private val byCanonical: Map[String, Operation] = operations.map(operation => operation.canonical -> operation).toMap

  /** The operation written as `name`, in any of its spellings. */
  def named(name: String): Option[Operation] = bySpelling.get(name.toLowerCase)

  /** The operation of a recorded command's canonical name. */
  def canonical(name: String): Option[Operation] = byCanonical.get(name)

  /** The operation `definition` calls, if it is one of the library's. */
  def operation(definition: BeDefineFunction): Option[Operation] =
    Option.when(definition.intrinsic.contains(BeIntrinsic.Robot))(definition.universalName).flatMap(byCanonical.get)

  lazy val library: BeDefineClass = {
    val signatures = operations.map(operation => BeDefineClass.MethodSignature(operation.name, Nil,
      operation.result.map(BeDefineVariable(BeEntityName.fromLiteral("result"), _)))).toList
    val definition = BeDefineClass.withMethods(BeEntityName.fromLiteral(moduleName), Nil, signatures)
    definition.copy(methods = definition.methods.map(method => method.copy(
      functionTypeInfo = method.functionTypeInfo.copy(funcType = BeDefineFunction.StaticMethod), intrinsic = Some(BeIntrinsic.Robot))))
  }

  /** The library's method for `operation`; every operation has one, by construction of [[library]]. */
  def method(operation: Operation): BeDefineFunction = library.methods.find(_.universalName == operation.canonical).get
}

/** One recorded call of a robot operation: its canonical name and, for a query, what it answered. */
final case class RobotCommand(operation: String, answered: Option[Boolean] = None) {
  /** The call as logs and step captions show it, e.g. `move()` or `is_wall() = true`. */
  def call: String = s"$operation()" + answered.fold("")(answer => s" = $answer")
}
