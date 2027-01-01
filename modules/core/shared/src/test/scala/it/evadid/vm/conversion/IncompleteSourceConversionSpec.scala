package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.vm.conversion.dependencies.{KnownDependencies}

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.state.*
import it.evadid.vm.state.ProgramFixtures.{drawing, javaMain}
import it.evadid.workbook.abstractions.InteractionFormat
import munit.FunSuite
import scala.util.control.NonFatal
import it.evadid.core.datastructures.language.AppLanguage
import scala.util.Try

/** Unfinished or unsupported source: its own language keeps the text for editing, every other
  * language rejects it with the same kind of diagnostic and the position of the first problem.
  * Conversion never throws, never changes the source and never silently drops code.
  */
class IncompleteSourceConversionSpec extends FunSuite {
  private val languages = Seq(Python, Java, SnapLanguage)

  private final case class Case(label: String, state: ProgrammingState, fragment: String, kind: Kind,
      line: Int, column: Int, message: String = "")

  /** Whether the code is unreadable or unsupported, whatever the reason. */
  private enum Kind { case Unreadable, Unsupported }

  private def kindOf(kind: DiagnosticKind): Option[Kind] = kind match {
    case DiagnosticKind.Unreadable => Some(Kind.Unreadable)
    case DiagnosticKind.Unsupported(_) => Some(Kind.Unsupported)
    case _ => None
  }

  private val unparsable = Kind.Unreadable
  private val unsupported = Kind.Unsupported

  private def text(state: ProgrammingState): String =
    if state.associatedLanguage == Python then state.toPythonCode else state.toJavaCode

  private val cases = Seq(
    Case("Python if without colon", ProgramFixtures.python("from turtle import *\n\nforward(10)\nif x > 3\n    forward(5)\nright(90)\n"),
      "if x > 3", unparsable, 4, 1, "must end with ':'"),
    Case("Python call without closing parenthesis", ProgramFixtures.python("from turtle import *\n\nforward(10)\nright(90\nforward(5)\n"), "right(90", unparsable, 4, 1),
    Case("Python half-typed expression", ProgramFixtures.python("from turtle import *\n\nx = 3 +\nforward(x)\n"), "x = 3 +", unparsable, 3, 1),
    Case("Python open string", ProgramFixtures.python("from turtle import *\n\nprint(\"hello)\nforward(3)\n"), "print(\"hello)", unparsable, 3, 1),
    Case("Python unfinished method body", ProgramFixtures.python("from turtle import *\n\nclass A:\n    def m(self):\n        forward(\nforward(1)\n"),
      "forward(", unparsable, 5, 9),
    Case("Python import", ProgramFixtures.python("from turtle import *\nforward(1)\nimport os\n"), "import os", unsupported, 2, 1),
    Case("Python try statement", ProgramFixtures.python("from turtle import *\n\ntry:\n    forward(1)\nexcept ValueError:\n    pass\n"), "try:", unsupported, 3, 1),
    Case("Python default parameter value", ProgramFixtures.python("from turtle import *\n\ndef side(length=10):\n    forward(length)\n\nside()\n"),
      "def side(", unsupported, 3, 1, "Default parameter values"),
    Case("Python turtle object", ProgramFixtures.python("import turtle\nt = turtle.Turtle()\nt.forward(10)\n"),
      "turtle.Turtle()", unsupported, 2, 5, "Turtle objects"),
    Case("Python range bound changed in its loop", ProgramFixtures.python("from turtle import *\n\nn = 3\nfor i in range(n):\n    n = n + 1\n    forward(10)\n"),
      "for i in range(", unsupported, 4, 1, "store the bound"),
    Case("Java missing semicolon", javaMain("        Turtle.forward(10)\n        Turtle.turnRight(90);"),
      "Turtle.forward(10)", unparsable, 3, 9),
    Case("Java half-typed expression", javaMain("        double x = 3 + ;"), "double x = 3 + ;", unparsable, 3, 9),
    Case("Java unfinished helper", ProgramFixtures.java(
      "class Main {\n    static void draw() {\n        Turtle.forward(\n    }\n    public static void main(String[] args) {\n        draw();\n    }\n}\n"),
      "Turtle.forward(", unparsable, 3, 9),
    Case("Java unclosed class", ProgramFixtures.java("class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n"),
      "Turtle.forward(10);", unparsable, 1, 1))

  private def error(result: PipelineResult[ProgrammingState]): Diagnostic = {
    assertEquals(result.toOption, None, "no partial program is produced")
    assert(result.losesFunctionality)
    val info = result.failure.getOrElse(fail("the failure is reported"))
    assert(!info.text.contains("requirement failed"), info.text)
    info
  }

  cases.foreach { example =>
    test(s"${example.label}: kept in its language, rejected with its position elsewhere") {
      val origin = example.state.associatedLanguage
      val before = ProgrammingState.serializer.serialize(example.state)
      languages.foreach { target =>
        val result = ProgrammingStateConverter.convertToLanguage(example.state, target)
        if target == origin then {
          assert(!result.losesFunctionality, s"$target: ${result.messages}")
          val kept = result.toOption.getOrElse(fail(s"$target keeps the source")).toString
          assert(kept.contains(example.fragment), s"$target dropped `${example.fragment}`:\n$kept")
        } else {
          val problem = error(result)
          val (line, column, _, _) = problem.range(text(example.state))
          assertEquals((kindOf(problem.kind), line, column), (Some(example.kind), example.line, example.column), s"$origin -> $target")
          assert(result.messages.head.english.contains(example.message), result.messages.head.english)
        }
      }
      assertEquals(ProgrammingState.serializer.serialize(example.state), before, "the source state is unchanged")
    }
  }

  test("malformed Snap XML is unparsable instead of an empty program") {
    val failure = intercept[ProgrammingConversionException](ProgrammingState.fromRaw(
      "<project><scenes><scene><stage><sprites><sprite><scripts><script><block s=\"forward\"><l>10</l>", SnapLanguage, KnownDependencies.libraries))
    assertEquals(failure.diagnostic.kind, DiagnosticKind.Unreadable)
    assert(failure.getMessage.contains("closing tag"), failure.getMessage)
  }

  test("positions refer to the student's text when a library class follows the program") {
    val java = (ProgramFixtures.python("from turtle import *\n\nforward(10)\nright(90)\n").toJavaCode + "\n\n" + (KnownDependencies.turtle.delivered(AppLanguage.Java).head.text))
      .replace("Turtle.forward(10);", "Turtle.forward(10)")
    assert(java.contains("class Turtle {"), java)
    val problem = error(ProgrammingStateConverter.convertToLanguage(ProgramFixtures.java(java), Python))
    assertEquals((kindOf(problem.kind), problem.startLine), (Some(unparsable), java.linesIterator.indexWhere(_.contains("Turtle.forward(10)")) + 1))
  }

  test("a function header without a body reads as an empty function, as students type it") {
    val state = ProgramFixtures.python("def draw(size):\n")
    languages.filterNot(_ == Python).foreach { target =>
      val result = ProgrammingStateConverter.convertToLanguage(state, target)
      assert(!result.losesFunctionality, s"$target: ${result.messages}")
    }
    assert(state.toJavaCode.contains("draw(double size)") || state.toJavaCode.contains("draw(Object size)"), state.toJavaCode)
  }

  test("conversion never throws, whatever is typed; Snap text must be a project to become a state") {
    val fragments = Seq("", " ", "(", ")", "{", "}", "def", "class", "class X", "for", "for i in", "while (", "\"", "'", "#", "//", "/*",
      "if:", "else", "return", "x =", "= 3", "forward(", "Turtle.", "public static void main(String[] args) {", "<project>", "<", "\t\tx")
    for fragment <- fragments; origin <- Seq[ProgrammingLanguage](Python, Java, SnapLanguage); target <- languages do {
      val state = if origin == SnapLanguage then Try(ProgrammingState.fromRaw(fragment, origin, KnownDependencies.libraries)).getOrElse(ProgrammingStateSnapStructured.empty)
      else ProgrammingState.fromRaw(fragment, origin, KnownDependencies.libraries)
      val result = try ProgrammingStateConverter.convertToLanguage(state, target) catch {
        case NonFatal(error) => fail(s"$origin `$fragment` -> $target threw $error")
      }
      assert(result.toOption.nonEmpty || result.losesFunctionality, s"$origin `$fragment` -> $target")
    }
  }

  test("running a program stops at unfinished code instead of skipping it, in Python and Java") {
    val python = ProgramFixtures.python("from turtle import *\n\nforward(10)\nright(90\nforward(5)\n")
    val javaState = javaMain("        Turtle.forward(10);\n        Turtle.forward(5)")
    Seq(python, ProgramFixtures.python("from turtle import *\nforward(10)\nimport os\nforward(5)\n")).foreach { state =>
      val info = state.toBeExpression.startupTurtleRun
      assertEquals(info.executedTurtleCommandsInOrder.flatMap(_.args), List(10.0), "commands before the problem are kept")
      assert(info.executionStatus.toString.contains("cannot run"), info.executionStatus.toString)
    }
    val info = javaState.toBeExpression.startupTurtleRun
    assertEquals(info.executedTurtleCommandsInOrder.flatMap(_.args), List(10.0))
    assert(info.executionStatus.toString.contains("cannot run"), info.executionStatus.toString)
  }

  test("every turtle import spelling is the library; an aliased import is reported, not skipped") {
    Seq("from turtle import *\nforward(10)\n", "import turtle\nturtle.forward(10)\n", "from turtle import forward\nforward(10)\n",
      "from turtle import *\nforward(10)\nimport turtle\n").foreach { source =>
      val state = ProgramFixtures.python(source)
      assertEquals(drawing(state).flatMap(_.args), List(10.0), source)
      assert(!ProgrammingStateConverter.convertToLanguage(state, Java).losesFunctionality, source)
    }
    val aliased = ProgramFixtures.python("import turtle as t\nt.forward(10)\n")
    assert(ProgrammingStateConverter.convertToLanguage(aliased, Java).losesFunctionality)
    assert(aliased.toBeExpression.startupTurtleRun.executionStatus.toString.contains("cannot run"))
  }

  test("empty Snap projects convert without treating block containers as commands") {
    val states = List[ProgrammingState](
      ProgrammingStateSnapStructured.empty,
      ProgrammingState.fromRaw("<project><blocks/><scripts/></project>", SnapLanguage, KnownDependencies.libraries),
      ProgrammingState.fromRaw("<project><blocks></blocks><scripts><script/></scripts></project>", SnapLanguage, KnownDependencies.libraries)
    )

    states.foreach { state =>
      assertEquals(drawing(state), Nil)
      assertEquals(drawing(state.toPythonState), Nil)
      assertEquals(drawing(state.toJavaState), Nil)
      assertEquals(state.toSnapStructured, state)
    }
  }

  test("unsupported Snap commands still fail conversion without changing their source") {
    val sources = List(
      """<project><scripts><script><block s="wait"><l>1</l></block></script></scripts></project>""",
      """<project><blocks><block s="wait"><l>1</l></block></blocks></project>""",
      """<project><blocks><custom-block s="unknown %n"><l>1</l></custom-block></blocks></project>"""
    )

    sources.foreach { xml =>
      val state = ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries)
      val fingerprint = InteractionFormat.referenceOf(InteractionFormat.ProgrammingExerciseFormat, state)
      intercept[IllegalArgumentException](state.toPythonState)
      intercept[IllegalArgumentException](state.toJavaState)
      assertEquals(state.toSnapXml, xml)
      assertEquals(InteractionFormat.referenceOf(InteractionFormat.ProgrammingExerciseFormat, state), fingerprint)
      assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state)), state)
    }
  }
}
