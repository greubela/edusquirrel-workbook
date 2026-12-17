package it.evadid.vm.modules

import it.evadid.core.datastructures.vectorShapes.svg.{TurtleCommand, TurtleStitchMode}
import it.evadid.vm.naming.BeEntityName
import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDependency, BeIntrinsic}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import upickle.default.ReadWriter

/** One call of a predefined module's function, recorded while a program runs, in program order. */
enum ModuleCommand {
  case System(command: SystemCommand)
  case Turtle(command: TurtleCommand[Double])
}

object ModuleCommand {

  import TurtleCommand.*

  /** Saved compactly, as a run records up to thousands of them
    * ([[it.evadid.vm.simulation.ProgramRun.recorded]]): an array of the command's persisted name and its arguments, e.g.
    * `["Forward", 100]`, `["Circle", 50, null, null]` or `["Out", "hello\n"]`. The turtle commands' names are those of
    * their own codec ([[TurtleCommand]]).
    */
  given ReadWriter[ModuleCommand] = upickle.default.readwriter[ujson.Value].bimap(written, read)

  private def numbers(values: Seq[Double]): Seq[ujson.Value] = values.map(ujson.Num(_))

  private def written(command: ModuleCommand): ujson.Value = {
    def array(name: String, values: ujson.Value*) = ujson.Arr.from(ujson.Str(name) +: values)

    def optional(value: Option[Double]): ujson.Value = value.fold(ujson.Null)(ujson.Num(_))

    command match {
      case System(SystemCommand.PrintToOut(text)) => array("Out", text)
      case System(SystemCommand.PrintToErr(text)) => array("Err", text)
      case Turtle(turtle) => turtle match {
        case Forward(value) => array("Forward", value)
        case Backward(value) => array("Backward", value)
        case Left(value) => array("Left", value)
        case Right(value) => array("Right", value)
        case SetHeading(value) => array("SetHeading", value)
        case SetX(value) => array("SetX", value)
        case SetY(value) => array("SetY", value)
        case ChangeX(value) => array("ChangeX", value)
        case ChangeY(value) => array("ChangeY", value)
        case Dot(value) => array("Dot", value)
        case PenSize(value) => array("PenSize", value)
        case Speed(value) => array("Speed", value)
        case Goto(x, y) => array("Goto", x, y)
        case Towards(x, y) => array("Towards", x, y)
        case ArcLeft(radius, extent) => array("ArcLeft", radius, extent)
        case ArcRight(radius, extent) => array("ArcRight", radius, extent)
        case PenUp => array("PenUp")
        case PenDown => array("PenDown")
        case ShowTurtle => array("ShowTurtle")
        case HideTurtle => array("HideTurtle")
        case Home => array("Home")
        case Reset => array("Reset")
        case Clear => array("Clear")
        case Circle(radius, extent, steps) => array("Circle", radius, optional(extent), optional(steps))
        case Color(color) => array("Color", color)
        case Write(text) => array("Write", text)
        case Stitch(mode, numeric, text) => array("Stitch", upickle.default.writeJs(mode), ujson.Arr.from(numbers(numeric)),
          ujson.Arr.from(text.map(ujson.Str(_))))
        case Unsupported(name, numeric, text) => array("Unsupported", upickle.default.writeJs(name), ujson.Arr.from(numbers(numeric)),
          ujson.Arr.from(text.map(ujson.Str(_))))
      }
    }
  }

  private def read(json: ujson.Value): ModuleCommand = {
    val values = json.arr.toVector

    def number(index: Int) = values(index).num

    def optional(index: Int) = values(index) match {
      case ujson.Null => None
      case value => Some(value.num)
    }

    def texts(index: Int) = values(index).arr.toSeq.map(_.str)

    def doubles(index: Int) = values(index).arr.toSeq.map(_.num)

    def turtle(command: TurtleCommand[Double]) = Turtle(command)

    values.head.str match {
      case "Out" => System(SystemCommand.PrintToOut(values(1).str))
      case "Err" => System(SystemCommand.PrintToErr(values(1).str))
      case "Forward" => turtle(Forward(number(1)))
      case "Backward" => turtle(Backward(number(1)))
      case "Left" => turtle(Left(number(1)))
      case "Right" => turtle(Right(number(1)))
      case "SetHeading" => turtle(SetHeading(number(1)))
      case "SetX" => turtle(SetX(number(1)))
      case "SetY" => turtle(SetY(number(1)))
      case "ChangeX" => turtle(ChangeX(number(1)))
      case "ChangeY" => turtle(ChangeY(number(1)))
      case "Dot" => turtle(Dot(number(1)))
      case "PenSize" => turtle(PenSize(number(1)))
      case "Speed" => turtle(Speed(number(1)))
      case "Goto" => turtle(Goto(number(1), number(2)))
      case "Towards" => turtle(Towards(number(1), number(2)))
      case "ArcLeft" => turtle(ArcLeft(number(1), number(2)))
      case "ArcRight" => turtle(ArcRight(number(1), number(2)))
      case "PenUp" => turtle(PenUp)
      case "PenDown" => turtle(PenDown)
      case "ShowTurtle" => turtle(ShowTurtle)
      case "HideTurtle" => turtle(HideTurtle)
      case "Home" => turtle(Home)
      case "Reset" => turtle(Reset)
      case "Clear" => turtle(Clear)
      case "Circle" => turtle(Circle(number(1), optional(2), optional(3)))
      case "Color" => turtle(Color(values(1).str))
      case "Write" => turtle(Write(values(1).str))
      case "Stitch" => turtle(Stitch(JsonText.read[TurtleStitchMode](values(1)), doubles(2), texts(3)))
      case "Unsupported" => turtle(Unsupported(JsonText.read[BeEntityName](values(1)), doubles(2), texts(3)))
      case other => throw IllegalArgumentException(s"Unknown module command '$other'")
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

  def owns(definition: BeDefineFunction): Boolean = definition.intrinsic.contains(intrinsic)

  /** The typed command of a recorded call, when it belongs to this module. */
  def command(recorded: ModuleCommand): Option[C]

  override def toString: String = name
}

object BeModules {
  object Turtle extends BeModule[TurtleCommand[Double]]("Turtle", BeIntrinsic.Turtle) {
    override def library: BeDefineClass = TurtleFunctionality.turtleClass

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

    override def owns(definition: BeDefineFunction) = SystemFunctionality.isOutput(definition)

    override def command(recorded: ModuleCommand): Option[SystemCommand] = recorded match {
      case ModuleCommand.System(command) => Some(command)
      case _ => None
    }
  }

  val all: Seq[BeModule[?]] = Seq(Turtle, System)

  /** The module a function belongs to, if any. */
  def of(definition: BeDefineFunction): Option[BeModule[?]] = all.find(_.owns(definition))

  /** Modules whose calls are spelled with the module name in every language (all but the turtle). */
  def qualifiedName(definition: BeDefineFunction): Option[String] = of(definition).filter(_ ne Turtle).map(_.name)
}
