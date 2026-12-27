package it.evadid.workbook.interactions.programming.feedbackdemo.rules

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.MapTexts.*
import it.evadid.vm.diagnostics.{CodeSmell, Diagnostic, DiagnosticKind, Severity}
import munit.FunSuite

final class PythonStaticRulesSpec extends FunSuite {

  private def found(code: String, rule: CodeSmell): Seq[Diagnostic] =
    PythonStaticRules.runAll(code).filter(_.kind == DiagnosticKind.CodeSmell(rule))

  /** The 1-based lines of each finding of `rule`. */
  private def lines(code: String, rule: CodeSmell): Seq[(Int, Int)] =
    found(code, rule).flatMap(_.location.map(at => at.span.startLine -> at.span.endLine))

  private def subjects(code: String, rule: CodeSmell): Seq[String] = found(code, rule).map(_.subject)

  test("blank code is empty, any statement is not, and a line of 120 characters is too long") {
    assertEquals(found("   \n  ", CodeSmell.EmptyProgram).map(_.severity), Seq(Severity.Error))
    assertEquals(PythonStaticRules.runAll("x = 1\nprint(x)\n"), Nil)
    assertEquals(lines("x = 1\n" + "a" * 120, CodeSmell.LongLine), Seq(2 -> 2))
  }

  test("trailing whitespace is found on each line, and each run of too many blank lines as the lines it spans") {
    val code = "x = 1  \n\n\n\n\ny = 2\t\nprint(x)"
    assertEquals(lines(code, CodeSmell.TrailingWhitespace), Seq(1 -> 1, 6 -> 6))
    assertEquals(lines(code, CodeSmell.BlankLines), Seq(2 -> 5))
    assert(found(code, CodeSmell.BlankLines).forall(_.severity == Severity.Info))
    val tidy = "x = 1\n\ny = 2\n"
    assertEquals(PythonStaticRules.runAll(tidy), Nil)
  }

  test("risky runtime calls produce warnings only when present") {
    val risks = Seq(CodeSmell.InputCall, CodeSmell.EndlessLoop, CodeSmell.SleepCall, CodeSmell.RandomUse)
    val code = "import time, random\nwhile True:\n    time.sleep(1)\n    x = input()\n    print(random.choice([1]))\n"
    risks.foreach(rule => assertEquals(found(code, rule).map(_.severity), Seq(Severity.Warning), rule))
    assertEquals(PythonStaticRules.runAll("x = 1"), Nil)
  }

  test("print spam is reported above three print calls") {
    val many = (1 to 4).map(i => s"print($i)").mkString("\n")
    assertEquals(found(many, CodeSmell.PrintCalls).map(_.english), Seq("Found 4 print statements. Remove debug output or reduce it significantly."))
    assertEquals(found("print(1)\nprint (2)", CodeSmell.PrintCalls), Nil)
  }

  test("messages are texts of the language maps") {
    assert(PythonStaticRules.runAll("").head.message.getInLanguage(AppLanguage.German).startsWith("Es wurde kein Python-Code"))
    assert(PythonStaticRules.runAll(null).head.english.startsWith("No Python code found"))
  }

  test("unused imports honour aliases, multiple modules and from-imports, each at its line") {
    val rule = CodeSmell.UnusedImport
    assertEquals(found("import math as m\nprint(m.sqrt(4))", rule), Nil)
    assertEquals(found("import numpy as np, os.path\nnp.zeros(os.path.sep)", rule), Nil)
    assertEquals(found("from math import sqrt as root, pi\nprint(root(pi))", rule), Nil)
    assertEquals(found("from math import *\nprint(pi)", rule), Nil)
    assertEquals(found("from math import (floor,\n    ceil)\nprint(floor(1), ceil(2))", rule), Nil)
    assertEquals(lines("from math import (floor,\n    ceil)\nprint(floor(1))", rule), Seq(1 -> 1),
      "a name imported on a continuation line counts")
    assertEquals(subjects("import math\n# math.pi\nprint('math')", rule), Seq("math"), "comments and strings do not use a name")
    assertEquals(found("import math\nprint(f\"{math.pi:.2f}\")", rule), Nil, "an f-string field uses a name")

    val code = "import os, sys\nimport math as m\nfrom math import pi, tau\nprint(os.name, pi, sys)"
    assertEquals(subjects(code, rule), Seq("m", "tau"))
    assertEquals(lines(code, rule), Seq(2 -> 2, 3 -> 3))
    assertEquals(found(code, rule).map(_.english), Seq("“m” is imported but not used.", "“tau” is imported but not used."))
    assertEquals(subjects("import math\nfrom math import pi\nprint(pi)", rule), Seq("math"))
  }

  test("missing return checks only each top-level function body") {
    val rule = CodeSmell.MissingReturn
    val code = "def helper(x):\n    print(x)\n\ndef stub():\n    pass\n\nprint(helper(1))\n"
    assertEquals(subjects(code, rule), Seq("helper"))
    assertEquals(lines(code, rule), Seq(1 -> 1))

    assertEquals(found("async def load():\n    value = 1\n    return value\n\ndef empty():\n    # todo\n    ...\n", rule), Nil)
    assertEquals(subjects("def f():\n    x = 1  # return later\n    returned = x\n", rule), Seq("f"))
    assertEquals(found("def f(x):\n    if x: return 1\n    return 2", rule), Nil)
    assertEquals(subjects("def outer():\n    def inner():\n        return 1\n    inner()\n", rule), Seq("outer"),
      "a nested function's return is not its owner's")
    assertEquals(lines("@decorated\ndef f():\n    print(1)\n", rule), Seq(2 -> 2), "the line of its def")
  }

  test("risky calls and prints are read from code, not from comments or strings") {
    assertEquals(PythonStaticRules.runAll("# while True: time.sleep(1)\ntext = 'input() random.x print(1)'\n"), Nil)
  }

  test("what reading finds follows as reading reports it") {
    val unsupported = PythonStaticRules.runAll("x = 1\nwith open('a') as file:\n    print(x)\n").filter(_.kind.isUnsupported)
    assertEquals(unsupported.flatMap(_.location.map(_.span.startLine)), Seq(2))
  }

  test("one hint per rule names the lines of all its places") {
    val code = "import os\nimport sys\n" + "a" * 120 + "\n" + "b" * 120 + "\n"
    val hints = RuleFindings.perRule(PythonStaticRules.runAll(code)).map(RuleFindings.describe(_, _.getInLanguage(AppLanguage.English)))
    assertEquals(hints.take(2), Seq(
      "The line is longer than 100 characters. Shorter lines improve readability. (lines 3, 4)",
      "“os” is imported but not used. “sys” is imported but not used. (lines 1, 2)"))
  }
}
