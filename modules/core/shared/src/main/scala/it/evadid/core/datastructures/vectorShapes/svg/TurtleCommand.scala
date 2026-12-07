package it.evadid.core.datastructures.vectorShapes.svg

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.naming.BeEntityName
import upickle.default.*

/** Typed drawing operations. Text aliases and argument lists are decoded at language boundaries, by the operations of
  * [[TurtleFunctionality]].
  */
sealed trait TurtleCommand[+T] derives ReadWriter {
  import TurtleCommand.*

  def name: BeEntityName = this match {
    case Unsupported(entityName, _, _) => entityName
    case Stitch(mode, _, _) => mode.name
    case Forward(_) => TurtleFunctionality.name("forward")
    case Backward(_) => TurtleFunctionality.name("backward")
    case Left(_) => TurtleFunctionality.name("left")
    case Right(_) => TurtleFunctionality.name("right")
    case SetHeading(_) => TurtleFunctionality.name("setheading")
    case SetX(_) => TurtleFunctionality.name("setx")
    case SetY(_) => TurtleFunctionality.name("sety")
    case Dot(_) => TurtleFunctionality.name("dot")
    case PenSize(_) => TurtleFunctionality.name("pensize")
    case Speed(_) => TurtleFunctionality.name("speed")
    case Goto(_, _) => TurtleFunctionality.name("goto")
    case Towards(_, _) => TurtleFunctionality.name("towards")
    case ArcLeft(_, _) => TurtleFunctionality.name("arc_left")
    case ArcRight(_, _) => TurtleFunctionality.name("arc_right")
    case PenUp => TurtleFunctionality.name("pen_up")
    case PenDown => TurtleFunctionality.name("pen_down")
    case ShowTurtle => TurtleFunctionality.name("showturtle")
    case HideTurtle => TurtleFunctionality.name("hideturtle")
    case Home => TurtleFunctionality.name("home")
    case Reset => TurtleFunctionality.name("reset")
    case Clear => TurtleFunctionality.name("clear")
    case Circle(_, _, _) => TurtleFunctionality.name("circle")
    case Color(_) => TurtleFunctionality.name("color")
    case Write(_) => TurtleFunctionality.name("write")
  }

  /** Derived argument views for VM observation/formatting, never separately stored state. */
  def args: Seq[T] = this match {
    case Forward(distance) => Seq(distance)
    case Backward(distance) => Seq(distance)
    case Left(degrees) => Seq(degrees)
    case Right(degrees) => Seq(degrees)
    case SetHeading(degrees) => Seq(degrees)
    case SetX(x) => Seq(x)
    case SetY(y) => Seq(y)
    case Dot(size) => Seq(size)
    case PenSize(size) => Seq(size)
    case Speed(speed) => Seq(speed)
    case Goto(x, y) => Seq(x, y)
    case Towards(x, y) => Seq(x, y)
    case ArcLeft(radius, extent) => Seq(radius, extent)
    case ArcRight(radius, extent) => Seq(radius, extent)
    case Circle(radius, extent, steps) => Seq(radius) ++ extent ++ steps
    case Stitch(_, numeric, _) => numeric
    case Unsupported(_, numeric, _) => numeric
    case _ => Nil
  }

  def stringArgs: Seq[String] = this match {
    case Color(color) => Seq(color)
    case Write(text) => Seq(text)
    case Stitch(_, _, text) => text
    case Unsupported(_, _, text) => text
    case _ => Nil
  }

  def asDouble[N >: T](using numeric: Fractional[N]): TurtleCommand[Double] = mapNumbers(numeric.toDouble)

  def mapNumbers[S](convert: T => S): TurtleCommand[S] = this match {
    case Forward(distance) => Forward(convert(distance))
    case Backward(distance) => Backward(convert(distance))
    case Left(degrees) => Left(convert(degrees))
    case Right(degrees) => Right(convert(degrees))
    case SetHeading(degrees) => SetHeading(convert(degrees))
    case SetX(x) => SetX(convert(x))
    case SetY(y) => SetY(convert(y))
    case Dot(size) => Dot(convert(size))
    case PenSize(size) => PenSize(convert(size))
    case Speed(speed) => Speed(convert(speed))
    case Goto(x, y) => Goto(convert(x), convert(y))
    case Towards(x, y) => Towards(convert(x), convert(y))
    case ArcLeft(radius, extent) => ArcLeft(convert(radius), convert(extent))
    case ArcRight(radius, extent) => ArcRight(convert(radius), convert(extent))
    case PenUp => PenUp
    case PenDown => PenDown
    case ShowTurtle => ShowTurtle
    case HideTurtle => HideTurtle
    case Home => Home
    case Reset => Reset
    case Clear => Clear
    case Circle(radius, extent, steps) => Circle(convert(radius), extent.map(convert), steps.map(convert))
    case Color(color) => Color(color)
    case Write(text) => Write(text)
    case Stitch(mode, numeric, text) => Stitch(mode, numeric.map(convert), text)
    case Unsupported(entityName, numeric, text) => Unsupported(entityName, numeric.map(convert), text)
  }
}

enum TurtleStitchMode derives ReadWriter {
  @upickle.implicits.key("Running") case Running
  @upickle.implicits.key("Cross") case Cross
  @upickle.implicits.key("Bean") case Bean
  @upickle.implicits.key("Zigzag") case Zigzag
  @upickle.implicits.key("Z") case Z
  @upickle.implicits.key("Satin") case Satin
  @upickle.implicits.key("Tatami") case Tatami
  @upickle.implicits.key("Jump") case Jump
  @upickle.implicits.key("Tie") case Tie
  @upickle.implicits.key("Trim") case Trim
  @upickle.implicits.key("StopRunning") case StopRunning

  def name: BeEntityName = TurtleFunctionality.name(this match {
    case Running => "running_stitch"
    case Cross => "cross_stitch"
    case Bean => "bean_stitch"
    case Zigzag => "zigzag_stitch"
    case Z => "z_stitch"
    case Satin => "satin_stitch"
    case Tatami => "tatami_stitch"
    case Jump => "jump_stitch"
    case Tie => "tie_stitch"
    case Trim => "trim_stitch"
    case StopRunning => "stop_running"
  })
}

object TurtleCommand {
  @upickle.implicits.key("Forward")
  case class Forward[+T](distance: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Backward")
  case class Backward[+T](distance: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Left")
  case class Left[+T](degrees: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Right")
  case class Right[+T](degrees: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("SetHeading")
  case class SetHeading[+T](degrees: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("SetX")
  case class SetX[+T](x: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("SetY")
  case class SetY[+T](y: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Dot")
  case class Dot[+T](size: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("PenSize")
  case class PenSize[+T](size: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Speed")
  case class Speed[+T](speed: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Goto")
  case class Goto[+T](x: T, y: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Towards")
  case class Towards[+T](x: T, y: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("ArcLeft")
  case class ArcLeft[+T](radius: T, extent: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("ArcRight")
  case class ArcRight[+T](radius: T, extent: T) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("PenUp")
  case object PenUp extends TurtleCommand[Nothing]
  @upickle.implicits.key("PenDown")
  case object PenDown extends TurtleCommand[Nothing]
  @upickle.implicits.key("ShowTurtle")
  case object ShowTurtle extends TurtleCommand[Nothing]
  @upickle.implicits.key("HideTurtle")
  case object HideTurtle extends TurtleCommand[Nothing]
  @upickle.implicits.key("Home")
  case object Home extends TurtleCommand[Nothing]
  @upickle.implicits.key("Reset")
  case object Reset extends TurtleCommand[Nothing]
  @upickle.implicits.key("Clear")
  case object Clear extends TurtleCommand[Nothing]
  @upickle.implicits.key("Circle")
  case class Circle[+T](radius: T, extent: Option[T] = None, steps: Option[T] = None) extends TurtleCommand[T] derives ReadWriter
  @upickle.implicits.key("Color")
  case class Color[+T](color: String) extends TurtleCommand[T] derives ReadWriter
  /** Writes `text` at the turtle's position, which stays unchanged. */
  @upickle.implicits.key("Write")
  case class Write[+T](text: String) extends TurtleCommand[T] derives ReadWriter
  /** Parameters are retained verbatim; the preview currently applies only the stitch mode. */
  @upickle.implicits.key("Stitch")
  case class Stitch[+T](mode: TurtleStitchMode, numeric: Seq[T] = Nil, text: Seq[String] = Nil) extends TurtleCommand[T] derives ReadWriter
  /** Unsupported or malformed VM calls remain observable without drawing geometry. */
  @upickle.implicits.key("Unsupported")
  case class Unsupported[+T](entityName: BeEntityName, numeric: Seq[T], text: Seq[String]) extends TurtleCommand[T] derives ReadWriter


  def fromText[T: Fractional](name: String, args: Seq[T] = Nil, stringArgs: Seq[String] = Nil): TurtleCommand[T] =
    fromCall(BeEntityName.fromCodeString(name.trim.toLowerCase.replace('-', '_')), args, stringArgs)

  /** The drawing command of a call of `name` (any alias), or an unsupported command when no operation takes its
    * arguments.
    */
  def fromCall[T: Fractional](name: BeEntityName, args: Seq[T] = Nil, stringArgs: Seq[String] = Nil): TurtleCommand[T] =
    TurtleIntrinsics.operation(name.universalInterpretation()).flatMap(_.decode[T](args, stringArgs, summon[Fractional[T]]))
      .getOrElse(Unsupported(name, args, stringArgs))
}
