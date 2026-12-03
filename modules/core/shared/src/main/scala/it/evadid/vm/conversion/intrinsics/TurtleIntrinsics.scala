package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}

/** Turtle commands, the shared `turtle.<command>` (`turtle.pen_up`): Python's standard `turtle` module (`turtle.penup`)
  * and Java's `Turtle` class of the turtle library (`Turtle.turnRight`). The binder reads turtle commands by name, with
  * every alias ([[TurtleFunctionality]]).
  */
private[vm] object TurtleIntrinsics extends IntrinsicTheme {
  override val readByName: Boolean = true

  override val spellings: Seq[IntrinsicSpelling] = TurtleFunctionality.operations.filter(_.parameters.nonEmpty).flatMap { operation =>
    val meaning = IntrinsicTheme.shared(Seq("turtle", operation.name))
    Seq(IntrinsicSpelling(Python, Seq("turtle", operation.pythonName), None, None, meaning),
      IntrinsicSpelling(Java, Seq("Turtle", operation.javaName), None, None, meaning))
  }
}
