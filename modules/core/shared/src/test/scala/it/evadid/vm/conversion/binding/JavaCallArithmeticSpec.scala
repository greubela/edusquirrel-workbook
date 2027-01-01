package it.evadid.vm.conversion.binding

import it.evadid.vm.code.defining.BeFunctionKind
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.vm.code.usage.{BeFunctionCall}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingStateTextBased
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
      val original = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
      assert(!original.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), source)
      Seq(original, original.toPythonState.toBeExpression).foreach { state =>
        val result = state.startupRun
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
      val state = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
      val result = state.startupRun
      assert(result.completed, s"$call: ${result.status}")
      assertEquals(result.stdout, expected, call)
    }
  }

  test("ambiguous overloaded and unknown results never become ordinary floating division") {
    val cases = Seq(
      program("System.out.println(amount(2) / 2);",
        "static int amount(int n) { return 7; } static double amount(double n) { return 7; }"),
      program("System.out.println(Integer.valueOf(7) / 2);"),
      program("System.out.println(new Box().amount() / 2);", classes =
        "class Box { double amount() { return 7; } }"))
    cases.foreach { source =>
      val state = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
      val unsupported = state.expression.subtree.collect { case node: BeExpressionUnsupported => node }
      assert(unsupported.nonEmpty, source)
      assert(!state.startupRun.completed, source)
    }
  }

  test("instance and static receivers resolve arithmetic against the class that defines the method") {
    val source = program("Box box = new Box(); double result = box.amount() / 2; double other = Box.unit() / 2;", classes =
      "class Box { double amount() { return 7; } static double unit() { return 3; } }")
    val converted = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
    assert(!converted.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), converted.toString)
    Seq(converted, converted.toPythonState.toBeExpression).foreach { state =>
      val calls = state.expression.subtree.collect { case call: BeFunctionCall => call }
      assert(calls.exists(call => call.signature.universalName == "amount" &&
        call.signature.kind.isInstanceOf[BeFunctionKind.Method]))
      assert(calls.exists(call => call.signature.universalName == "unit" &&
        call.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]))
    }
  }

  test("this receivers, instance fields and implicit static calls retain their owner during conversion") {
    val source =
      """class Box {
        |  double value = 7;
        |  double amount() { return 7; }
        |  static double unit() { return 3; }
        |  double first() { return this.amount() / 2; }
        |  double second() { return this.value / 2; }
        |  double third() { return unit() / 2; }
        |}""".stripMargin
    val original = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
    Seq(original, original.toPythonState.toBeExpression).foreach { state =>
      assert(!state.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), state.toString)
      val calls = state.expression.subtree.collect { case call: BeFunctionCall => call }
      val static = calls.filter(_.signature.universalName == "unit")
      assertEquals(static.size, 1)
      assert(static.head.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod])
      assertEquals(static.head.signature.owner.map(_.name.universalInterpretation()), Some("box"))
      val instance = calls.filter(_.signature.universalName == "amount")
      assertEquals(instance.size, 1)
      assert(instance.head.signature.kind.isInstanceOf[BeFunctionKind.Method])
    }
  }

  test("compound division of a long truncates by Python's number model") {
    val source = program("long amount = -7; amount /= 2; System.out.println(amount);")
    val parsed = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
    assert(!parsed.expression.subtree.exists(_.isInstanceOf[BeExpressionUnsupported]), source)
    assertEquals(parsed.startupRun.stdout, "-3\n")
  }

  test("a Java Python Java round trip reparses located expressions and preserves execution") {
    val source = program(
      """// Negative division and grouped arithmetic
        |int value = amount() / 2;
        |if ((value < 0)) {
        |  System.out.println((value + 1) * 2);
        |} else {
        |  System.out.println(0);
        |}""".stripMargin, "static int amount() { return -7; }")
    val original = ProgrammingStateTextBased.fromRaw(source, Java).toBeExpression
    val returned = original.toPythonState.toBeExpression.toJavaState
    val java = returned.toJavaCode
    val parsed = ProgrammingStateConverter.source(java, Java)
    assert(parsed.unreadable.isEmpty, java)
    assert(parsed.declarations.allFunctions.nonEmpty, java)
    parsed.declarations.allFunctions.foreach(method => assert(method.span.text(java).contains(method.name), java))
    Seq(original, returned.toBeExpression).foreach { state =>
      assert(!state.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), java)
      assert(state.startupRun.completed, java)
      assertEquals(state.startupRun.stdout, "-4\n", java)
    }
  }
}
