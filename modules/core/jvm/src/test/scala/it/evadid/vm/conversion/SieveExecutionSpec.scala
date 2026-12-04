package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** The sieve of Eratosthenes with a C-style array declarator (`boolean prime[]`): the shared runtime and javac agree on
  * the printed primes, for the program as written and for the Java printed from it.
  */
class SieveExecutionSpec extends FunSuite {
  private val source =
    """class Main {
      |    public static void main(String[] args) {
      |        int n = 30;
      |        int p = n + 1;
      |        boolean prime[] = new boolean[p];
      |        for(int i=0;i<=n;i++)
      |            prime[i] = true;
      |
      |        for(int q = 2; q*q <=n; q++)
      |        {
      |            // If prime[q] is not changed, then it is a prime
      |            if(prime[q] == true)
      |            {
      |                // Update all multiples of q
      |                for(int i = q*q; i <= n; i += q)
      |                    prime[i] = false;
      |            }
      |        }
      |        for(int i = 2; i <= n; i++)
      |            if(prime[i])
      |                System.out.println(i);
      |    }
      |}
      |""".stripMargin

  private val primes = Seq(2, 3, 5, 7, 11, 13, 17, 19, 23, 29).mkString("", "\n", "\n")

  /** What the compiled `Main.main` prints: its console lines go to a field of `Main` instead, as the suites share the
    * JVM's `System.out`.
    */
  private def javac(code: String): String = {
    val recorded = code.replace("System.out.println(", "Main.printed.println(").replaceFirst("class Main \\{",
      "class Main {\n    static java.io.StringWriter text = new java.io.StringWriter();\n" +
        "    static java.io.PrintWriter printed = new java.io.PrintWriter(text, true);")
    JavaTestRuntime.compileAndRun(recorded) { program =>
      val text = program.loadClass("Main").getDeclaredField("text")
      text.setAccessible(true)
      text.get(null).toString.replace("\r\n", "\n")
    }
  }

  test("javac compiles the program as written and prints the primes up to 30") {
    assertEquals(javac(source), primes)
  }

  test("the shared runtime prints the same primes") {
    assertEquals(ProgrammingState.fromRaw(source, Java).toBeExpression.programExecution.stdout, primes)
  }

  test("the printed Java declares a list, compiles and prints the same primes") {
    val printed = ProgrammingState.fromRaw(source, Java).toBeExpression.toJavaCode
    assert(printed.contains("List<Boolean> prime = new ArrayList<>(Collections.nCopies(p, false));"), printed)
    assertEquals(javac(printed), primes)
  }
}
