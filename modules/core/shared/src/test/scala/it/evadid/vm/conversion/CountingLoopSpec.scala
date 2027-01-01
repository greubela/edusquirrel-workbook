package it.evadid.vm.conversion

import it.evadid.vm.state.ProgramFixtures.{drawing, javaMain, python}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeRepeatNr, BeWhile}
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.types.BeDataValueLiteral
import it.evadid.vm.state.*
import munit.FunSuite

/** Counting loops become the most specific shared loop: a fixed repetition when the counter is never
  * read and the bounds are literals, a counting `for` for steps of ±1, and a while loop otherwise.
  */
class CountingLoopSpec extends FunSuite {
  private enum Loop {
    case Repeat(times: Int)
    case RepeatComputed(amount: String)
    case For(variable: String, start: String, end: String)
    case While
  }

  private def literal(expression: BeExpression): String = expression match {
    case BeUseValue(BeDataValueLiteral(raw), _) => raw
    case other => other.toString
  }

  private def loops(state: ProgrammingState): Vector[Loop] = state.toBeExpression.expression.subtree.collect {
    case loop: BeRepeatNr => loop.fixedAmount.fold(Loop.RepeatComputed(loop.amount.toString))(Loop.Repeat(_))
    case loop: BeFor => Loop.For(loop.variable.name.universalInterpretation(), literal(loop.start), literal(loop.end))
    case _: BeWhile => Loop.While
  }

  private def distances(state: ProgrammingState): Seq[Double] =
    drawing(state).flatMap(_.args)

  test("Python counting loops whose counter is never read are fixed repetitions") {
    Seq("range(4)", "range(0, 4)", "range(1, 5)", "range(0, 8, 2)", "range(4, 0, -1)", "range(7, -1, -2)").foreach { range =>
      val state = python(s"from turtle import *\n\nfor _ in $range:\n    forward(10)\n")
      assertEquals(loops(state), Vector(Loop.Repeat(4)), range)
      assertEquals(distances(state), Seq.fill(4)(10.0), range)
    }
    assertEquals(loops(python("from turtle import *\n\nfor i in range(3):\n    forward(10)\n")), Vector(Loop.Repeat(3)), "an unread named counter")
  }

  test("Java counting for loops whose counter is not used in the body are fixed repetitions") {
    Seq("int i = 0; i < 4; i++", "int i = 0; i < 4; ++i", "int i = 1; i <= 4; i++", "int i = 4; i > 0; i--",
      "int i = 4; i >= 1; i -= 1", "int i = 0; i < 8; i += 2", "int i = 0; i < 4; i = i + 1").foreach { header =>
      val state = javaMain(s"for ($header) {\n    Turtle.forward(10);\n}")
      assertEquals(loops(state), Vector(Loop.Repeat(4)), header)
      assertEquals(distances(state), Seq.fill(4)(10.0), header)
    }
  }

  test("counting loops that read their counter are counting for loops, also counting down") {
    val up = python("from turtle import *\n\nfor i in range(1, 4):\n    forward(i)\n")
    assertEquals(loops(up), Vector(Loop.For("i", "1", "3")))
    assertEquals(distances(up), Seq(1.0, 2.0, 3.0))
    val down = python("from turtle import *\n\nfor i in range(3, 0, -1):\n    forward(i)\n")
    assertEquals(loops(down), Vector(Loop.For("i", "3", "1")))
    assertEquals(distances(down), Seq(3.0, 2.0, 1.0))
    assert(down.toPythonCode.contains("for i in range(3, 0, -1):"), down.toPythonCode)
    // A script's counter is the program's variable (a static field in Java), counted with a loop counter of its own.
    assert("""for \(int (\w+) = 3; \1 >= 1; \1 = \1 - 1\) \{""".r.findFirstIn(down.toJavaCode).nonEmpty, down.toJavaCode)
    val javaDown = javaMain("for (int i = 3; i > 0; i--) {\n    Turtle.forward(i);\n}")
    assertEquals(loops(javaDown), Vector(Loop.For("i", "3", "1")))
    assertEquals(distances(javaDown), Seq(3.0, 2.0, 1.0))
  }

  test("a Python counter read after its loop keeps the counting loop") {
    val state = python("from turtle import *\n\nfor i in range(3):\n    forward(1)\nforward(i)\n")
    assertEquals(loops(state), Vector(Loop.For("i", "0", "2")))
    assertEquals(distances(state), Seq(1.0, 1.0, 1.0, 2.0))
  }

  test("a Python counter read only in another loop counting with it leaves this loop a repetition") {
    val state = python("from turtle import *\n\nfor i in range(1, 3):\n    forward(i)\nfor i in range(4):\n    left(90)\n")
    assertEquals(loops(state), Vector(Loop.For("i", "1", "2"), Loop.Repeat(4)))
    assertEquals(distances(state), Seq(1.0, 2.0, 90.0, 90.0, 90.0, 90.0))
  }

  test("counts from computed bounds are repetitions too, and a zero count repeats nothing") {
    Seq(python("from turtle import *\n\nn = 3\nfor _ in range(n):\n    forward(1)\n"),
      javaMain("double n = 3;\nfor (int i = 0; i < n; i++) {\n    Turtle.forward(1);\n}")).foreach { state =>
      assert(loops(state).forall(_.isInstanceOf[Loop.RepeatComputed]), loops(state).toString)
      assertEquals(distances(state), Seq(1.0, 1.0, 1.0))
    }
    assertEquals(distances(python("from turtle import *\n\nn = 0\nfor _ in range(n):\n    forward(1)\n")), Nil)
    assertEquals(distances(python("from turtle import *\n\nn = 0\nfor i in range(n):\n    forward(i)\n")), Nil, "an observed counter keeps the counting loop")
  }

  test("empty literal ranges do not count down like Snap's for") {
    val state = python("from turtle import *\n\nfor i in range(5, 2):\n    forward(i)\n")
    assertEquals(loops(state), Vector(Loop.Repeat(0)))
    assertEquals(distances(state), Nil)
  }

  test("other steps and loops that change their bound become an initialisation and a while loop") {
    val stepped = python("from turtle import *\n\nfor i in range(10, 0, -3):\n    forward(i)\n")
    assertEquals(loops(stepped), Vector(Loop.While))
    assert(stepped.toBeExpression.expression.toString.contains("BeAssignVariable"), "the counter is initialised before the loop")
    assertEquals(distances(stepped), Seq(10.0, 7.0, 4.0, 1.0))
    val doubling = javaMain("for (int i = 1; i < 100; i = i * 2) {\n    Turtle.forward(i);\n}")
    assertEquals(loops(doubling), Vector(Loop.While))
    assertEquals(distances(doubling), Seq(1.0, 2.0, 4.0, 8.0, 16.0, 32.0, 64.0))
    val shrinking = javaMain("int n = 6;\nfor (int i = 0; i < n; i++) {\n    n = n - 1;\n    Turtle.forward(1);\n}")
    assertEquals(loops(shrinking), Vector(Loop.While))
    assertEquals(distances(shrinking), Seq(1.0, 1.0, 1.0))
    // A loop that counts with a variable of its own counts, however it is written (WhileToCountingFor).
    val noCondition = javaMain("int i = 0;\nfor (; i < 2; ) {\n    Turtle.forward(5);\n    i++;\n}")
    assertEquals(loops(noCondition), Vector(Loop.Repeat(2)))
    assertEquals(distances(noCondition), Seq(5.0, 5.0))
  }

  test("a loop whose body sets its counter runs as often in Java, counted with a counter of its own") {
    val nested = python("def f(n: int):\n    for i in range(1, n):\n        for i in range(1, n):\n            print(\"x\")\n").toJavaCode
    assert(nested.contains("for (int i2 = 1; i2 < n; i2 = i2 + 1) {\n            int i = i2;\n            for (int i3 = 1; i3 < n; i3 = i3 + 1) {\n                i = i3;"), nested)
    val snap = ProgrammingState.fromRaw(
      """<project><scenes select="1"><scene><blocks><block-definition s="draw %n" type="command" category="other"><inputs><input type="%n" name="n">n</input></inputs><scripts><script><block s="doFor"><l>i</l><l>1</l><block var="n"/><script><block s="doSetVar"><l>i</l><l>1</l></block><block s="forward"><block var="i"/></block></script></block></script></scripts></block-definition></blocks><stage><sprites select="1"><sprite><scripts><script><block s="receiveGo"></block><custom-block s="draw %n"><l>3</l></custom-block></script></scripts></sprite></sprites></stage></scene></scenes></project>""",
      SnapLanguage, Set(it.evadid.vm.conversion.dependencies.KnownDependencies.turtle))
    val java = snap.toJavaCode
    assert("""for \((int|double) i2 = 1; i2 <= n; i2 = i2 \+ 1\) \{\s+(int|double) i = i2;\s+i = 1;""".r.findFirstIn(java).nonEmpty, java)
    assertEquals(distances(ProgramFixtures.java(java)), Seq(1.0, 1.0, 1.0))
  }

  test("two Java loops may declare the same counter") {
    val state = javaMain("for (int i = 1; i < 9; i *= 2) {\n    Turtle.forward(i);\n}\nfor (int i = 2; i < 9; i *= 2) {\n    Turtle.forward(i);\n}")
    assertEquals(distances(state), Seq(1.0, 2.0, 4.0, 8.0, 2.0, 4.0, 8.0))
  }

  test("a loop that assigns its own Python counter is reported as unsupported rather than changed") {
    val result = ProgrammingStateConverter.convertToLanguage(python("from turtle import *\n\nfor i in range(4):\n    i = i + 1\n    forward(i)\n"), Java)
    assert(result.losesFunctionality, result.messages.toString)
  }

  test("one-way counting loops keep their direction in every language, also with computed bounds") {
    val up = python("from turtle import *\n\nn = 0\nfor i in range(n):\n    forward(i)\nfor i in range(1, n + 3):\n    forward(i)\n")
    val down = python("from turtle import *\n\nn = 2\nfor i in range(n, 0, -1):\n    forward(i)\nfor i in range(n, 5, -1):\n    forward(9)\n")
    for (state, expected) <- Seq(up -> Seq(1.0, 2.0), down -> Seq(2.0, 1.0)); target <- Seq(Python, Java, SnapLanguage) do {
      val converted = ProgrammingStateConverter.convertToLanguage(state, target).toOption.getOrElse(fail(s"$target: ${ProgrammingStateConverter.convertToLanguage(state, target).messages}"))
      assertEquals(distances(converted), expected, s"$target\n$converted")
    }
    assert("""for \(int (\w+) = n; \1 >= 1; \1 = \1 - 1\) \{""".r.findFirstIn(down.toJavaCode).nonEmpty, down.toJavaCode)
    assert(up.toSnapXml.contains("""<block s="doIf"><block s="reportVariadicLessThanOrEquals">"""), "Snap guards a one-way loop")
  }

  test("a while loop counting with its own variable becomes a counting loop in every language") {
    val up = python("from turtle import *\n\ndef draw():\n    i = 0\n    while i < 3:\n        forward(i)\n        i = i + 1\n\ndraw()\n")
    assertEquals(loops(up), Vector(Loop.For("i", "0", "2")))
    assertEquals(distances(up), Seq(0.0, 1.0, 2.0))
    assert(up.toBeExpression.toPythonCode.contains("for i in range(3):"), up.toBeExpression.toPythonCode)
    val down = python("from turtle import *\n\nk = 5\nwhile k >= 1:\n    forward(1)\n    k = k - 2\n")
    assertEquals(loops(down), Vector(Loop.Repeat(3)), "literal bounds and an unread counter are a fixed repetition")
    val java = javaMain("int j = 3;\nwhile (j > 0) {\n    Turtle.forward(j);\n    j--;\n}")
    assertEquals(loops(java), Vector(Loop.For("j", "3", "1")))
    assertEquals(distances(java), Seq(3.0, 2.0, 1.0))
  }

  test("a counter used outside its while loop, global, or assigned in the body keeps the while loop") {
    Seq(
      "from turtle import *\ni = 0\nwhile i < 3:\n    forward(1)\n    i = i + 1\nforward(i)\n",
      "from turtle import *\ni = 0\ndef f():\n    global i\n    i = 0\n    while i < 3:\n        forward(1)\n        i = i + 1\n\nf()\n",
      "from turtle import *\ni = 0\nwhile i < 3:\n    i = i + 0\n    forward(1)\n    i = i + 1\n",
      "n = 3\ni = 0\nwhile i < n:\n    n = n - 1\n    i = i + 1\n"
    ).foreach(source => assert(loops(python(source)).contains(Loop.While), source))
  }
}

