package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.conversion.dependencies.JavaTurtleLibrary

/** Turtle commands, the shared `turtle.<command>` (`turtle.pen_up`): Python's standard `turtle` module (`turtle.penup`)
  * and Java's `Turtle` class of the turtle library (`Turtle.turnRight`). The binder reads turtle commands by name, with
  * every alias ([[TurtleCommand.resolveTurtleMethod]]).
  */
object TurtleIntrinsics extends IntrinsicTheme {
  /** Names Python's standard `turtle` module spells differently. */
  private val pythonNames = Map("pen_up" -> "penup", "pen_down" -> "pendown")

  override val readByName: Boolean = true

  override val spellings: Seq[IntrinsicSpelling] = TurtleCommand.turtleClass.methods.flatMap { method =>
    val name = method.functionTypeInfo.displayName.universalInterpretation()
    val meaning = IntrinsicTheme.shared(Seq("turtle", name))
    Seq(IntrinsicSpelling(Python, Seq("turtle", pythonNames.getOrElse(name, name)), None, None, meaning),
      IntrinsicSpelling(Java, Seq("Turtle", JavaTurtleLibrary.methodName(method)), None, None, meaning))
  }
}
