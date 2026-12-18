package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python, SnapLanguage}
import it.evadid.vm.modules.{TurtleFunctionality, TurtleOperation}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.state.snap.SnapTurtleCatalog

/** Turtle commands ([[TurtleFunctionality.operations]]), the shared `turtle.<command>` (`turtle.pen_up`): Python's
  * standard `turtle` module (`turtle.penup`), Java's `Turtle` class of the turtle library (`Turtle.turnRight`) and
  * Snap's motion and pen blocks (`turn`, from [[SnapTurtleCatalog]]). The binder reads them by name ([[named]]), with
  * every alias in any language; their calls need the turtle library (`KnownDependencies.turtle`, through
  * [[BeIntrinsic.Turtle]]), and the drawing-only commands (stitches) have no method.
  */
private[evadid] object TurtleIntrinsics extends NamedIntrinsicTheme {
  /** The aliases of a command and how Java and Python write it where that differs from its canonical name. Java's
    * `Turtle` class names every method in camelCase (`setHeading`, `penSize`, `getX` for `xcor`), also where the
    * canonical name, like Python's, joins the words (`setheading`, `pensize`).
    */
  private final case class Spelling(aliases: Seq[String], java: Option[String] = None, python: Option[String] = None)

  private def aliases(names: String*): Spelling = Spelling(names)

  private val table: Map[String, Spelling] = Map(
    "forward" -> aliases("fd"),
    "backward" -> aliases("back", "bk"),
    // The Java turtle API (as in the checked Java exercise) turns with `turnLeft`/`turnRight`.
    "left" -> Spelling(Seq("lt", "turn_left", "turnleft"), java = Some("turnLeft")),
    "right" -> Spelling(Seq("rt", "turn", "turn_right", "turnright"), java = Some("turnRight")),
    "pen_up" -> Spelling(Seq("penup", "pu", "up"), python = Some("penup")),
    "pen_down" -> Spelling(Seq("pendown", "pd", "down"), python = Some("pendown")),
    // `goto` is reserved in Java.
    "goto" -> Spelling(Seq("setpos", "setposition", "goto_x_y", "gotoxy"), java = Some("setPosition")),
    "setheading" -> Spelling(Seq("seth", "set_heading"), java = Some("setHeading")),
    "color" -> aliases("pencolor", "pen_color", "setcolor", "set_color"),
    "pensize" -> Spelling(Seq("setsize", "width"), java = Some("penSize")),
    "setx" -> Spelling(Seq("set_x", "setxposition"), java = Some("setX")),
    "sety" -> Spelling(Seq("set_y", "setyposition"), java = Some("setY")),
    // Java reads coordinates with getters.
    "xcor" -> Spelling(Seq("get_x"), java = Some("getX")),
    "ycor" -> Spelling(Seq("get_y"), java = Some("getY")),
    "showturtle" -> Spelling(Seq("st", "show_turtle"), java = Some("showTurtle")),
    "hideturtle" -> Spelling(Seq("ht", "hide_turtle"), java = Some("hideTurtle")),
    "clear" -> aliases("clearscreen", "clear_screen"),
    "arc_left" -> aliases("arc", "arcleft"),
    "arc_right" -> aliases("arcright"),
    "running_stitch" -> aliases("runningstitch"),
    "cross_stitch" -> aliases("crossstitch"),
    "bean_stitch" -> aliases("beanstitch"),
    "zigzag_stitch" -> aliases("zigzagstitch"),
    "z_stitch" -> aliases("zstitch"),
    "satin_stitch" -> aliases("satinstitch"),
    "tatami_stitch" -> aliases("tatamistitch"),
    "jump_stitch" -> aliases("jumpstitch"),
    "tie_stitch" -> aliases("tiestitch"),
    "trim_stitch" -> aliases("trimstitch", "trim"),
    "stop_running" -> aliases("stoprunning"))

  private def spelling(operation: TurtleOperation): Spelling = table.getOrElse(operation.name, Spelling(Nil))

  /** The method name of Java's `Turtle` class. */
  def javaName(operation: TurtleOperation): String =
    spelling(operation).java.getOrElse(BeEntityName.fromUniversalNameInParts(operation.name).getNameIn(English, NamingStyle.CamelCase))

  /** The function name of Python's `turtle` module. */
  def pythonName(operation: TurtleOperation): String = spelling(operation).python.getOrElse(operation.name)

  private val byAlias: Map[String, TurtleOperation] =
    TurtleFunctionality.operations.flatMap(operation => (operation.name +: spelling(operation).aliases).map(_ -> operation)).toMap

  /** The operation a name written in source or configuration means: unqualified or with the `turtle`/`Turtle`
    * qualifier, in any case and notation.
    */
  def operation(written: String): Option[TurtleOperation] = {
    val unqualified = written.trim.split("\\.", -1).toList match {
      case name :: Nil => Some(name)
      case owner :: name :: Nil if owner == "turtle" || owner == "Turtle" => Some(name)
      case _ => None
    }
    unqualified.flatMap(name => byAlias.get(name.toLowerCase.replace('-', '_'))
      .orElse(byAlias.get(NamingStyle.fromAnyNotationToParts(name).mkString("_"))))
  }

  /** The canonical name of a turtle command, `name` itself if it names none. */
  def canonical(name: BeEntityName): BeEntityName =
    operation(name.universalInterpretation()).fold(name)(operation => TurtleFunctionality.name(operation.name))

  override def named(written: String): Option[NamedIntrinsic] = operation(written).map { operation =>
    val method = TurtleFunctionality.libraryMethod(operation)
    NamedIntrinsic(TurtleFunctionality.name(operation.name), method.flatMap(_.intrinsic), method)
  }

  override val spellings: Seq[IntrinsicSpelling] = TurtleFunctionality.operations.filter(_.parameters.nonEmpty).flatMap { operation =>
    val meaning = IntrinsicTheme.shared(Seq("turtle", operation.name))
    val snap = SnapTurtleCatalog.Primitives.filter(primitive => this.operation(primitive.turtleCommand).contains(operation))
    Seq(IntrinsicSpelling(Python, Seq("turtle", pythonName(operation)), None, None, meaning),
      IntrinsicSpelling(Java, Seq("Turtle", javaName(operation)), None, None, meaning)) ++
      snap.map(primitive => IntrinsicSpelling(SnapLanguage, Seq(primitive.snapSelector), None, None, meaning))
  }
}
