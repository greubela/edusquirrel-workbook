package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.execution.turtle.{TurtleOperation, TurtleOperations}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}

/** Turtle commands ([[TurtleOperations.operations]]), the shared `turtle.<command>` (`turtle.pen_up`): Python's
  * standard `turtle` module (`turtle.penup`), Java's `Turtle` class of the turtle library (`Turtle.turnRight`) and
  * Snap's motion and pen blocks (`turn`). The binder reads them by name ([[named]]), with every alias in any language;
  * their calls need the turtle library (`KnownDependencies.turtle`, through [[BeIntrinsic.Turtle]]), and the
  * drawing-only commands (stitches) have no method. Every spelling is a field of the operation's record.
  */
private[evadid] object TurtleIntrinsics extends NamedIntrinsicTheme {
  /** The method name of Java's `Turtle` class. */
  def javaName(operation: TurtleOperation): String =
    operation.javaName.getOrElse(BeEntityName.fromUniversalNameInParts(operation.name).getNameIn(English, NamingStyle.CamelCase))

  /** The function name of Python's `turtle` module. */
  def pythonName(operation: TurtleOperation): String = operation.python

  /** The canonical name of a turtle command, `name` itself if it names none. */
  def canonical(name: BeEntityName): BeEntityName =
    TurtleOperations.named(name.universalInterpretation()).fold(name)(TurtleOperations.name)

  override def named(written: String): Option[NamedIntrinsic] = TurtleOperations.named(written).map { operation =>
    val method = TurtleOperations.libraryMethod(operation)
    NamedIntrinsic(TurtleOperations.name(operation), method.flatMap(_.intrinsic), method)
  }

  override val spellings: Seq[IntrinsicSpelling] = TurtleOperations.operations.filter(_.method.nonEmpty).flatMap { operation =>
    val meaning = IntrinsicTheme.operation(BeIntrinsic.Turtle, "turtle", operation.name)
    Seq(IntrinsicSpelling(Python, Seq("turtle", pythonName(operation)), None, None, meaning),
      IntrinsicSpelling(Java, Seq("Turtle", javaName(operation)), None, None, meaning)) ++
      // A custom block of the same label word (`forward`) is the program's own, as a definition shadows a name.
      operation.snap.map(block => IntrinsicSpelling(SnapLanguage, Seq(block.selector), None, Some(block.selector), meaning))
  }
}
