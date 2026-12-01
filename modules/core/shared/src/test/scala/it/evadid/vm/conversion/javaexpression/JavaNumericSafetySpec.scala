package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured
import munit.FunSuite

class JavaNumericSafetySpec extends FunSuite {
  private def program(body: String) = ProgrammingStateJavaStructured.fromRaw(
    s"public class Main { public static void main(String[] args) { $body } }").toBeExpression

  test("unsafe numeric coercions remain explicit placeholders rather than silently changing arithmetic") {
    val cases = Seq(
      "int n = 5; n %= 2.5;", "int n = 5; n /= 2.5;", "long n = 5; double x = n % 2;",
      "double divisor = 2; double x = 5.5 % divisor;", "double x = 5.5 % 0.0;",
      "long n = 5; long x = n / 2;")
    cases.foreach { source =>
      val expression = program(source).expression
      assert(expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]), source)
    }
  }

  test("safe signed floating remainders and compound operations keep their Java meaning") {
    val cases = Seq(
      "double x = -5.5 % +2.0; System.out.println(x);" -> "-1.5\n",
      "double x = 5.5; x %= -2.0; System.out.println(x);" -> "1.5\n",
      "double x = 5.5; x /= 2.0; System.out.println(x);" -> "2.75\n",
      "int x = 5; x += 2; x--; System.out.println(x);" -> "6\n",
      "int n = 5; int x = (-n) / 2; System.out.println(x);" -> "-2\n",
      "int x = (1 + 2) / 2; System.out.println(x);" -> "1\n",
      "int x = -7 % 3; System.out.println(x);" -> "-1\n")
    cases.foreach { (source, expected) =>
      val run = program(source).programExecution
      assert(run.completed, s"$source: ${run.status}")
      assertEquals(run.stdout, expected)
    }
  }
}
