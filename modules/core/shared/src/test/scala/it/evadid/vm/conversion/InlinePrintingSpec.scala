package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression}
import munit.FunSuite

/** Printing without ending the line, the shared `print_inline` and `print_inline_to_err`: Java's `System.out.print` and
  * `System.err.print`, Python's `print(…, end=…)`; Snap has no block for it.
  */
class InlinePrintingSpec extends FunSuite {
  private def java(main: String) = ProgrammingState.fromRaw(s"class Main {\npublic static void main(String[] args) {\n$main\n}\n}\n", Java).toBeExpression
  private def python(source: String) = ProgrammingState.fromRaw(source, Python).toBeExpression

  private def intrinsics(program: ProgrammingStateBeExpression): Seq[BeIntrinsic] =
    program.expression.subtree.collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten
      .filter(Set(BeIntrinsic.Print, BeIntrinsic.PrintErr, BeIntrinsic.PrintInline, BeIntrinsic.PrintInlineErr)).toSeq
  private def unsupported(program: ProgrammingStateBeExpression): Seq[BeExpressionUnsupported] =
    program.expression.subtree.collect { case part: BeExpressionUnsupported => part }.toSeq

  private val numbers = java("int i = 3;\nSystem.out.print(i + \" \");\nSystem.out.print(\"a\");\nSystem.err.print(\"e\");\nSystem.out.println();")

  test("Java's print and System.err.print are the shared inline prints; the runtime leaves their line open") {
    assertEquals(intrinsics(numbers), Seq(BeIntrinsic.PrintInline, BeIntrinsic.PrintInline, BeIntrinsic.PrintInlineErr, BeIntrinsic.Print))
    assertEquals(unsupported(numbers), Seq.empty)
    assertEquals(numbers.programExecution.stdout, "3 a\n")
    assertEquals(numbers.programExecution.stderr, "e")
  }

  test("Java → Python → Java: a final text literal becomes end=, other inline prints end=\"\"; both texts are stable") {
    val printed = numbers.toPythonCode
    assert(printed.contains("print(i, end=\" \")\n"), printed)
    assert(printed.contains("print(\"a\", end=\"\")\n"), printed)
    assert(printed.contains("print(\"e\", end=\"\", file=sys.stderr)\n"), printed)
    val back = python(printed)
    assertEquals(back.toPythonCode, printed)
    assertEquals(back.toJavaCode, numbers.toJavaCode)
    assert(back.toJavaCode.contains("System.out.print(i + \" \");"), back.toJavaCode)
    assert(back.toJavaCode.contains("System.err.print(\"e\");"), back.toJavaCode)
    assertEquals(back.programExecution.stdout, "3 a\n")
  }

  test("Python's end: \"\" prints inline, another text is joined to the last value, a line break is print") {
    val source = python("x = 2\nprint(x, end=\" \")\nprint(\"a\", x, end=\", \")\nprint(end=\"\")\nprint(end=\"-\")\nprint(x, end=\"\\n\")\n")
    assertEquals(intrinsics(source), Seq(BeIntrinsic.PrintInline, BeIntrinsic.PrintInline, BeIntrinsic.PrintInline, BeIntrinsic.PrintInline, BeIntrinsic.Print))
    assertEquals(source.programExecution.stdout, "2 a 2, -2\n")
    val printed = source.toPythonCode
    assert(printed.contains("print(x, end=\" \")\n    print(\"a\", x, end=\", \")\n    print(end=\"\")\n    print(\"-\", end=\"\")\n    print(x)\n"), printed)
    val java = source.toJavaCode
    assert(java.contains("System.out.print(x + \" \");"), java)
    assert(java.contains("System.out.print(\"-\");"), java)
    // Java joins several values to one text and prints at least the empty text, as for print.
    val throughJava = ProgrammingState.fromRaw(java, Java).toBeExpression.toPythonCode
    assert(throughJava.contains("print(x, end=\" \")\n    print((\"a\" + \" \") + (str(x) + \", \"), end=\"\")\n    print(\"\", end=\"\")\n"), throughJava)
    assertEquals(python(throughJava).toPythonCode, throughJava)
  }

  test("a value converted with str keeps its +, as end= would read back without the conversion") {
    val printed = python("i = 1\nprint(str(i) + \" \", end=\"\")\n").toPythonCode
    assert(printed.contains("print(str(i) + \" \", end=\"\")"), printed)
    assertEquals(python(printed).toPythonCode, printed)
  }

  test("an end other than a text literal and sep= have no shared form") {
    val variable = python("ending = \";\"\nprint(1, end=ending)\n")
    assertEquals(unsupported(variable).map(_.reason), Seq("Only a text literal as print's end has a shared form."))
    assertEquals(unsupported(python("print(1, 2, sep=\",\", end=\"\")\n")).size, 1)
  }

  test("Snap has no block that prints without ending the line: writing Snap says so") {
    val error = intercept[Exception](numbers.toSnapXml)
    assert(error.getMessage.contains("prints without ending the line; Snap has no block for it"), error.getMessage)
  }
}
