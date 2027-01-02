package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeTry
import it.evadid.vm.code.others.BeThrow
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, UnsupportedReason}
import it.evadid.vm.execution.{BeProgramInterpreter, ExecutionLimits, ExecutionOutcome, ProgramExecution}
import it.evadid.vm.modules.ErrorFunctionality
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.vm.naming.ErrorKind
import munit.FunSuite

/** Throwing and catching errors in the shared tree, Java, Python and the shared runtime. */
class ErrorsSpec extends FunSuite {
  private def tree(source: String, language: ProgrammingLanguage): BeExpression =
    ProgrammingState.fromRaw(source, language).toBeExpression.expression

  private def written(source: String, from: ProgrammingLanguage, to: ProgrammingLanguage): String =
    ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw(source, from), to).toOption match {
      case Some(state: ProgrammingStateTextBased) => state.modules.map(_.text).mkString("\n")
      case other => fail(s"$other\n$source")
    }

  /** Why `source` cannot be written in `to`. */
  private def reasons(source: String, from: ProgrammingLanguage, to: ProgrammingLanguage): Seq[UnsupportedReason] =
    rejected(source, from, to).map(_._1)

  /** The same, each with the line it names. */
  private def rejected(source: String, from: ProgrammingLanguage, to: ProgrammingLanguage): Seq[(UnsupportedReason, Option[Int])] =
    ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw(source, from), to).messages.collect {
      case Diagnostic(DiagnosticKind.Unsupported(reason), _, _, location, _) => reason -> location.map(_.span.startLine)
    }

  /** What writing `source` in `to` changes that a reader of it should know. */
  private def reported(source: String, from: ProgrammingLanguage, to: ProgrammingLanguage): Seq[MessageText] = {
    val state = ProgrammingState.fromRaw(source, from)
    ProgrammingStateConverter.consequence(state, ProgrammingStateConverter.convertToLanguage(state, to)) match {
      case Consequence.Changes(changes) => changes.map(_.diagnostic.message)
      case _ => Nil
    }
  }

  private def assertHas(code: String, parts: String*): Unit = parts.foreach(part => assert(code.contains(part), s"$part\n$code"))

  private def run(source: String, language: ProgrammingLanguage = Python, limits: ExecutionLimits = ExecutionLimits()): ProgramExecution =
    BeProgramInterpreter.run(tree(source, language), limits = limits)

  private val java =
    """class Main {
      |  static int checked(int value) {
      |    if (value < 0) {
      |      throw new IllegalArgumentException("negative: " + value);
      |    }
      |    return value;
      |  }
      |  public static void main(String[] args) {
      |    try {
      |      System.out.println(checked(3));
      |      System.out.println(checked(-1));
      |    } catch (IllegalArgumentException e) {
      |      System.out.println(e.getMessage());
      |    } catch (RuntimeException e) {
      |      throw e;
      |    }
      |  }
      |}""".stripMargin

  private val python =
    """def checked(value: int) -> int:
      |    if value < 0:
      |        raise ValueError("negative: " + str(value))
      |    return value
      |
      |
      |try:
      |    print(checked(3))
      |    print(checked(-1))
      |except ValueError as e:
      |    print(str(e))
      |except Exception as e:
      |    raise e
      |""".stripMargin

  test("an error names its kind, whatever a language calls it") {
    Seq(tree(java, Java), tree(python, Python)).foreach { program =>
      val attempt = program.subtree.collectFirst { case attempt: BeTry => attempt }.getOrElse(fail(program.toString))
      assertEquals(attempt.handlers.flatMap(handler => ErrorKind.named(handler.caught.name)), List(ErrorKind.InvalidArgument, ErrorKind.General))
      assertEquals(program.subtree.collect { case BeThrow(error) => ErrorFunctionality.kindOf(error) }.toList, List(Some(ErrorKind.InvalidArgument), Some(ErrorKind.General)))
      assertEquals(JsonText.read[BeExpression](JsonText.write(program)), program)
    }
  }

  test("Java and Python write each other's errors, and say nothing where the kind stays") {
    assertHas(written(java, Java, Python), "raise ValueError(\"negative: \" + str(value))", "try:", "except ValueError as e:\n", "print(str(e))",
      "except Exception as e:\n", "raise e")
    assertHas(written(python, Python, Java), "throw new IllegalArgumentException(\"negative: \" + value);", "} catch (IllegalArgumentException e) {",
      "System.out.println(e.getMessage());", "} catch (RuntimeException e) {", "throw e;")
    assertEquals(reported(java, Java, Python).toList, Nil)
    assertEquals(written(written(java, Java, Python), Python, Java), written(python, Python, Java))
  }

  test("a handler without a variable gets an unused one in Java") {
    assertHas(written("def f():\n    try:\n        print(1)\n    except KeyError:\n        print(2)\n", Python, Java), "} catch (RuntimeException e) {")
    assertHas(written("def f():\n    e = 1\n    try:\n        print(1)\n    except ValueError:\n        print(e)\n", Python, Java), "} catch (IllegalArgumentException e2) {")
  }

  test("a language's other error classes read as the closest kind, which is reported") {
    val source = "def f():\n    raise TypeError(\"x\")\n"
    assertHas(written(source, Python, Java), "throw new RuntimeException(\"x\");")
    assertEquals(reported(source, Python, Java).toList, List(Messages("ErrorClassRead", Messages.code("TypeError"), Messages.code("Exception"))))
    assertHas(written("static void f() throws java.io.IOException { throw new ArrayIndexOutOfBoundsException(\"x\"); }", Java, Python), "raise IndexError(\"x\")")
  }

  test("a kind without a class in the other language is written as the next broader one, which is reported") {
    val source = "void f() { try { System.out.println(1); } catch (NumberFormatException e) { throw new NullPointerException(\"x\"); } }"
    assertHas(written(source, Java, Python), "except ValueError as e:", "raise Exception(\"x\")")
    assertEquals(reported(source, Java, Python).toList, List(
      Messages("ErrorKindCaught", Messages.code("NumberFormatException"), Messages.code("Python"), Messages.code("ValueError")),
      Messages("ErrorKindThrown", Messages.code("NullPointerException"), Messages.code("Python"), Messages.code("Exception"))))
    assertEquals(reasons("try { int y = 2; } catch (NumberFormatException e) { } catch (IllegalArgumentException e) { }", Java, Python).toList,
      List(UnsupportedReason.CoveredHandlerIn("IllegalArgumentException", "NumberFormatException", "Python", "ValueError")))
  }

  test("an error shown as text is its message, which Java says otherwise") {
    val source = "void f() { try { System.out.println(1); } catch (RuntimeException e) { System.out.println(\"Oh: \" + e); } }"
    assertHas(written(source, Java, Python), "print(\"Oh: \" + str(e))")
    assertEquals(reported(source, Java, Python).toList, List(Messages("Pattern-java-error-shown-by-message")))
    assertHas(written("def f():\n    try:\n        print(1)\n    except Exception as e:\n        print(\"Oh\", e)\n        raise ValueError(e)\n", Python, Java),
      "System.out.println(\"Oh\" + \" \" + e.getMessage());", "throw new IllegalArgumentException(e.getMessage());")
    assertHas(written("def f():\n    errors = []\n    try:\n        print(1)\n    except ValueError as e:\n        errors.append(e)\n", Python, Java), "errors.add(e);")
  }

  test("what has no shared form is unsupported, with the reason and its line") {
    Seq(
      "try:\n    x = 1\nexcept:\n    x = 2\n" -> UnsupportedReason.CatchWithoutClass,
      "try:\n    x = 1\nexcept (ValueError, KeyError):\n    x = 2\n" -> UnsupportedReason.MultiCatch,
      "try:\n    x = 1\nfinally:\n    x = 2\n" -> UnsupportedReason.Construct("finally"),
      "raise 3\n" -> UnsupportedReason.ThrownValue,
      "class Own(ValueError):\n    pass\n" -> UnsupportedReason.OwnErrorClass,
      "x = 0\ntry:\n    x = 1\nexcept Exception:\n    x = 2\nexcept ValueError:\n    x = 3\n" -> UnsupportedReason.CoveredHandler("ValueError", "Exception"),
      "try:\n    x = 1\nexcept TypeError:\n    x = 2\nexcept Exception:\n    x = 3\n" -> UnsupportedReason.RepeatedHandler("Exception"),
      "e = 1\ntry:\n    x = 1\nexcept Exception as e:\n    x = 2\n" -> UnsupportedReason.HandlerVariableTaken("e")
    ).foreach { (source, expected) =>
      val line = source.linesIterator.indexWhere(line => Seq("try", "raise", "class").exists(line.startsWith)) + 1
      assertEquals(rejected(source, Python, Java).toList, List(expected -> Some(line)), source)
    }
    assertEquals(reasons(python, Python, ArduinoC).toList, List(UnsupportedReason.NoForm("throw", ArduinoC.name)))
  }

  test("a variable made in a block and needed after it is declared before the block in Java, if every way sets it") {
    val chosen = written("def f(c: bool) -> int:\n    if c:\n        x = 1\n    elif not c:\n        x = 2\n    else:\n        raise ValueError(\"no\")\n    return x\n", Python, Java)
    assertHas(chosen, "int x;\n        if (c) {\n            x = 1;")
    val caught = written("def f():\n    try:\n        x = int(\"1\")\n    except ValueError:\n        x = 0\n    print(x)\n", Python, Java)
    assertHas(caught, "int x;\n        try {\n            x = ")
    assertHas(written(chosen, Java, Python), "x: int\n    if c:\n        x = 1")
    Seq("def f(c: bool):\n    if c:\n        x = 1\n    print(x)\n", "def f():\n    try:\n        x = int(\"1\")\n    except ValueError:\n        print(0)\n    print(x)\n",
      "def f(c: bool):\n    while c:\n        x = 1\n    print(x)\n",
      "def f():\n    try:\n        x = 5\n        print(1 // 0)\n    except ZeroDivisionError:\n        print(x)\n",
      "def f():\n    for i in range(1, 5):\n        if i > 1:\n            print(x)\n        x = i\n").foreach(source =>
      assertEquals(reasons(source, Python, Java).toList, List(UnsupportedReason.VariableOfBlock("x", Java.name)), source))
    val apart = written("def f(c: bool):\n    if c:\n        x = 1\n        print(x)\n    while c:\n        x = 2\n        print(x)\n    x = 3\n    print(x)\n", Python, Java)
    assertHas(apart, "int x = 1;", "int x = 2;", "int x = 3;")
    val twice = written("def f(c: bool):\n    if c:\n        x = 1\n        print(x)\n    if c:\n        x = 2\n    else:\n        x = 3\n    print(x)\n", Python, Java)
    assertHas(twice, "int x = 1;", "int x;\n        if (c) {\n            x = 2;")
  }

  test("a loop's variable is known in its block in Java") {
    assertHas(written("def f(xs: list[int]):\n    for x in xs:\n        if x < 0:\n            x = 0\n        print(x)\n", Python, Java),
      "for (int x : xs) {\n            if (x < 0) {\n                x = 0;")
    assertHas(written("def f(xs: list[str]):\n    for e in xs:\n        try:\n            print(int(e))\n        except ValueError:\n            print(\"bad \" + e)\n", Python, Java),
      "} catch (IllegalArgumentException e2) {", "println(\"bad \" + e);")
  }

  test("what a Python try assigns counts like in any other block") {
    def inTry(first: String, statement: String) = s"$first\n\ndef f():\n    try:\n        $statement\n    except ValueError as e:\n        print(1)\n\nf()\nprint(x)\n"
    assertEquals(reasons(inTry("x = 1", "x = 5"), Python, Java).toList, List(UnsupportedReason.HiddenModuleVariable("f", "x")))
    assertEquals(run(inTry("x = 1", "global x\n        x = 5")).stdout, "5\n")
    assertEquals(reasons("e = 1\ndef f():\n    try:\n        print(1)\n    except ValueError as error:\n        print(2)\n", Python, Java).toList, Nil)
    assertHas(written("class A:\n    def __init__(self):\n        try:\n            self.n = int(\"1\")\n        except ValueError:\n            self.n = 0\n", Python, Java), "int n;")
  }

  test("the shared runtime runs the first handler of the kind and keeps what ran before") {
    val program = run(python)
    assertEquals(program.stdout -> program.status, "3\nnegative: -1\n" -> ExecutionOutcome.Completed)
    assertEquals(run("try:\n    print(1)\n    print([1, 2][5])\nexcept KeyError:\n    print(\"key\")\nexcept IndexError:\n    print(\"index\")\nprint(2)\n").stdout,
      "1\nindex\n2\n")
    assertEquals(run("def f() -> int:\n    print(\"f\")\n    return 0\ntry:\n    x = f() + 1 / f()\nexcept ZeroDivisionError:\n    print(\"zero\")\n").stdout,
      "f\nf\nzero\n")
    Seq("int(\"z\")" -> "ValueError", "{1: 2}[3]" -> "KeyError", "1 / 0" -> "ZeroDivisionError", "7 % 0" -> "ZeroDivisionError", "\"abc\"[7]" -> "IndexError",
      "int(\"3.5\")" -> "ValueError", "int(\"1e3\")" -> "ValueError", "chr(-1)" -> "ValueError")
      .foreach((value, caught) => assertEquals(run(s"try:\n    print($value)\nexcept $caught:\n    print(\"caught\")\n").stdout, "caught\n", value))
  }

  test("an error nothing catches fails the run with its message; a run's limits are no errors") {
    assertEquals(run("print(1)\nraise ValueError(\"bad\")\n").status, ExecutionOutcome.Failed("bad"))
    assertEquals(run("try:\n    raise ValueError(\"bad\")\nexcept KeyError:\n    print(1)\n").status, ExecutionOutcome.Failed("bad"))
    assertEquals(run("try:\n    while True:\n        x = 1\nexcept Exception:\n    print(1)\n", limits = ExecutionLimits(maxLoopIterations = 10)).status,
      ExecutionOutcome.LimitExceeded)
  }
}
