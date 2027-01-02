package it.evadid.vm.execution.turtle

import it.evadid.vm.execution.turtle.TurtleCommand.*
import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic, BeReference}
import it.evadid.vm.conversion.dependencies.{LibraryDeclarations, LibraryTexts}
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.state.snap.SnapBlockCatalog.{ExtraBlockSpec, PaletteTab, SnapInputKind}
import it.evadid.vm.types.BeDataType

/** One turtle operation, everything about it in one record ([[TurtleOperations.operations]]): its canonical `name`;
  * the further names Python's module has for it (`aliases`), which Java programs may use too, and those only Java programs
  * do (`javaAliases`); the drawing `command` a call makes; how Java and Python write it where that differs from the
  * canonical name; and its Snap block. Its parameters are those of the library's files
  * ([[TurtleOperations.signatures]]); an operation they do not declare is only drawn (stitches, arcs, `towards`).
  */
final case class TurtleOperation(name: String, aliases: Seq[String], command: TurtleOperation.Command,
    javaAliases: Seq[String] = Nil, javaName: Option[String] = None, pythonName: Option[String] = None, snap: Option[SnapTurtleBlock] = None) {

  /** The drawing command of a call's numeric and text arguments, if they fit the operation. */
  def decode[T](numbers: Seq[T], texts: Seq[String])(using numeric: Fractional[T]): Option[TurtleCommand[T]] = command match {
    case TurtleOperation.Command.Drawing(_, _, decoder, _) => decoder[T](numbers, texts, numeric)
    case TurtleOperation.Command.Stitched(mode) => Some(Stitch(mode, numbers, texts))
    case TurtleOperation.Command.Query(_) => None
  }

  /** The function name of Python's `turtle` module, also the command name a unit test's recorded drawing shows
    * (`["penup"]`).
    */
  def python: String = pythonName.getOrElse(name)

  /** The method name of Java's `Turtle` class. */
  def java: String = javaName.getOrElse(BeEntityName.fromUniversalNameInParts(name).getNameIn(English, NamingStyle.CamelCase))

  /** The names Python's `turtle` module has for the operation, the written one first. */
  def pythonNames: Seq[String] = python +: aliases

  /** The names Java programs call the operation by, the written one, the only one `Turtle.java` has, first. */
  def javaNames: Seq[String] = (java +: (javaAliases ++ pythonNames)).distinct

  /** Every name a language has for the operation, and its canonical one. */
  def writtenNames: Seq[String] = (name +: (pythonNames ++ javaNames)).distinct

  /** What the operation reports, if it is a query rather than a drawing command. */
  def query: Option[TurtleQuery] = command match {
    case TurtleOperation.Command.Query(reported) => Some(reported)
    case _ => None
  }
}

object TurtleOperation {
  /** How a recorded run writes a command's arguments and reads them back. */
  final case class RecordedArguments(write: TurtleCommand[Double] => Seq[ujson.Value], read: Seq[ujson.Value] => Option[TurtleCommand[Double]])

  /** The drawing command of a call's numeric and text arguments, if they fit the operation. */
  type Decode = [T] => (Seq[T], Seq[String], Fractional[T]) => Option[TurtleCommand[T]]

  enum Command {
    /** A command of its own class (`commandClass`). A recorded run saves it compactly as its `persisted` name
      * followed by its `recorded` arguments, e.g. `["Forward", 100]` or `["Circle", 50, null, null]`
      * ([[it.evadid.vm.modules.ModuleCommand]]); `persisted` is also its `$type` tag ([[TurtleCommand]]).
      */
    case Drawing(persisted: String, commandClass: Class[?], decoder: Decode, recorded: RecordedArguments)

    /** A stitch of `mode`, keeping its arguments verbatim. */
    case Stitched(mode: TurtleStitchMode)

    /** Draws nothing and reports where the turtle is. */
    case Query(reported: TurtleQuery)
  }
}

/** A turtle operation's Snap block: its `selector`, which the operation is written as in Snap
  * ([[it.evadid.vm.conversion.intrinsics.TurtleIntrinsics]]); its palette tab and slot kinds; and the block spec the
  * editor injects where vanilla Snap has no such block (`backward`, `home`, `circle`).
  */
final case class SnapTurtleBlock(selector: String, tab: PaletteTab, inputKinds: Seq[SnapInputKind], injected: Option[ExtraBlockSpec] = None)

/** What a turtle query reports: a coordinate of the turtle's position (y pointing up), as Python's `xcor`/`ycor`. */
enum TurtleQuery {
  case X, Y
}

/** The turtle library ([[it.evadid.vm.modules.BeModules.Turtle]]): every operation in one table ([[operations]]),
  * from which the library class programs call ([[turtleClass]]), the spellings
  * ([[it.evadid.vm.conversion.intrinsics.TurtleIntrinsics]]), the Java library, recorded commands and Snap's turtle
  * blocks ([[it.evadid.vm.state.snap.SnapBlockCatalog]]) follow.
  */
object TurtleOperations {

  import TurtleOperation.Command

  /** Numbers, then texts, as the call gave them. */
  private def recordedAsCalled(decoder: TurtleOperation.Decode) = TurtleOperation.RecordedArguments(
    command => command.args.map(ujson.Num(_)) ++ command.stringArgs.map(ujson.Str(_)),
    values => decoder[Double](values.collect { case ujson.Num(value) => value }, values.collect { case ujson.Str(text) => text },
      summon[Fractional[Double]]))

  private def drawing[C <: TurtleCommand[?]](persisted: String, decoder: TurtleOperation.Decode)(using tag: reflect.ClassTag[C]) =
    Command.Drawing(persisted, tag.runtimeClass, decoder, recordedAsCalled(decoder))

  private def one[C <: TurtleCommand[?] : reflect.ClassTag](persisted: String, make: [T] => T => TurtleCommand[T]): Command =
    drawing[C](persisted, [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) =>
      Option.when(numbers.size == 1 && texts.isEmpty)(make(numbers.head)))

  private def two[C <: TurtleCommand[?] : reflect.ClassTag](persisted: String, make: [T] => (T, T) => TurtleCommand[T]): Command =
    drawing[C](persisted, [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) =>
      Option.when(numbers.size == 2 && texts.isEmpty)(make(numbers.head, numbers(1))))

  private def none(persisted: String, command: TurtleCommand[Nothing]): Command = {
    val decoder: TurtleOperation.Decode = [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) =>
      Option.when(numbers.isEmpty && texts.isEmpty)(command)
    Command.Drawing(persisted, command.getClass, decoder, recordedAsCalled(decoder))
  }

  /** A circle records all three slots, `null` where it has none, so steps without an extent stay steps. */
  private val circle: Command = Command.Drawing("Circle", classOf[Circle[?]],
    [T] => (numbers: Seq[T], texts: Seq[String], _: Fractional[T]) =>
      Option.when(numbers.nonEmpty && numbers.size <= 3 && texts.isEmpty)(Circle(numbers.head, numbers.lift(1), numbers.lift(2))),
    TurtleOperation.RecordedArguments({
      case Circle(radius, extent, steps) => Seq(ujson.Num(radius), extent.fold(ujson.Null)(ujson.Num(_)), steps.fold(ujson.Null)(ujson.Num(_)))
      case _ => Nil
    }, {
      case Seq(ujson.Num(radius), extent, steps) => Some(Circle(radius, extent.numOpt, steps.numOpt))
      case _ => None
    }))

  /** A color names it, or gives its red, green and blue parts. */
  private val color: Command = drawing[Color[?]]("Color", [T] => (numbers: Seq[T], texts: Seq[String], numeric: Fractional[T]) =>
    texts.headOption.orElse(Option.when(numbers.size >= 3)(
      numbers.take(3).map(part => numeric.toDouble(part).toInt).mkString("rgb(", ",", ")"))).map(Color(_)))

  /** A text, or a number written as Python's `str` writes it (a whole number without decimals). */
  private val write: Command = drawing[Write[?]]("Write", [T] => (numbers: Seq[T], texts: Seq[String], numeric: Fractional[T]) =>
    (numbers.map(numeric.toDouble), texts) match {
      case (Seq(number), Nil) => Some(Write(NumberText(number)))
      case (Nil, Seq(text)) => Some(Write(text))
      case _ => None
    })

  private def block(selector: String, tab: PaletteTab, inputKinds: SnapInputKind*): Option[SnapTurtleBlock] =
    Some(SnapTurtleBlock(selector, tab, inputKinds.toList))

  /** A block vanilla Snap lacks: the editor injects one with `spec` into `category`. */
  private def injected(selector: String, spec: String, defaults: Seq[ujson.Value], inputKinds: SnapInputKind*): Option[SnapTurtleBlock] =
    Some(SnapTurtleBlock(selector, PaletteTab.Motion, inputKinds.toList, Some(ExtraBlockSpec(spec, "motion", defaults))))

  private def stitch(name: String, mode: TurtleStitchMode): TurtleOperation = TurtleOperation(name, Nil, Command.Stitched(mode))

  import PaletteTab.{Motion, Pen}
  import SnapInputKind.{Color as ColorInput, Numeric as NumericInput}

  /** Every turtle operation; those the library's files declare form the library class, in this order. Java's `Turtle` class
    * names every method in camelCase (`setHeading`, `penSize`, `getX` for `xcor`), also where the canonical name, like
    * Python's, joins the words (`setheading`, `pensize`).
    */
  val operations: Seq[TurtleOperation] = Seq(
    TurtleOperation("forward", Seq("fd"), one[Forward[?]]("Forward", [T] => (value: T) => Forward(value)),
      snap = block("forward", Motion, NumericInput)),
    TurtleOperation("backward", Seq("back", "bk"), one[Backward[?]]("Backward", [T] => (value: T) => Backward(value)),
      snap = injected("backward", "move back %n steps", Seq(10), NumericInput)),
    // The Java turtle API (as in the checked Java exercise) turns with `turnLeft`/`turnRight`.
    TurtleOperation("left", Seq("lt"), one[Left[?]]("Left", [T] => (value: T) => Left(value)),
      javaName = Some("turnLeft"), snap = block("turnLeft", Motion, NumericInput)),
    TurtleOperation("right", Seq("rt"), one[Right[?]]("Right", [T] => (value: T) => Right(value)),
      javaName = Some("turnRight"), snap = block("turn", Motion, NumericInput)),
    TurtleOperation("pen_up", Seq("pu", "up"), none("PenUp", PenUp), pythonName = Some("penup"),
      snap = block("up", Pen)),
    TurtleOperation("pen_down", Seq("pd", "down"), none("PenDown", PenDown),
      pythonName = Some("pendown"), snap = block("down", Pen)),
    TurtleOperation("circle", Nil, circle,
      snap = injected("circle", "circle radius %n", Seq(50), NumericInput)),
    // `goto` is reserved in Java.
    TurtleOperation("goto", Seq("setpos", "setposition"), two[Goto[?]]("Goto", [T] => (x: T, y: T) => Goto(x, y)),
      javaName = Some("setPosition"), snap = block("gotoXY", Motion, NumericInput, NumericInput)),
    TurtleOperation("setheading", Seq("seth"), one[SetHeading[?]]("SetHeading", [T] => (value: T) => SetHeading(value)),
      javaName = Some("setHeading"), snap = block("setHeading", Motion, NumericInput)),
    TurtleOperation("speed", Nil, one[Speed[?]]("Speed", [T] => (value: T) => Speed(value))),
    TurtleOperation("color", Seq("pencolor"), color, javaAliases = Seq("penColor", "setColor"), snap = block("setColor", Pen, ColorInput)),
    TurtleOperation("pensize", Seq("width"), one[PenSize[?]]("PenSize", [T] => (value: T) => PenSize(value)),
      javaAliases = Seq("setSize"), javaName = Some("penSize"), snap = block("setSize", Pen, NumericInput)),
    TurtleOperation("home", Nil, none("Home", Home), snap = injected("home", "go to origin", Nil)),
    TurtleOperation("setx", Nil, one[SetX[?]]("SetX", [T] => (value: T) => SetX(value)),
      javaName = Some("setX"), snap = block("setXPosition", Motion, NumericInput)),
    TurtleOperation("sety", Nil, one[SetY[?]]("SetY", [T] => (value: T) => SetY(value)),
      javaName = Some("setY"), snap = block("setYPosition", Motion, NumericInput)),
    // Java reads coordinates with getters.
    TurtleOperation("xcor", Nil, Command.Query(TurtleQuery.X), javaName = Some("getX"),
      snap = block("xPosition", Motion)),
    TurtleOperation("ycor", Nil, Command.Query(TurtleQuery.Y), javaName = Some("getY"),
      snap = block("yPosition", Motion)),
    TurtleOperation("dot", Nil, one[Dot[?]]("Dot", [T] => (value: T) => Dot(value))),
    TurtleOperation("showturtle", Seq("st"), none("ShowTurtle", ShowTurtle),
      javaName = Some("showTurtle")),
    TurtleOperation("hideturtle", Seq("ht"), none("HideTurtle", HideTurtle),
      javaName = Some("hideTurtle")),
    TurtleOperation("reset", Nil, none("Reset", Reset)),
    TurtleOperation("clear", Nil, none("Clear", Clear),
      snap = block("clear", Pen)),
    TurtleOperation("write", Nil, write),
    TurtleOperation("towards", Nil, two[Towards[?]]("Towards", [T] => (x: T, y: T) => Towards(x, y))),
    TurtleOperation("arc_left", Nil, two[ArcLeft[?]]("ArcLeft", [T] => (radius: T, extent: T) => ArcLeft(radius, extent))),
    TurtleOperation("arc_right", Nil, two[ArcRight[?]]("ArcRight", [T] => (radius: T, extent: T) => ArcRight(radius, extent))),
    stitch("running_stitch", TurtleStitchMode.Running),
    stitch("cross_stitch", TurtleStitchMode.Cross),
    stitch("bean_stitch", TurtleStitchMode.Bean),
    stitch("zigzag_stitch", TurtleStitchMode.Zigzag),
    stitch("z_stitch", TurtleStitchMode.Z),
    stitch("satin_stitch", TurtleStitchMode.Satin),
    stitch("tatami_stitch", TurtleStitchMode.Tatami),
    stitch("jump_stitch", TurtleStitchMode.Jump),
    stitch("tie_stitch", TurtleStitchMode.Tie),
    stitch("trim_stitch", TurtleStitchMode.Trim),
    stitch("stop_running", TurtleStitchMode.StopRunning))

  /** Each canonical name as one shared object, so names compare by identity as well. */
  private val names: Map[String, BeEntityName] = operations.map(operation => operation.name -> BeEntityName.fromUniversalNameInParts(operation.name)).toMap

  /** The canonical name object of `operation`. */
  def name(operation: TurtleOperation): BeEntityName = names(operation.name)

  private val byName: Map[String, TurtleOperation] = operations.map(operation => operation.name -> operation).toMap

  /** The operations by their written names, also as an entity name reads them (`turn_right` for `turnRight`). */
  private val byWrittenName: Map[String, TurtleOperation] = operations.flatMap(operation => operation.writtenNames
    .flatMap(name => Seq(name, BeEntityName.fromCodeString(name).universalInterpretation())).map(_ -> operation)).toMap

  /** The operation a configuration, a recorded call or a grader names: by any name a language has for it, alone or after
    * `turtle` or `Turtle`. Programs' calls are read by each language's own names
    * ([[it.evadid.vm.conversion.intrinsics.TurtleIntrinsics]]).
    */
  def named(written: String): Option[TurtleOperation] = written.trim.split("\\.", -1).toList match {
    case name :: Nil => byWrittenName.get(name)
    case ("turtle" | "Turtle") :: name :: Nil => byWrittenName.get(name)
    case _ => None
  }

  private val byClass: Map[Class[?], TurtleOperation] = operations.flatMap(operation => operation.command match {
    case Command.Drawing(_, commandClass, _, _) => Some(commandClass -> operation)
    case _ => None
  }).toMap

  private val byStitch: Map[TurtleStitchMode, TurtleOperation] = operations.flatMap(operation => operation.command match {
    case Command.Stitched(mode) => Some(mode -> operation)
    case _ => None
  }).toMap

  /** The operation `command` is a call of; none for an unsupported call. */
  def of(command: TurtleCommand[?]): Option[TurtleOperation] = command match {
    case Stitch(mode, _, _) => byStitch.get(mode)
    case _ => byClass.get(command.getClass)
  }

  /** The stitch operation of `mode`. */
  def of(mode: TurtleStitchMode): TurtleOperation = byStitch(mode)

  private val byPersisted: Map[String, TurtleOperation] = operations.flatMap(operation => operation.command match {
    case Command.Drawing(persisted, _, _, _) => Some(persisted -> operation)
    case _ => None
  }).toMap

  /** The drawing operation saved as `persisted` in a recorded run. */
  def persisted(persisted: String): Option[TurtleOperation] = byPersisted.get(persisted)

  private val turtle: BeEntityName = BeEntityName.fromUniversalNameInParts("turtle")

  private val file: LibraryDeclarations = LibraryDeclarations(LibraryTexts.Python.turtle)

  private val signaturesOf: Map[String, Seq[BeFunctionSignature]] = operations.map(operation => operation.name ->
    file.signatures(operation.python, BeFunctionKind.StaticMethod(BeReference.OfClass(turtle), names(operation.name)), BeIntrinsic.Turtle)).toMap

  /** How programs call `operation`, with each number of arguments, the fewest first; none for one that is only drawn. */
  def signatures(operation: TurtleOperation): Seq[BeFunctionSignature] = signaturesOf(operation.name)

  /** The library class programs call, one shared typed definition: its methods carry the canonical name objects. */
  lazy val turtleClass: BeDefineClass =
    BeDefineClass(turtle, methods = operations.flatMap(libraryMethod).map(_.withoutBody).toList)

  def isTurtleMethod(definition: BeFunctionSignature): Boolean = definition.intrinsic.contains(BeIntrinsic.Turtle)

  /** The library method of `operation`, if programs call it. */
  def libraryMethod(operation: TurtleOperation): Option[BeFunctionSignature] = signatures(operation).headOption

  /** The reference to the library method `command` names ([[named]]), for an exercise's rules.
    *
    * @throws IllegalArgumentException when no operation programs call has the name
    */
  def reference(command: String): BeReference.OfFunction = named(command).flatMap(libraryMethod).map(_.reference)
    .getOrElse(throw IllegalArgumentException(s"Unknown turtle command: $command"))

  /** The operation of a library method. */
  def operationOf(method: BeFunctionSignature): TurtleOperation = byName(method.universalName)

  /** What a library method reports, if it is a query rather than a drawing command. */
  def queryOf(method: BeFunctionSignature): Option[TurtleQuery] =
    Option.when(isTurtleMethod(method))(byName.get(method.universalName).flatMap(_.query)).flatten
}
