package it.evadid.vm.modules

import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperation, TurtleOperations, TurtleStitchMode}
import it.evadid.vm.naming.BeEntityName
import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.{BeDefineClass, BeDependency, BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import upickle.default.ReadWriter

/** One call of a predefined module's function, recorded while a program runs, in program order. */
enum ModuleCommand {
  case System(command: SystemCommand)
  case Turtle(command: TurtleCommand[Double])
  case Arduino(command: ArduinoCommand)
  case Robot(command: RobotCommand)
}

object ModuleCommand {

  import TurtleCommand.*

  /** Saved compactly, as a run records up to thousands of them
    * ([[it.evadid.vm.execution.ProgramRun.recorded]]): an array of the command's persisted name and its arguments, e.g.
    * `["Forward", 100]`, `["Circle", 50, null, null]`, `["Out", "hello\n"]`, `["Arduino", "analogRead", [14], 300]`, `["Robot", "move"]` or
    * `["Robot", "is_wall", true]`. A turtle operation's form is in its
    * record ([[TurtleOperation.Command.Drawing]]).
    */
  given ReadWriter[ModuleCommand] = upickle.default.readwriter[ujson.Value].bimap(written, read)

  private def numbers(values: Seq[Double]): Seq[ujson.Value] = values.map(ujson.Num(_))

  private def written(command: ModuleCommand): ujson.Value = {
    def array(name: String, values: ujson.Value*) = ujson.Arr.from(ujson.Str(name) +: values)

    command match {
      case System(SystemCommand.PrintToOut(text)) => array("Out", text)
      case System(SystemCommand.PrintToErr(text)) => array("Err", text)
      case Arduino(ArduinoCommand(operation, arguments, answered)) =>
        array("Arduino", operation, ujson.Arr.from(numbers(arguments)), answered.fold(ujson.Null)(ujson.Num(_)))
      case Robot(RobotCommand(operation, answered)) => array("Robot", (ujson.Str(operation) +: answered.map(ujson.Bool(_)).toSeq) *)
      case Turtle(Stitch(mode, numeric, text)) => array("Stitch", upickle.default.writeJs(mode), ujson.Arr.from(numbers(numeric)),
        ujson.Arr.from(text.map(ujson.Str(_))))
      case Turtle(Unsupported(name, numeric, text)) => array("Unsupported", upickle.default.writeJs(name), ujson.Arr.from(numbers(numeric)),
        ujson.Arr.from(text.map(ujson.Str(_))))
      case Turtle(turtle) => TurtleOperations.of(turtle).map(_.command) match {
        case Some(TurtleOperation.Command.Drawing(persisted, _, _, recorded)) => array(persisted, recorded.write(turtle) *)
        case _ => throw IllegalStateException(s"No recorded form for $turtle")
      }
    }
  }

  private def read(json: ujson.Value): ModuleCommand = {
    val values = json.arr.toVector

    def texts(index: Int) = values(index).arr.toSeq.map(_.str)

    def doubles(index: Int) = values(index).arr.toSeq.map(_.num)

    def turtle(command: TurtleCommand[Double]) = Turtle(command)

    values.head.str match {
      case "Out" => System(SystemCommand.PrintToOut(values(1).str))
      case "Err" => System(SystemCommand.PrintToErr(values(1).str))
      case "Arduino" => Arduino(ArduinoCommand(values(1).str, doubles(2), values(3).numOpt))
      case "Robot" => Robot(RobotCommand(values(1).str, values.lift(2).map(_.bool)))
      case "Stitch" => turtle(Stitch(JsonText.read[TurtleStitchMode](values(1)), doubles(2), texts(3)))
      case "Unsupported" => turtle(Unsupported(JsonText.read[BeEntityName](values(1)), doubles(2), texts(3)))
      case persisted => TurtleOperations.persisted(persisted).map(_.command).collect {
        case TurtleOperation.Command.Drawing(_, _, _, recorded) => recorded.read(values.tail)
      }.flatten.fold(throw IllegalArgumentException(s"Unknown module command '$persisted'"))(turtle)
    }
  }
}

/**
  * A predefined module: a library of static functions programs call as `<name>.<function>(…)` (the turtle
  * also unqualified in Python). Its functions carry `intrinsic`, so every frontend, printer and the
  * interpreter recognise them; `dependency` holds the definitions a printed program needs, where printing
  * adds them. Executing a program records each call as a typed command `C`.
  */
sealed abstract class BeModule[C](val name: String, val intrinsic: BeIntrinsic) {
  /** The module's functions as static methods of a class named `name`. */
  def library: BeDefineClass

  def dependency: Option[BeDependency]

  def owns(definition: BeFunctionSignature): Boolean = definition.intrinsic.contains(intrinsic)

  /** The typed command of a recorded call, when it belongs to this module. */
  def command(recorded: ModuleCommand): Option[C]

  override def toString: String = name
}

object BeModules {
  object Turtle extends BeModule[TurtleCommand[Double]]("Turtle", BeIntrinsic.Turtle) {
    override def library: BeDefineClass = TurtleOperations.turtleClass

    override def dependency: Option[BeDependency] = Some(KnownDependencies.turtle)

    override def command(recorded: ModuleCommand): Option[TurtleCommand[Double]] =
      recorded match {
        case ModuleCommand.Turtle(command) => Some(command);
        case _ => None
      }
  }

  object System extends BeModule[SystemCommand]("SystemFunctionality", BeIntrinsic.Print) {
    override def library = SystemFunctionality.library

    override def dependency = Some(KnownDependencies.system)

    override def owns(definition: BeFunctionSignature) = SystemFunctionality.isOutput(definition)

    override def command(recorded: ModuleCommand): Option[SystemCommand] = recorded match {
      case ModuleCommand.System(command) => Some(command)
      case _ => None
    }
  }

  object Arduino extends BeModule[ArduinoCommand](ArduinoFunctionality.moduleName, BeIntrinsic.Arduino) {
    override def library: BeDefineClass = ArduinoFunctionality.library

    override def dependency: Option[BeDependency] = Some(KnownDependencies.arduino)

    override def command(recorded: ModuleCommand): Option[ArduinoCommand] = recorded match {
      case ModuleCommand.Arduino(command) => Some(command)
      case _ => None
    }
  }

  object Robot extends BeModule[RobotCommand](RobotFunctionality.moduleName, BeIntrinsic.Robot) {
    override def library: BeDefineClass = RobotFunctionality.library

    override def dependency: Option[BeDependency] = Some(KnownDependencies.robot)

    override def command(recorded: ModuleCommand): Option[RobotCommand] = recorded match {
      case ModuleCommand.Robot(command) => Some(command)
      case _ => None
    }
  }

  val all: Seq[BeModule[?]] = Seq(Turtle, System, Arduino, Robot)

  /** The module a function belongs to, if any. */
  def of(definition: BeFunctionSignature): Option[BeModule[?]] = all.find(_.owns(definition))

  /** Modules whose calls are spelled with the module name in every language (all but the turtle). */
  def qualifiedName(definition: BeFunctionSignature): Option[String] = of(definition).filter(_ ne Turtle).map(_.name)
}
