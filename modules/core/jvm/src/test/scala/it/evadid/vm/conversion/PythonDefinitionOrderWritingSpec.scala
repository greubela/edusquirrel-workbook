package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.test.CPythonRuntime
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation}
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

/** The Python writer places the module's definitions in source order ([[DefinitionOrder]]), keeps constants' and
  * classes' names, and what it writes runs in CPython and reads back as it was written.
  */
class PythonDefinitionOrderWritingSpec extends FunSuite {
  private def run(python: String): String = {
    val process = new ProcessBuilder("python3", "-I", "-c", python).redirectErrorStream(true).start()
    val output = new String(process.getInputStream.readAllBytes(), UTF_8)
    assertEquals(process.waitFor(), 0, s"$output\n$python")
    output
  }

  private def written(text: String, from: ProgrammingLanguage, to: ProgrammingLanguage): String =
    ProgrammingStateInternalRepresentation.of(ProgrammingStateConverter.toBeExpression(ProgrammingStateInternalRepresentation.fromRaw(text, from)).orThrow,
      to).text

  /** `text` written as Python, which reads back to the same program and is written again as it is. */
  private def python(text: String, from: ProgrammingLanguage = Python): String = {
    val code = written(text, from, Python)
    assertEquals(written(code, Python, Python), code, "the written module reads back as written")
    code
  }

  private def assertInOrder(text: String, lines: String*): Unit =
    assertEquals(lines.map(text.indexOf).toVector, lines.map(text.indexOf).sorted.toVector.filter(_ >= 0), text)

  test("a class using a module constant is written after it, and the constant keeps its name") {
    val code = python("DEFAULT = 5\n\nclass Box:\n    size = DEFAULT\n\nprint(Box.size)")
    assertInOrder(code, "DEFAULT: int = 5", "class Box:", "size: ClassVar[int] = DEFAULT", "def main():")
    if CPythonRuntime.available then assertEquals(run(code), "5\n")
  }

  test("a class decorated by a module function is written after it and called by its name") {
    val code = python("def deco(c):\n    return c\n\n@deco\nclass A:\n    def m(self):\n        return 1\n\nprint(A().m())")
    assertInOrder(code, "def deco(", "@deco", "print(A().m())")
    if CPythonRuntime.available then assertEquals(run(code), "1\n")
  }

  test("Java's constants keep their names through Python and back") {
    val java = "class Main {\n    static int MAX_SIZE = 5;\n\n    public static void main(String[] args) {\n        System.out.println(MAX_SIZE);\n    }\n}"
    val code = python(java, Java)
    assert(code.contains("MAX_SIZE: int = 5"), code)
    assert(written(code, Python, Java).contains("static int MAX_SIZE = 5;"))
    if CPythonRuntime.available then assertEquals(run(code), "5\n")
  }

  test("written classes without module code they need still come first") {
    val code = python("class Box:\n    size = 1\n\nLIMIT = 2\n\ndef main():\n    print(Box.size + LIMIT)\n\nmain()")
    assertInOrder(code, "class Box:", "LIMIT: int = 2", "def main():")
    if CPythonRuntime.available then assertEquals(run(code), "3\n")
  }
}
