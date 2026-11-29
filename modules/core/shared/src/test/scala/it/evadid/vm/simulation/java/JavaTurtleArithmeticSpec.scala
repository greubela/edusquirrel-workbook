package it.evadid.vm.simulation.java

import it.evadid.vm.compilation.java.turtle.JavaTurtleCompiler
import munit.FunSuite

class JavaTurtleArithmeticSpec extends FunSuite {
  private def program(body: String) =
    JavaTurtleCompiler.compile(s"class Main { public static void main(String[] args) { $body } }").fold(problem => fail(problem.message), identity)
  private def drawn(body: String): Vector[Double] = {
    val execution = JavaTurtleInterpreter.execute(program(body))
    assertEquals(execution.status, JavaTurtleInterpreter.Status.Completed, body)
    execution.commands.map(_.value)
  }

  test("double arithmetic, mixed int and double operands and comparisons follow Java") {
    assertEquals(drawn("double a = 1.5; Turtle.forward(a * 2); Turtle.forward(2 * a); Turtle.forward(+a); Turtle.forward(-a);"),
      Vector(3.0, 3.0, 1.5, -1.5))
    assertEquals(drawn("double a = 2.5; int b = 2; Turtle.forward(b + a); Turtle.forward(a - b); Turtle.forward(a % b); Turtle.forward(7 / b);"),
      Vector(4.5, 0.5, 0.5, 3.0))
    assertEquals(drawn("double a = 2.5; if (a < 3.0) { Turtle.forward(1); } if (a >= 2.5) { Turtle.forward(2); } if (a <= 1.0) { Turtle.forward(3); } if (a > 1) { Turtle.forward(4); }"),
      Vector(1.0, 2.0, 4.0))
    assertEquals(drawn("int i = 2147483647; i++; Turtle.forward(i);"), Vector(Int.MinValue.toDouble))
    assertEquals(drawn("double d = 0.5; d++; Turtle.forward(d); d--; d--; Turtle.forward(d);"), Vector(1.5, -0.5))
  }


  test("pen commands reject arguments and turns require a numeric argument") {
    for call <- List("Turtle.penUp(1);", "Turtle.penDown(0);", "Turtle.turnLeft();", "Turtle.turnLeft(true);") do
      assert(JavaTurtleCompiler.compile(s"class Main { public static void main(String[] args) { $call } }").isLeft, call)
  }

}
