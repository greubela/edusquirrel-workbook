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
  def statementFromPython(source: String): BeExpression = statementsFromPython(source).headOption
    .getOrElse(throw IllegalArgumentException(s"Expected one statement in '$source'."))

  private def statementsFromPython(source: String): Seq[BeExpression] =
    SourceParsing.parse(source, SourceLanguage.Python).parsed().program.fullProgram match {
      case BeStartProgram(Some(BeSequence(statements, _))) => statements
      case _ => Nil
    }

  /** The last statement of `prelude` and `source`: `source` read where the prelude's variables exist. */
  private def templateFromPython(source: String, prelude: String = ""): BeBlockTemplate =
    BeBlockTemplate(statementsFromPython(prelude + source).lastOption
      .getOrElse(throw IllegalArgumentException(s"Expected a statement in '$source'.")))

  /** Turtle motion and pen commands, repetition and branching. */
  lazy val turtle: BeBlockLibrary = BeBlockLibrary(
    List("forward(100)", "backward(100)", "left(90)", "right(90)", "penup()", "pendown()",
      "for _ in range(4):\n    pass", "while True:\n    pass", "if True:\n    pass\nelse:\n    pass")
      .map(templateFromPython(_)))

  private val listPrelude = "items = [3, 1, 2]\n"

  /** Lists (creating one, looping over its items, inserting, removing, searching), texts and maths built-ins. Values
    * are shown printed; their inputs are editable.
    */
  lazy val values: BeBlockLibrary = BeBlockLibrary(
    List(listPrelude, "for item in items:\n    print(item)", "items.insert(0, 5)", "items.pop(0)", "print(5 in items)",
      "print(index_of(items, 5))").map(templateFromPython(_, listPrelude)) ++
    List("print(len(\"Hallo\"))", "print(\"Hallo\"[0])", "print(\"Hallo\".upper())", "print(\"Hallo\".lower())",
      "print(\" Hallo \".strip())", "print(\"ll\" in \"Hallo\")", "print(math.pi)", "print(math.floor(2.5 + 0.5))",
      "print(random.randint(1, 6))").map(templateFromPython(_)))

  /** The block editor's default library: [[turtle]], then [[values]]. */
  lazy val standard: BeBlockLibrary = BeBlockLibrary(turtle.templates ++ values.templates)
}
