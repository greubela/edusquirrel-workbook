package it.evadid.vm.editing

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.others.BeStartProgram

/** A template that a block editor can copy into a program. */
final case class BeBlockTemplate(statement: BeExpression)

/** Statement templates offered by a block editor, built with the same parser as source programs
  * so that inserted blocks convert and execute like typed code.
  */
final case class BeBlockLibrary(templates: Seq[BeBlockTemplate])

object BeBlockLibrary {

  /** The first statement of a one-statement Python program. */
  def statementFromPython(source: String): BeExpression =
    SourceParsing.parse(source, SourceLanguage.Python).parsed().program.fullProgram match {
      case BeStartProgram(Some(BeSequence(statement +: _, _))) => statement
      case other => throw IllegalArgumentException(s"Expected one statement in '$source', got $other.")
    }

  /** Turtle motion and pen commands, repetition and branching. */
  lazy val turtle: BeBlockLibrary = BeBlockLibrary(
    List("forward(100)", "backward(100)", "left(90)", "right(90)", "penup()", "pendown()",
      "for _ in range(4):\n    pass", "while True:\n    pass", "if True:\n    pass\nelse:\n    pass")
      .map(source => BeBlockTemplate(statementFromPython(source))))
}
