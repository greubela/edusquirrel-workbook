package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

/** The sieve of Eratosthenes with a C-style array declarator (`boolean prime[]`): the shared runtime and javac agree on
  * the printed primes, for the program as written and for the Java printed from it. Printed on one line with
  * `System.out.print(i + " ")`, CPython agrees for its Python form as well.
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
    val recorded = code.replace("System.out.println(", "Main.printed.println(").replace("System.out.print(", "Main.printed.print(").replaceFirst("class Main \\{",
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
    assertEquals(ProgrammingState.fromRaw(source, Java).toBeExpression.startupRun.stdout, primes)
  }

  test("the printed Java declares a list, compiles and prints the same primes") {
    val printed = ProgrammingState.fromRaw(source, Java).toBeExpression.toJavaCode
    assert(printed.contains("List<Boolean> prime = new ArrayList<>(Collections.nCopies(p, false));"), printed)
    assertEquals(javac(printed), primes)
  }

  /** The user's sieve: the primes on one line, ended by a final `println`. */
  private val inline = source.replace("                System.out.println(i);\n    }",
    "                System.out.print(i + \" \");\n        System.out.println();\n    }")

  private val primesOnOneLine = Seq(2, 3, 5, 7, 11, 13, 17, 19, 23, 29).mkString("", " ", " \n")

  /** What CPython prints running `code`. */
  private def cpython(code: String): String = {
    assume(CPythonRuntime.available, "python3 is not installed")
    val file = Files.createTempFile("sieve", ".py")
    try {
      Files.writeString(file, code)
      val process = new ProcessBuilder("python3", "-I", file.toString).redirectError(ProcessBuilder.Redirect.DISCARD).start()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 0, s"$output\n$code")
      output
    } finally Files.deleteIfExists(file)
  }

  test("printed on one line: javac, the shared runtime and the printed Java agree") {
    assert(inline.contains("System.out.print(i + \" \");"), inline)
    assertEquals(javac(inline), primesOnOneLine)
    val expression = ProgrammingState.fromRaw(inline, Java).toBeExpression
    assertEquals(expression.startupRun.stdout, primesOnOneLine)
    val printed = expression.toJavaCode
    assert(printed.contains("System.out.print(i + \" \");"), printed)
    assertEquals(javac(printed), primesOnOneLine)
  }

  test("printed on one line: the Python form prints with end=\" \" in CPython, and reads back to the same Java") {
    val python = ProgrammingState.fromRaw(inline, Java).toBeExpression.toPythonCode
    assert(python.contains("print(i, end=\" \")"), python)
    assertEquals(cpython(python), primesOnOneLine)
    val back = ProgrammingState.fromRaw(python, Python).toBeExpression
    assertEquals(back.startupRun.stdout, primesOnOneLine)
    assertEquals(back.toPythonCode, python)
    assertEquals(javac(back.toJavaCode), primesOnOneLine)
  }
}
