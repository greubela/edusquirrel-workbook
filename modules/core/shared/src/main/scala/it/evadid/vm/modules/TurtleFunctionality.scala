package it.evadid.vm.modules

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.vectorShapes.svg.{TurtleCommand, TurtleStitchMode}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand.*
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.types.BeDataType
import it.evadid.vm.types.BeDataType.{Numeric, String as Text, Unit as UnitType}

/** One turtle operation: its canonical `name` and the `aliases` programs, tests and graders may write; its
  * `parameters` when programs call it as a method of the turtle library (stitches are only drawn); how a call's
  * arguments make its drawing command (`decode`); and the names Java's `Turtle` class and Python's `turtle` module
  * give it where they differ from the canonical name.
  */
final case class TurtleOperation(name: String, aliases: Seq[String], parameters: Option[Seq[(String, BeDataType)]],
    decode: TurtleOperation.Decode, javaSpelling: Option[String] = None, pythonSpelling: Option[String] = None) {
  /** The method name of Java's `Turtle` class. */
  def javaName: String = javaSpelling.getOrElse(BeEntityName.fromUniversalNameInParts(name).getNameIn(English, NamingStyle.CamelCase))

  /** The function name of Python's `turtle` module. */
  def pythonName: String = pythonSpelling.getOrElse(name)
}

object TurtleOperation {
  /** The drawing command of a call's numeric and text arguments, if they fit the operation. */
  type Decode = [T] => (Seq[T], Seq[String], Fractional[T]) => Option[TurtleCommand[T]]
}

/** The turtle library ([[BeModules.Turtle]]): its operations in one table ([[operations]]), from which the binder's
  * names and aliases, the library class programs call ([[turtleClass]]), the languages' spellings and the decoding of
  * drawing commands ([[TurtleCommand.fromCall]]) follow.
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

  /** Stitches keep their arguments verbatim. */
  private def stitch(mode: TurtleStitchMode): TurtleOperation.Decode =
    [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) => Some(Stitch(mode, numbers, texts))

  private def method(parameters: (String, BeDataType)*): Option[Seq[(String, BeDataType)]] = Some(parameters)

  /** Every turtle operation; those with parameters form the library class, in this order. */
  val operations: Seq[TurtleOperation] = Seq(
    TurtleOperation("forward", Seq("fd"), method("distance" -> Numeric), one([T] => (value: T) => Forward(value))),
    TurtleOperation("backward", Seq("back", "bk"), method("distance" -> Numeric), one([T] => (value: T) => Backward(value))),
    // The Java turtle API (as in the checked Java exercise) turns with `turnLeft`/`turnRight`.
    TurtleOperation("left", Seq("lt", "turn_left", "turnleft"), method("angle" -> Numeric), one([T] => (value: T) => Left(value)), Some("turnLeft")),
    TurtleOperation("right", Seq("rt", "turn", "turn_right", "turnright"), method("angle" -> Numeric), one([T] => (value: T) => Right(value)), Some("turnRight")),
    TurtleOperation("pen_up", Seq("penup", "pu", "up"), method(), none(PenUp), pythonSpelling = Some("penup")),
    TurtleOperation("pen_down", Seq("pendown", "pd", "down"), method(), none(PenDown), pythonSpelling = Some("pendown")),
    TurtleOperation("circle", Nil, method("radius" -> Numeric), circle),
    // `goto` is reserved in Java.
    TurtleOperation("goto", Seq("setpos", "setposition", "goto_x_y", "gotoxy"), method("x" -> Numeric, "y" -> Numeric),
      two([T] => (x: T, y: T) => Goto(x, y)), Some("setPosition")),
    TurtleOperation("setheading", Seq("seth", "set_heading"), method("angle" -> Numeric), one([T] => (value: T) => SetHeading(value))),
    TurtleOperation("speed", Nil, method("value" -> Numeric), one([T] => (value: T) => Speed(value))),
    TurtleOperation("color", Seq("pencolor", "pen_color", "setcolor", "set_color"), method("value" -> Text), color),
    TurtleOperation("pensize", Seq("setsize", "width"), method("width" -> Numeric), one([T] => (value: T) => PenSize(value))),
    TurtleOperation("home", Nil, method(), none(Home)),
    TurtleOperation("setx", Seq("set_x", "setxposition"), method("x" -> Numeric), one([T] => (value: T) => SetX(value))),
    TurtleOperation("sety", Seq("set_y", "setyposition"), method("y" -> Numeric), one([T] => (value: T) => SetY(value))),
    TurtleOperation("dot", Nil, method("size" -> Numeric), one([T] => (value: T) => Dot(value))),
    TurtleOperation("showturtle", Seq("st", "show_turtle"), method(), none(ShowTurtle)),
    TurtleOperation("hideturtle", Seq("ht", "hide_turtle"), method(), none(HideTurtle)),
    TurtleOperation("reset", Nil, method(), none(Reset)),
    TurtleOperation("clear", Seq("clearscreen", "clear_screen"), method(), none(Clear)),
    TurtleOperation("towards", Nil, None, two([T] => (x: T, y: T) => Towards(x, y))),
    TurtleOperation("arc_left", Seq("arc", "arcleft"), None, two([T] => (radius: T, extent: T) => ArcLeft(radius, extent))),
    TurtleOperation("arc_right", Seq("arcright"), None, two([T] => (radius: T, extent: T) => ArcRight(radius, extent))),
    TurtleOperation("running_stitch", Seq("runningstitch"), None, stitch(TurtleStitchMode.Running)),
    TurtleOperation("cross_stitch", Seq("crossstitch"), None, stitch(TurtleStitchMode.Cross)),
    TurtleOperation("bean_stitch", Seq("beanstitch"), None, stitch(TurtleStitchMode.Bean)),
    TurtleOperation("zigzag_stitch", Seq("zigzagstitch"), None, stitch(TurtleStitchMode.Zigzag)),
    TurtleOperation("z_stitch", Seq("zstitch"), None, stitch(TurtleStitchMode.Z)),
    TurtleOperation("satin_stitch", Seq("satinstitch"), None, stitch(TurtleStitchMode.Satin)),
    TurtleOperation("tatami_stitch", Seq("tatamistitch"), None, stitch(TurtleStitchMode.Tatami)),
    TurtleOperation("jump_stitch", Seq("jumpstitch"), None, stitch(TurtleStitchMode.Jump)),
    TurtleOperation("tie_stitch", Seq("tiestitch"), None, stitch(TurtleStitchMode.Tie)),
    TurtleOperation("trim_stitch", Seq("trimstitch", "trim"), None, stitch(TurtleStitchMode.Trim)),
    TurtleOperation("stop_running", Seq("stoprunning"), None, stitch(TurtleStitchMode.StopRunning)))

  /** Each canonical name as one shared object, so names compare by identity as well. */
  private val names: Map[String, BeEntityName] = operations.map(operation => operation.name -> BeEntityName.fromUniversalNameInParts(operation.name)).toMap

  private val byAlias: Map[String, TurtleOperation] = operations.flatMap(operation => (operation.name +: operation.aliases).map(_ -> operation)).toMap

  /** The canonical name of the operation `name` (canonical). */
  def name(canonical: String): BeEntityName = names(canonical)

  /** The operation a name written in source means: unqualified or with the `turtle`/`Turtle` qualifier, in any case
    * and notation.
    */
  def operation(sourceName: String): Option[TurtleOperation] = {
    val unqualified = sourceName.trim.split("\\.", -1).toList match {
      case name :: Nil => Some(name)
      case owner :: name :: Nil if owner == "turtle" || owner == "Turtle" => Some(name)
      case _ => None
    }
    unqualified.flatMap(name => byAlias.get(name.toLowerCase.replace('-', '_'))
      .orElse(byAlias.get(NamingStyle.fromAnyNotationToParts(name).mkString("_"))))
  }

  /** The canonical name a known turtle alias means. */
  def resolveCanonicalNames(sourceName: String): Option[BeEntityName] = operation(sourceName).map(operation => names(operation.name))

  def resolveCanonicalNames(name: BeEntityName): Option[BeEntityName] = resolveCanonicalNames(name.universalInterpretation())

  /** The same alias normalization is used for source occurrences and execution. */
  def canonicalName(name: BeEntityName): BeEntityName = resolveCanonicalNames(name).getOrElse(name)

  /** The library class programs call, one shared typed definition: its methods carry the canonical name objects. */
  lazy val turtleClass: BeDefineClass = {
    def variable(name: String, dataType: BeDataType) = BeDefineVariable(BeEntityName.fromUniversalNameInParts(name), dataType)
    val signatures = operations.flatMap(operation => operation.parameters.map(parameters => BeDefineClass.MethodSignature(
      names(operation.name), parameters.map(variable).toList, Some(variable("result", UnitType)))))
    val definition = BeDefineClass.withMethods(BeEntityName.fromUniversalNameInParts("turtle"), Nil, signatures.toList)
    definition.copy(methods = definition.methods.map(method => method.copy(
      functionTypeInfo = method.functionTypeInfo.copy(funcType = BeDefineFunction.StaticMethod),
      intrinsic = Some(BeIntrinsic.Turtle))))
  }

  def isTurtleMethod(definition: BeDefineFunction): Boolean = definition.intrinsic.contains(BeIntrinsic.Turtle)

  /** The library method a name written in source calls. */
  def resolveTurtleMethod(sourceName: String): Option[BeDefineFunction] =
    resolveCanonicalNames(sourceName).flatMap(name => turtleClass.methods.find(_.functionTypeInfo.displayName == name))

  def resolveTurtleMethod(name: BeEntityName): Option[BeDefineFunction] = resolveTurtleMethod(name.universalInterpretation())

  /** The operation of a library method. */
  def operationOf(method: BeDefineFunction): TurtleOperation =
    byAlias(method.functionTypeInfo.displayName.universalInterpretation())
}
