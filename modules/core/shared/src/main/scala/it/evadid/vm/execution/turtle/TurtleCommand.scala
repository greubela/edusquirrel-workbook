package it.evadid.vm.execution.turtle

import it.evadid.vm.naming.BeEntityName
import upickle.default.*
import upickle.implicits.key

/** Typed drawing operations. Text aliases and argument lists are decoded at language boundaries, by the operations of
  * [[TurtleOperations]].
  */
sealed trait TurtleCommand[+T] derives ReadWriter {

  import TurtleCommand.*

  /** The canonical name of the operation it is a call of; an unsupported call keeps the name it was called by. */
  def name: BeEntityName = this match {
    case Unsupported(entityName, _, _) => entityName
    case _ => TurtleOperations.of(this).fold(throw IllegalStateException(s"No turtle operation for $this"))(TurtleOperations.name)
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
  @key("Running") case Running
  @key("Cross") case Cross
  @key("Bean") case Bean
  @key("Zigzag") case Zigzag
  @key("Z") case Z
  @key("Satin") case Satin
  @key("Tatami") case Tatami
  @key("Jump") case Jump
  @key("Tie") case Tie
  @key("Trim") case Trim
  @key("StopRunning") case StopRunning

  def name: BeEntityName = TurtleOperations.name(TurtleOperations.of(this))
}

object TurtleCommand {
  @key("Forward")
  case class Forward[+T](distance: T) extends TurtleCommand[T] derives ReadWriter

  @key("Backward")
  case class Backward[+T](distance: T) extends TurtleCommand[T] derives ReadWriter

  @key("Left")
  case class Left[+T](degrees: T) extends TurtleCommand[T] derives ReadWriter

  @key("Right")
  case class Right[+T](degrees: T) extends TurtleCommand[T] derives ReadWriter

  @key("SetHeading")
  case class SetHeading[+T](degrees: T) extends TurtleCommand[T] derives ReadWriter

  @key("SetX")
  case class SetX[+T](x: T) extends TurtleCommand[T] derives ReadWriter

  @key("SetY")
  case class SetY[+T](y: T) extends TurtleCommand[T] derives ReadWriter

  @key("Dot")
  case class Dot[+T](size: T) extends TurtleCommand[T] derives ReadWriter

  @key("PenSize")
  case class PenSize[+T](size: T) extends TurtleCommand[T] derives ReadWriter

  @key("Speed")
  case class Speed[+T](speed: T) extends TurtleCommand[T] derives ReadWriter

  @key("Goto")
  case class Goto[+T](x: T, y: T) extends TurtleCommand[T] derives ReadWriter

  @key("Towards")
  case class Towards[+T](x: T, y: T) extends TurtleCommand[T] derives ReadWriter

  @key("ArcLeft")
  case class ArcLeft[+T](radius: T, extent: T) extends TurtleCommand[T] derives ReadWriter

  @key("ArcRight")
  case class ArcRight[+T](radius: T, extent: T) extends TurtleCommand[T] derives ReadWriter

  @key("PenUp")
  case object PenUp extends TurtleCommand[Nothing]

  @key("PenDown")
  case object PenDown extends TurtleCommand[Nothing]

  @key("ShowTurtle")
  case object ShowTurtle extends TurtleCommand[Nothing]

  @key("HideTurtle")
  case object HideTurtle extends TurtleCommand[Nothing]

  @key("Home")
  case object Home extends TurtleCommand[Nothing]

  @key("Reset")
  case object Reset extends TurtleCommand[Nothing]

  @key("Clear")
  case object Clear extends TurtleCommand[Nothing]

  @key("Circle")
  case class Circle[+T](radius: T, extent: Option[T] = None, steps: Option[T] = None) extends TurtleCommand[T] derives ReadWriter

  @key("Color")
  case class Color[+T](color: String) extends TurtleCommand[T] derives ReadWriter

  /** Writes `text` at the turtle's position, which stays unchanged. */
  @key("Write")
  case class Write[+T](text: String) extends TurtleCommand[T] derives ReadWriter

  /** Parameters are retained verbatim; the preview currently applies only the stitch mode. */
  @key("Stitch")
  case class Stitch[+T](mode: TurtleStitchMode, numeric: Seq[T] = Nil, text: Seq[String] = Nil) extends TurtleCommand[T] derives ReadWriter

  /** Unsupported or malformed VM calls remain observable without drawing geometry. */
  @key("Unsupported")
  case class Unsupported[+T](entityName: BeEntityName, numeric: Seq[T], text: Seq[String]) extends TurtleCommand[T] derives ReadWriter


  def fromText[T: Fractional](name: String, args: Seq[T] = Nil, stringArgs: Seq[String] = Nil): TurtleCommand[T] =
    fromCall(BeEntityName.fromCodeString(name.trim.toLowerCase.replace('-', '_')), args, stringArgs)

  /** The drawing command of a call of `name` (any alias), or an unsupported command when no operation takes its
    * arguments.
    */
  def fromCall[T: Fractional](name: BeEntityName, args: Seq[T] = Nil, stringArgs: Seq[String] = Nil): TurtleCommand[T] =
    TurtleOperations.named(name.universalInterpretation()).flatMap(_.decode[T](args, stringArgs))
      .getOrElse(Unsupported(name, args, stringArgs))
}
