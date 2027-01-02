package it.evadid.vm.editing.tree

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.others.BeStartProgram

/** A template that a block editor can copy into a program. */
final case class BeBlockTemplate(statement: BeExpression)

/** Statement templates offered by a block editor, built with the same parser as source programs
  * so that inserted blocks convert and execute like typed code. They are read as programs depending on every library
  * an exercise can give ([[KnownDependencies.libraries]]).
  */
final case class BeBlockLibrary(templates: Seq[BeBlockTemplate])

object BeBlockLibrary {

  /** The first statement of a one-statement Python program. */
  def statementFromPython(source: String): BeExpression = statementsFromPython(source).headOption
    .getOrElse(throw IllegalArgumentException(s"Expected one statement in '$source'."))

  private def statementsFromPython(source: String): Seq[BeExpression] =
    ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toBeExpression.expression match {
      case BeStartProgram(Some(BeSequence(statements, _))) => statements
      case _ => Nil
    }

  /** The last statement of `prelude` and `source`: `source` read where the prelude's libraries and variables exist. */
  private def templateFromPython(source: String, prelude: String): BeBlockTemplate =
    BeBlockTemplate(statementsFromPython(prelude + source).lastOption
      .getOrElse(throw IllegalArgumentException(s"Expected a statement in '$source'.")))

  /** Turtle motion and pen commands, repetition and branching. */
  lazy val turtle: BeBlockLibrary = BeBlockLibrary(
    List("forward(100)", "backward(100)", "left(90)", "right(90)", "penup()", "pendown()",
      "for _ in range(4):\n    pass", "while True:\n    pass", "if True:\n    pass\nelse:\n    pass")
      .map(templateFromPython(_, "from turtle import *\n")))

  private val listPrelude = "from workbook_helper import *\nitems = [3, 1, 2]\n"

  /** Lists, text and maths, read through the ordinary pipeline. Printed values have editable inputs. */
  lazy val values: BeBlockLibrary = BeBlockLibrary(
    List("items = [3, 1, 2]", "for item in items:\n    print(item)", "items.append(5)", "print(len(items))",
      "items.insert(0, 5)", "items.pop(0)", "print(5 in items)", "print(index_of(items, 5))")
      .map(templateFromPython(_, listPrelude)) ++
      List("print(len(\"Hello\"))", "print(\"Hello\"[0])", "print(\"Hello\".upper())", "print(\"Hello\".lower())",
        "print(\" Hello \".strip())", "print(\"ll\" in \"Hello\")", "print(len(\"a,b\".split(\",\")))",
        "print(math.pi)", "print(math.floor(2.5 + 0.5))", "print(random.randint(1, 6))").map(templateFromPython(_, "import math\nimport random\n")))

  /** The block editor's default library: [[turtle]], then [[values]]. */
  lazy val standard: BeBlockLibrary = BeBlockLibrary(turtle.templates ++ values.templates)
}
