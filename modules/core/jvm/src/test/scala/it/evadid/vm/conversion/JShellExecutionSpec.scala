package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ProgrammingProjectFormat, SourceKind}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import scala.util.Try

/** Programs written as `.jsh` run in JShell with the output of the shared runtime; skipped without `jshell`. */
class JShellExecutionSpec extends FunSuite {
  private lazy val available: Boolean = Try(new ProcessBuilder("jshell", "--version").redirectErrorStream(true).start().waitFor() == 0).getOrElse(false)

  private val programs: Seq[(String, ProgrammingState)] = Seq(
    "module variables, functions and loops" -> ProgrammingState.fromRaw(
      """total = 0
        |count = 0
        |
        |def add(value: int) -> int:
        |    global total, count
        |    total = total + value
        |    count = count + 1
        |    return total
        |
        |for i in range(1, 6):
        |    add(i)
        |j = 5
        |for j in range(3):
        |    print(j)
        |print(total, count, j * 2)
        |""".stripMargin, Python),
    "lists, sets and dictionaries" -> ProgrammingState.fromRaw(
      """values = [3, 1, 2]
        |values.append(len(values))
        |seen = {3, 1}
        |seen.add(2)
        |ages = {"ada": 36, "bob": 20}
        |ages["cy"] = 7
        |text = "n: " + str(values[0] + len(seen) + ages["cy"])
        |print(values)
        |print(text)
        |""".stripMargin, Python),
    "a Java program" -> ProgrammingState.fromRaw(
      """class Main {
        |    static int calls = 0;
        |
        |    static int twice(int x) {
        |        calls = calls + 1;
        |        return 2 * x;
        |    }
        |
        |    public static void main(String[] args) {
        |        int sum = 0;
        |        for (int i = 0; i < 4; i++) {
        |            sum += twice(i);
        |        }
        |        String name = "Ada";
        |        if (name.equals("Ada")) {
        |            System.out.println(sum + calls);
        |        }
        |    }
        |}""".stripMargin, Java))

  private def jsh(program: ProgrammingState): String = ProgrammingStateConverter.toRaw(program.toBeExpression,
    ProgrammingProjectFormat.SingleFile(ModuleFormat(SourceKind.JavaStatements, ModuleEncoding.Source))).toOption.get.modules.head.text

  for (name, program) <- programs do
    test(s"$name: the .jsh runs in JShell with the shared runtime's output") {
      assume(available, "jshell is not installed")
      val script = Files.createTempFile("program", ".jsh")
      val errors = Files.createTempFile("jshell-errors", ".txt")
      try {
        val text = jsh(program)
        Files.writeString(script, text + "\n/exit\n")
        val process = new ProcessBuilder("jshell", "--feedback", "silent", script.toString).redirectError(errors.toFile).start()
        process.getOutputStream.close()
        val output = new String(process.getInputStream.readAllBytes(), UTF_8)
        assertEquals(process.waitFor(), 0, output)
        val reported = Files.readAllLines(errors, UTF_8).toArray.map(_.toString).filterNot(_.startsWith("Picked up ")).mkString("\n")
        assertEquals(reported, "", text)
        assertEquals(output, program.toBeExpression.programExecution.stdout, text)
      } finally {
        Files.deleteIfExists(script)
        Files.deleteIfExists(errors)
      }
    }
}
