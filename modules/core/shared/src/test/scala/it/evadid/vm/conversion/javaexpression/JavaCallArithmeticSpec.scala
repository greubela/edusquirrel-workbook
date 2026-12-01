package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured
import munit.FunSuite

class JavaCallArithmeticSpec extends FunSuite {
  private def program(body: String, members: String = "", classes: String = "") =
    s"class Main {\n$members\nstatic void main(String[] args) {\n$body\n}\n}\n$classes"

  test("user method return widths preserve integer truncation and floating division through Python") {
    val cases = Seq(
      ("static int amount() { return -7; }", "amount()", "-3\n"),
      ("static short amount() { return 7; }", "Main.amount()", "3\n"),
      ("static double amount() { return 7; }", "Main.amount()", "3.5\n"),
      ("static float amount() { return 7; }", "amount()", "3.5\n"))
    cases.foreach { (members, call, expected) =>
      val source = program(s"System.out.println($call / 2);", members)
      val original = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
      assert(!original.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), source)
      Seq(original, original.toPythonStructured.toBeExpression).foreach { state =>
        val result = state.programExecution
        assert(result.completed, s"$source\n${result.status}")
        assertEquals(result.stdout, expected, source)
      }
    }
  }

  test("qualified Java numeric built-ins retain their result type in division") {
    val cases = Seq(
      "Integer.parseInt(\"7\")" -> "3\n", "Double.parseDouble(\"7\")" -> "3.5\n",
      "Math.sqrt(9)" -> "1.5\n", "java.lang.Math.sqrt(9)" -> "1.5\n",
      "Math.max(3.0, 7.0)" -> "3.5\n", "Math.min(3.0, 7.0)" -> "1.5\n", "Math.abs(-7.0)" -> "3.5\n")
    cases.foreach { (call, expected) =>
      val source = program(s"System.out.println($call / 2);")
      val state = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
      val result = state.programExecution
      assert(result.completed, s"$call: ${result.status}")
      assertEquals(result.stdout, expected, call)
    }
  }

  test("unverified long and ambiguous overloaded results never become ordinary floating division") {
    val cases = Seq(
      program("System.out.println(amount() / 2);", "static long amount() { return 7; }"),
      program("System.out.println(amount(2) / 2);",
        "static int amount(int n) { return 7; } static double amount(double n) { return 7; }"),
      program("System.out.println(Math.round(7.1) / 2);"),
      program("System.out.println(new Box().amount() / 2);", classes =
        "class Box { double amount() { return 7; } }"))
    cases.foreach { source =>
      val state = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
      val unsupported = state.expression.subtree.collect { case node: BeExpressionUnsupported => node }
      // Overloads have no shared form at all: their class stays as written.
      assert(unsupported.exists(part => part.reason.contains("unverified") || part.reason.contains("Overloading")), source)
      assert(!state.programExecution.completed, source)
    }
  }

  test("instance and static receivers resolve arithmetic against the class that defines the method") {
    val source = program("Box box = new Box(); double result = box.amount() / 2; double other = Box.unit() / 2;", classes =
      "class Box { double amount() { return 7; } static double unit() { return 3; } }")
    val converted = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
    assert(!converted.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), converted.toString)
    Seq(converted, converted.toPythonStructured.toBeExpression).foreach { state =>
      val calls = state.expression.subtree.collect { case call: it.evadid.vm.code.usage.BeFunctionCall => call }
      assert(calls.exists(call => call.funcDef.functionTypeInfo.displayName.universalInterpretation() == "amount" &&
        call.target.isInstanceOf[it.evadid.vm.code.usage.BeCallTarget.InstanceMethod]))
      assert(calls.exists(call => call.funcDef.functionTypeInfo.displayName.universalInterpretation() == "unit" &&
        call.target.isInstanceOf[it.evadid.vm.code.usage.BeCallTarget.StaticMethod]))
    }
  }

  test("this receivers, instance fields and implicit static calls retain their owner during conversion") {
    val source = """class Box {
      |  double value = 7;
      |  double amount() { return 7; }
      |  static double unit() { return 3; }
      |  double first() { return this.amount() / 2; }
      |  double second() { return this.value / 2; }
      |  double third() { return unit() / 2; }
      |}""".stripMargin
    val original = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
    Seq(original, original.toPythonStructured.toBeExpression).foreach { state =>
      assert(!state.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), state.toString)
      val calls = state.expression.subtree.collect { case call: it.evadid.vm.code.usage.BeFunctionCall => call }
      val static = calls.filter(_.funcDef.functionTypeInfo.displayName.universalInterpretation() == "unit")
      assertEquals(static.size, 1)
      assert(static.head.target.isInstanceOf[it.evadid.vm.code.usage.BeCallTarget.StaticMethod])
      assertEquals(static.head.funcDef.functionTypeInfo.isMethodInClass.map(_.name.universalInterpretation()), Some("box"))
      val instance = calls.filter(_.funcDef.functionTypeInfo.displayName.universalInterpretation() == "amount")
      assertEquals(instance.size, 1)
      assert(instance.head.target.isInstanceOf[it.evadid.vm.code.usage.BeCallTarget.InstanceMethod])
    }
  }

  test("compound division keeps diagnostics when the target's integer range cannot be verified") {
    val source = program("long amount = 7; amount /= 2;")
    val parsed = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
    val unsupported = parsed.expression.subtree.collect { case node: BeExpressionUnsupported => node }
    assert(unsupported.exists(_.reason.contains("unverified")), source)
    assert(!parsed.programExecution.completed)
  }

  test("a Java Python Java round trip reparses located expressions and preserves execution") {
    val source = program("""// Negative division and grouped arithmetic
      |int value = amount() / 2;
      |if ((value < 0)) {
      |  System.out.println((value + 1) * 2);
      |} else {
      |  System.out.println(0);
      |}""".stripMargin, "static int amount() { return -7; }")
    val original = ProgrammingStateJavaStructured.fromRaw(source).toBeExpression
    val returned = original.toPythonStructured.toBeExpression.toJavaStructured
    val java = returned.toJavaCode
    val syntax = it.evadid.vm.parsing.source.SourceParsing.parse(java,
      it.evadid.vm.parsing.source.SourceParsing.SourceLanguage.Java).syntax.toOption.get
    assert(syntax.unreadable.isEmpty, java)
    assert(syntax.functions.nonEmpty, java)
    syntax.functions.foreach { function =>
      val range = function.node.range
      assert(java.substring(range.start, range.end).contains(function.node.value.name), java)
    }
    Seq(original, returned.toBeExpression).foreach { state =>
      assert(!state.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), java)
      assert(state.programExecution.completed, java)
      assertEquals(state.programExecution.stdout, "-4\n", java)
    }
  }
}
