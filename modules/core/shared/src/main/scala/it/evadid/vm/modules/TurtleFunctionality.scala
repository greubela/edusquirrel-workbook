package it.evadid.vm.modules

import it.evadid.core.datastructures.vectorShapes.svg.{TurtleCommand, TurtleStitchMode}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand.*
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.vm.types.BeDataType.{AnyType, Numeric, String as Text, Unit as UnitType}

/** One turtle operation: its canonical `name`; its `parameters` when programs call it as a method of the turtle library
  * (stitches are only drawn); and how a call's arguments make its drawing command (`decode`). A `query` draws nothing
  * and reports where the turtle is ([[TurtleQuery]]). How languages write it is
  * [[it.evadid.vm.conversion.intrinsics.TurtleIntrinsics]].
  */
final case class TurtleOperation(name: String, parameters: Option[Seq[(String, BeDataType)]], decode: TurtleOperation.Decode,
    query: Option[TurtleQuery] = None)

/** What a turtle query reports: a coordinate of the turtle's position (y pointing up), as Python's `xcor`/`ycor`. */
enum TurtleQuery {
  case X, Y
}

object TurtleOperation {
  /** The drawing command of a call's numeric and text arguments, if they fit the operation. */
  type Decode = [T] => (Seq[T], Seq[String], Fractional[T]) => Option[TurtleCommand[T]]
}

/** The turtle library ([[BeModules.Turtle]]) at run time: its operations in one table ([[operations]]), from which the
  * library class programs call ([[turtleClass]]) and the decoding of drawing commands ([[TurtleCommand.fromCall]])
  * follow. Names and spellings are the intrinsic theme [[it.evadid.vm.conversion.intrinsics.TurtleIntrinsics]].
  */
object TurtleFunctionality {
  private def one(make: [T] => T => TurtleCommand[T]): TurtleOperation.Decode =
    [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) => Option.when(numbers.size == 1 && texts.isEmpty)(make(numbers.head))

  private def two(make: [T] => (T, T) => TurtleCommand[T]): TurtleOperation.Decode =
    [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) => Option.when(numbers.size == 2 && texts.isEmpty)(make(numbers.head, numbers(1)))

  private def none(command: TurtleCommand[Nothing]): TurtleOperation.Decode =
    [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) => Option.when(numbers.isEmpty && texts.isEmpty)(command)

  private val circle: TurtleOperation.Decode = [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) =>
    Option.when(numbers.nonEmpty && numbers.size <= 3 && texts.isEmpty)(Circle(numbers.head, numbers.lift(1), numbers.lift(2)))

  /** A color names it, or gives its red, green and blue parts. */
  private val color: TurtleOperation.Decode = [T] => (numbers: Seq[T], texts: Seq[String], numeric: Fractional[T]) =>
    texts.headOption.orElse(Option.when(numbers.size >= 3)(
      numbers.take(3).map(part => numeric.toDouble(part).toInt).mkString("rgb(", ",", ")"))).map(Color(_))

  /** A text, or a number written as Python's `str` writes it (a whole number without decimals). */
  private val write: TurtleOperation.Decode = [T] => (numbers: Seq[T], texts: Seq[String], numeric: Fractional[T]) =>
    (numbers.map(numeric.toDouble), texts) match {
      case (Seq(number), Nil) => Some(Write(if number.isWhole && math.abs(number) < 1e15 then number.toLong.toString else number.toString))
      case (Nil, Seq(text)) => Some(Write(text))
      case _ => None
    }

  /** Stitches keep their arguments verbatim. */
  private def stitch(mode: TurtleStitchMode): TurtleOperation.Decode =
    [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) => Some(Stitch(mode, numbers, texts))

  private val nothing: TurtleOperation.Decode = [T] => (_: Seq[T], _: Seq[String], _: Fractional[T]) => None

  private def query(name: String, reported: TurtleQuery): TurtleOperation = TurtleOperation(name, method(), nothing, Some(reported))

  private def method(parameters: (String, BeDataType)*): Option[Seq[(String, BeDataType)]] = Some(parameters)

  /** Every turtle operation; those with parameters form the library class, in this order. */
  val operations: Seq[TurtleOperation] = Seq(
    TurtleOperation("forward", method("distance" -> Numeric), one([T] => (value: T) => Forward(value))),
    TurtleOperation("backward", method("distance" -> Numeric), one([T] => (value: T) => Backward(value))),
    TurtleOperation("left", method("angle" -> Numeric), one([T] => (value: T) => Left(value))),
    TurtleOperation("right", method("angle" -> Numeric), one([T] => (value: T) => Right(value))),
    TurtleOperation("pen_up", method(), none(PenUp)),
    TurtleOperation("pen_down", method(), none(PenDown)),
    TurtleOperation("circle", method("radius" -> Numeric), circle),
    TurtleOperation("goto", method("x" -> Numeric, "y" -> Numeric), two([T] => (x: T, y: T) => Goto(x, y))),
    TurtleOperation("setheading", method("angle" -> Numeric), one([T] => (value: T) => SetHeading(value))),
    TurtleOperation("speed", method("value" -> Numeric), one([T] => (value: T) => Speed(value))),
    TurtleOperation("color", method("value" -> Text), color),
    TurtleOperation("pensize", method("width" -> Numeric), one([T] => (value: T) => PenSize(value))),
    TurtleOperation("home", method(), none(Home)),
    TurtleOperation("setx", method("x" -> Numeric), one([T] => (value: T) => SetX(value))),
    TurtleOperation("sety", method("y" -> Numeric), one([T] => (value: T) => SetY(value))),
    query("xcor", TurtleQuery.X),
    query("ycor", TurtleQuery.Y),
    TurtleOperation("dot", method("size" -> Numeric), one([T] => (value: T) => Dot(value))),
    TurtleOperation("showturtle", method(), none(ShowTurtle)),
    TurtleOperation("hideturtle", method(), none(HideTurtle)),
    TurtleOperation("reset", method(), none(Reset)),
    TurtleOperation("clear", method(), none(Clear)),
    TurtleOperation("write", method("text" -> AnyType), write),
    TurtleOperation("towards", None, two([T] => (x: T, y: T) => Towards(x, y))),
    TurtleOperation("arc_left", None, two([T] => (radius: T, extent: T) => ArcLeft(radius, extent))),
    TurtleOperation("arc_right", None, two([T] => (radius: T, extent: T) => ArcRight(radius, extent))),
    TurtleOperation("running_stitch", None, stitch(TurtleStitchMode.Running)),
    TurtleOperation("cross_stitch", None, stitch(TurtleStitchMode.Cross)),
    TurtleOperation("bean_stitch", None, stitch(TurtleStitchMode.Bean)),
    TurtleOperation("zigzag_stitch", None, stitch(TurtleStitchMode.Zigzag)),
    TurtleOperation("z_stitch", None, stitch(TurtleStitchMode.Z)),
    TurtleOperation("satin_stitch", None, stitch(TurtleStitchMode.Satin)),
    TurtleOperation("tatami_stitch", None, stitch(TurtleStitchMode.Tatami)),
    TurtleOperation("jump_stitch", None, stitch(TurtleStitchMode.Jump)),
    TurtleOperation("tie_stitch", None, stitch(TurtleStitchMode.Tie)),
    TurtleOperation("trim_stitch", None, stitch(TurtleStitchMode.Trim)),
    TurtleOperation("stop_running", None, stitch(TurtleStitchMode.StopRunning)))

  /** Each canonical name as one shared object, so names compare by identity as well. */
  private val names: Map[String, BeEntityName] = operations.map(operation => operation.name -> BeEntityName.fromUniversalNameInParts(operation.name)).toMap

  /** The canonical name of the operation `name` (canonical). */
  def name(canonical: String): BeEntityName = names(canonical)

  /** The library class programs call, one shared typed definition: its methods carry the canonical name objects. */
  lazy val turtleClass: BeDefineClass = {
    def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromUniversalNameInParts(name), dataType)

    val signatures = operations.flatMap(operation => operation.parameters.map(parameters => BeDefineClass.MethodSignature(
      names(operation.name), parameters.map(variable).toList,
      Some(variable("result", if operation.query.nonEmpty then Numeric else UnitType)))))
    val definition = BeDefineClass.withMethods(BeEntityName.fromUniversalNameInParts("turtle"), Nil, signatures.toList)
    definition.copy(methods = definition.methods.map(method => method.copy(
      functionTypeInfo = method.functionTypeInfo.copy(funcType = BeDefineFunction.StaticMethod),
      intrinsic = Some(BeIntrinsic.Turtle))))
  }

  def isTurtleMethod(definition: BeDefineFunction): Boolean = definition.intrinsic.contains(BeIntrinsic.Turtle)

  /** The library method of `operation`, if programs call it. */
  def libraryMethod(operation: TurtleOperation): Option[BeDefineFunction] =
    turtleClass.methods.find(_.functionTypeInfo.displayName == names(operation.name))

  private val byName: Map[String, TurtleOperation] = operations.map(operation => operation.name -> operation).toMap

  /** The operation of a library method. */
  def operationOf(method: BeDefineFunction): TurtleOperation = byName(method.universalName)

  /** What a library method reports, if it is a query rather than a drawing command. */
  def queryOf(method: BeDefineFunction): Option[TurtleQuery] =
    Option.when(isTurtleMethod(method))(byName.get(method.universalName).flatMap(_.query)).flatten
}
