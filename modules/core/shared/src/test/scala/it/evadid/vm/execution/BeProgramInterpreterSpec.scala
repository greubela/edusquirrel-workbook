package it.evadid.vm.execution

import it.evadid.vm.code.defining.BeFunctionKind
import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.data.ListCommand

import it.evadid.vm.modules.BeModules
import munit.FunSuite
import it.evadid.vm.code.errors.BeExpressionUnsupported

class BeProgramInterpreterSpec extends FunSuite {
  private def java(body: String) = ProgramFixtures.java(s"public class Main {\n$body\n}")

  /** Helper methods called directly, with an empty startup. */
  private def withEmptyMain(methods: String) =
    java(methods + "\n    public static void main(String[] args) {\n    }").toBeExpression

  test("println preserves empty lines and escaped newlines through Python and never becomes a turtle command") {
    val program = java(
      """static void main(String[] args) {
        | System.out.println("first\nsecond");
        | System.out.println();
        | System.out.println("last");
        | Turtle.forward(20);
        |}""".stripMargin)
    val execution = program.toBeExpression.startupRun
    assert(execution.completed, execution.status.toString)
    assertEquals(execution.stdout, "first\nsecond\n\nlast\n")
    assertEquals(execution.moduleCommands(BeModules.Turtle).size, 1)
    val python = program.toPythonState
    assert(python.toPythonCode.contains("print("), python.toPythonCode)
    val converted = python.toBeExpression.startupRun
    assertEquals(converted.stdout, execution.stdout)
    assertEquals(converted.moduleCommands(BeModules.Turtle), execution.moduleCommands(BeModules.Turtle))
  }

  test("random numbers follow from the run's seed; `randint` draws each whole number of its range") {
    val program = ProgramFixtures.python("import random\nfor i in range(200):\n    print(random.randint(2, 4))\nprint(0 <= random.random() < 1)\n").toBeExpression.expression
    def drawn(seed: Option[Int]) = BeProgramInterpreter.run(program, randomSeed = seed).stdout.linesIterator.toVector
    assertEquals(drawn(None).init.toSet, Set("2", "3", "4"))
    assertEquals(drawn(None).last, "True")
    assertEquals(drawn(None), drawn(None))
    assertNotEquals(drawn(Some(7)), drawn(Some(8)))
  }

  test("a random number of an empty range or with a bound that is not whole is an error the program can catch, as in Python") {
    Seq("3, 1" -> "ValueError", "0, 5 / 2" -> "Exception").foreach { (bounds, error) =>
      val program = ProgramFixtures.python(s"import random\ntry:\n    print(random.randint($bounds))\nexcept $error:\n    print(\"refused\")\n").toBeExpression.startupRun
      assertEquals(program.stdout, "refused\n", s"$bounds: ${program.status}")
    }
  }

  test("a statement that only computes a built-in's value runs, and stops the run where computing it fails") {
    val unused = ProgramFixtures.python("abs(-3)\n'a'.upper()\n3 + 4\nprint(1)").toBeExpression.startupRun
    assertEquals(unused.stdout, "1\n", unused.status.toString)
    val failing = ProgramFixtures.python("print(1)\n1 // 0\nprint(2)").toBeExpression.startupRun
    assertEquals(failing.stdout, "1\n")
    assert(!failing.completed)
  }

  test("system functions bind to a static module and preserve stdout/stderr separately") {
    val source = java(
      """static void main(String[] args) {
        | System.out.println("out");
        | System.err.println("error");
        | System.err.println();
        |}""".stripMargin)
    val expression = source.toBeExpression
    val calls = expression.expression.moduleCalls(BeModules.System)
    assertEquals(calls.map(_.signature.universalName).toList,
      List("printToOut", "printToErr", "printToErr"))
    assert(calls.forall(_.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]))
    assertEquals(expression.startupRun.stdout, "out\n")
    assertEquals(expression.startupRun.stderr, "error\n\n")
    assertEquals(expression.startupTurtleRun.completedCommands, Nil)
    val python = source.toPythonCode
    assert(python.startsWith("import sys\n"), python)
    assert(python.contains("print(\"error\", file=sys.stderr)") && python.contains("print(file=sys.stderr)"), python)
    val back = source.toPythonState.toBeExpression.startupRun
    assertEquals(back.stdout, expression.startupRun.stdout)
    assertEquals(back.stderr, expression.startupRun.stderr)
  }

  test("Python keyword arguments: print(..., file=sys.stderr) is the error stream, other keywords stay placeholders") {
    val written = ProgramFixtures.python("import sys\nprint(\"a\", 1, file=sys.stderr)\nprint(\"b\")\nprint(\"c\", sep=\"\")\n")
    val expression = written.toBeExpression
    assertEquals(expression.startupRun.stderr, "a 1\n")
    assertEquals(expression.startupRun.stdout, "b\n")
    val unsupported = expression.expression.subtree.collect { case value: BeExpressionUnsupported => value }
    assertEquals(unsupported.size, 1, expression.expression.toString)
    val java = ProgramFixtures.python("import sys\nprint(\"a\", file=sys.stderr)\n").toJavaCode
    assert(java.contains("System.err.println(\"a\");"), java)
    intercept[IllegalArgumentException](written.toJavaState)
  }

  private def numbers(values: Int*) = ProgramValue.NumberList(values)

  private def number(value: Double) = ProgramValue.Number(value)

  private val swap = java(
    """    static void tausche(java.util.List<Integer> liste, int i, int j) {
      |        int merke = liste.get(i);
      |        liste.set(i, liste.get(j));
      |        liste.set(j, merke);
      |    }
      |    public static void main(String[] args) {
      |        java.util.List<Integer> liste = new java.util.ArrayList<>(java.util.List.of(9, 3, 7));
      |        tausche(liste, 0, 2);
      |    }""".stripMargin)

  test("a called function's list operations are recorded like turtle commands, with the list afterwards") {
    val run = swap.toBeExpression.staticRun(ProgramEntry.Call(FunctionReference("tausche"), Seq(numbers(4, 8, 15), number(0), number(2))))
    assertEquals(run.status, ExecutionOutcome.Completed)
    assertEquals(run.listCommands, List(ListCommand.Get(0, 4), ListCommand.Get(2, 15), ListCommand.Set(0, 15), ListCommand.Set(2, 4)))
    assertEquals(run.argumentLists, Vector(Vector(15.0, 8.0, 4.0)))
    assertEquals(run.moduleCommands(BeModules.Turtle), Nil)
  }

  test("the startup run records no list operations: only a called function's list is observed") {
    val run = swap.toBeExpression.startupRun
    assert(run.completed, run.status.toString)
    assertEquals((run.listCommands, run.argumentLists), (Nil, Vector.empty))
  }

  test("list operations print in each language and run again after a round trip through Python") {
    val python = swap.toPythonCode
    assert(python.contains("liste[i] = liste[j]"), python)
    val again = ProgramFixtures.python(python).toBeExpression.staticRun(ProgramEntry.Call(FunctionReference("tausche"), Seq(numbers(1, 2, 3), number(0), number(2))))
    assertEquals(again.argumentLists, Vector(Vector(3.0, 2.0, 1.0)))
  }

  test("functions return values, recurse and short-circuit conditions") {
    val program = withEmptyMain(
      """    static int fakultaet(int n) {
        |        if (n <= 1) {
        |            return 1;
        |        }
        |        return n * fakultaet(n - 1);
        |    }
        |    static boolean sicher(java.util.List<Integer> liste, int position) {
        |        return position < liste.size() && liste.get(position) > 0;
        |    }""".stripMargin)
    assertEquals(program.staticRun(ProgramEntry.Call(FunctionReference("fakultaet"), Seq(number(5)))).returnValue, Some(120.0))
    val guarded = program.staticRun(ProgramEntry.Call(FunctionReference("sicher"), Seq(numbers(3), number(4))))
    assertEquals((guarded.status, guarded.returnValue), (ExecutionOutcome.Completed, Some(0.0)))
    assertEquals(guarded.listCommands, List(ListCommand.Length(1)), "the right operand is not evaluated")
  }

  test("for loops ascend and run zero times when the start is beyond the end, as in Java and Python") {
    val program = withEmptyMain(
      """    static void markiere(java.util.List<Integer> liste) {
        |        for (int i = 0; i < liste.size() - 1; i++) {
        |            liste.set(i, 0);
        |        }
        |    }""".stripMargin)
    val single = program.staticRun(ProgramEntry.Call(FunctionReference("markiere"), Seq(numbers(7))))
    assertEquals((single.status, single.argumentLists, single.listCommands), (ExecutionOutcome.Completed, Vector(Vector(7.0)), List(ListCommand.Length(1))))
  }

  test("runtime problems and endless loops end with an explanatory status instead of an exception") {
    val program = withEmptyMain(
      """    static void weit(java.util.List<Integer> liste) {
        |        liste.get(liste.size());
        |    }
        |    static void endlos(java.util.List<Integer> liste) {
        |        while (true) {
        |            liste.size();
        |        }
        |    }""".stripMargin)
    assert(program.staticRun(ProgramEntry.Call(FunctionReference("weit"), Seq(numbers(1)))).status.toString.contains("no item at position 1"))
    assertEquals(program.staticRun(ProgramEntry.Call(FunctionReference("endlos"), Seq(numbers(1))), limits = ExecutionLimits(maxLoopIterations = 50)).status,
      ExecutionOutcome.LimitExceeded)
    assert(program.staticRun(ProgramEntry.Call(FunctionReference("fehlt"))).status.toString.contains("does not define fehlt"))
  }

  private val arithmetic = ProgramFixtures.python(
    """def rechne(a, b):
      |    return a % b + (a // b) * 10 - (-b)
      |def zaehle(liste: list[int], n):
      |    k = 0
      |    while k < n:
      |        k += 1
      |        liste[0] = k
      |    return k
      |def teile(a):
      |    return 10 / a
      |""".stripMargin).toBeExpression

  test("operators follow Python semantics for remainder and floor division; while loops repeat until false") {
    assertEquals(arithmetic.staticRun(ProgramEntry.Call(FunctionReference("rechne"), Seq(number(7), number(2)))).returnValue, Some(1.0 + 30.0 + 2.0))
    assertEquals(arithmetic.staticRun(ProgramEntry.Call(FunctionReference("rechne"), Seq(number(-7), number(2)))).returnValue, Some(1.0 - 40.0 + 2.0))
    val counted = arithmetic.staticRun(ProgramEntry.Call(FunctionReference("zaehle"), Seq(numbers(0), number(3))))
    assertEquals((counted.returnValue, counted.argumentLists), (Some(3.0), Vector(Vector(3.0))))
  }

  test("invalid calls and values fail with an explanation instead of an exception") {
    def status(entry: ProgramEntry) = arithmetic.staticRun(entry).status.toString

    assert(status(ProgramEntry.Call(FunctionReference("rechne"), Seq(number(1)))).contains("expects 2 values"))
    assert(status(ProgramEntry.Call(FunctionReference("teile"), Seq(number(0)))).contains("Division by zero"))
  }

  test("step, call-depth and list-operation limits end execution and keep the recorded commands") {
    val recursion = withEmptyMain(
      """    static void tief(java.util.List<Integer> liste, int n) {
        |        liste.size();
        |        tief(liste, n + 1);
        |    }""".stripMargin)
    val deep = recursion.staticRun(ProgramEntry.Call(FunctionReference("tief"), Seq(numbers(1), number(0))), limits = ExecutionLimits(maxCallDepth = 5))
    assertEquals((deep.status, deep.listCommands.size), (ExecutionOutcome.LimitExceeded, 5))
    val bounded = arithmetic.staticRun(ProgramEntry.Call(FunctionReference("zaehle"), Seq(numbers(0), number(100))), ExecutionLimits(maxDataCommands = 4))
    assertEquals((bounded.status, bounded.listCommands.size), (ExecutionOutcome.LimitExceeded, 4))
    val steps = arithmetic.staticRun(ProgramEntry.Call(FunctionReference("zaehle"), Seq(numbers(0), number(100))), ExecutionLimits(maxSteps = 20))
    assertEquals(steps.status, ExecutionOutcome.LimitExceeded)
    intercept[IllegalArgumentException](steps.completedModuleCommands(BeModules.Turtle))
  }

  test("cancellation stops a run") {
    val cancelled = BeProgramInterpreter.run(swap.toBeExpression.expression, isCancelled = () => true)
    assertEquals(cancelled.status, ExecutionOutcome.Cancelled)
  }

  test("recursive calls keep their caller's locals, while functions still update module variables") {
    val program = ProgramFixtures.python(
      """zaehler = 0
        |def zaehle():
        |    global zaehler
        |    zaehler = zaehler + 1
        |def tiefe(liste: list[int], n):
        |    for i in range(3):
        |        if n > 0:
        |            tiefe(liste, n - 1)
        |        liste[0] = i
        |    return n
        |zaehle()
        |zaehle()
        |print(zaehler)
        |""".stripMargin).toBeExpression
    assertEquals(program.startupRun.stdout, "2\n")
    val nested = program.staticRun(ProgramEntry.Call(FunctionReference("tiefe"), Seq(numbers(0, 0), number(2))))
    // Every level runs its own loop to the end: 3 + 3·3 + 3·3·3 assignments, the last one from the outermost loop.
    assertEquals((nested.status, nested.returnValue), (ExecutionOutcome.Completed, Some(2.0)))
    assertEquals(nested.listCommands.count(_.isInstanceOf[ListCommand.Set]), 39)
    assertEquals(nested.argumentLists, Vector(Vector(2.0, 0.0)))
  }

  private def python(source: String) = ProgramFixtures.python(source).toBeExpression.startupRun

  test("bitwise operators compute on whole numbers like Python's integers") {
    val run = python("a = 12\nb = 10\nn = -7\nprint(a & b)\nprint(a | b)\nprint(a ^ b)\nprint(~a)\nprint(a << 3)\nprint(n >> 1)\n" +
      "print(n & 255)\nprint(1 << 52)\nprint(n >> 80)\nx = 6\nx |= 1\nx &= 3\nprint(x)\n")
    assert(run.completed, run.status.toString)
    assertEquals(run.stdout, "8\n14\n6\n-13\n96\n-4\n249\n4503599627370496\n-1\n3\n")
  }

  test("bitwise operators stop the run on fractions, negative shift counts and results the shared numbers cannot hold") {
    Seq("x = 2.5\nprint(x | 1)\n" -> "whole numbers", "s = -1\nprint(1 << s)\n" -> "negative count", "s = 60\nprint(1 << s)\n" -> "too large")
      .foreach { (source, message) =>
        val run = python(source)
        assert(!run.completed && run.status.toString.contains(message), s"$source: ${run.status}")
      }
  }
}
