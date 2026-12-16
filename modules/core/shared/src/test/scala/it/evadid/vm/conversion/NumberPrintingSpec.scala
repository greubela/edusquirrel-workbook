package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** The shared runtime prints floating-point numbers by their static type: whole ones with a decimal point (`2.0`),
  * integers without, as CPython and Java print them (`NumberPrintingExecutionSpec` runs both).
  */
class NumberPrintingSpec extends FunSuite {

  import NumberPrintingSpec.*

  test("Python: the shared runtime prints what CPython prints") {
    assertEquals(ProgrammingState.fromRaw(pythonText, Python).toBeExpression.programExecution.stdout, pythonOutput)
  }

  test("booleans print as True and False") {
    assertEquals(ProgrammingState.fromRaw(booleanText, Python).toBeExpression.programExecution.stdout, booleanOutput)
  }

  test("Java: the shared runtime prints what Java prints") {
    assertEquals(ProgrammingState.fromRaw(javaText, Java).toBeExpression.programExecution.stdout, javaOutput)
  }
}

object NumberPrintingSpec {
  val pythonText: String =
    """x = 1.0
      |n = 4
      |print(4 / 2)
      |print(7 / 2)
      |print(4 // 2)
      |print(2 * 1.5)
      |print(3.0)
      |print(x)
      |print(n / 2)
      |print(n * 2)
      |print(x + n)
      |
      |def half(value: int) -> float:
      |    return value / 2
      |
      |print(half(n))
      |print("twice: " + str(x * 2))
      |values = [1.0, 2.5]
      |values.append(half(6))
      |print(values)
      |print(values[2])
      |""".stripMargin
  val pythonOutput: String = "2.0\n3.5\n2\n3.0\n3.0\n1.0\n2.0\n8\n5.0\n2.0\ntwice: 2.0\n[1.0, 2.5, 3.0]\n3.0\n"

  /** Booleans print in Python's spelling in every language (Java's `println` would write `true`). */
  val booleanText: String =
    """n = 4
      |flag = n > 3
      |print(flag)
      |print(n == 5)
      |print("flag: " + str(flag))
      |flags = [True, n < 2]
      |print(flags)
      |print(flags[1])
      |
      |def positive(value: int) -> bool:
      |    return value > 0
      |
      |print(positive(n))
      |print(flag and n > 10)
      |print(n + 1)
      |""".stripMargin
  val booleanOutput: String = "True\nFalse\nflag: True\n[True, False]\nFalse\nTrue\nFalse\n5\n"

  val javaText: String =
    """class Main {
      |    public static void main(String[] args) {
      |        double d = 4 / 2.0;
      |        System.out.println(d);
      |        int i = 4 / 2;
      |        System.out.println(i);
      |        System.out.println(5 / 2);
      |        System.out.println(1.0 * 2);
      |        double w = 3;
      |        System.out.println(w);
      |        System.out.println("w: " + w + ", i: " + i);
      |    }
      |}""".stripMargin
  val javaOutput: String = "2.0\n2\n2\n2.0\n3.0\nw: 3.0, i: 2\n"
}
