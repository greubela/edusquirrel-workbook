package it.evadid.vm.execution.python

import munit.FunSuite

/** [[PythonConsoleProgram.programError]]: what a traceback of a wrapped run says about the program. */
class PythonProgramErrorSpec extends FunSuite {

  import PythonProgramErrorSpec.pyodideNameError

  private def error(traceback: String, frames: Boolean = true) =
    PythonConsoleProgram.programError(traceback, if frames then Set(PythonRuntime.programFile) else Set.empty)

  test("only the program's frames and its error remain, one per line") {
    assertEquals(error(pyodideNameError), Some(
      """  File "<workbook>", line 11, in <module>
        |  File "<workbook>", line 10, in main
        |NameError: name 'my_test' is not defined""".stripMargin))
  }

  test("without frames the error stands alone") {
    assertEquals(error(pyodideNameError, frames = false), Some("NameError: name 'my_test' is not defined"))
  }

  test("a syntax error keeps its location, source line and caret") {
    val traceback =
      """PythonError: Traceback (most recent call last):
        |  File "<exec>", line 65, in __edusquirrel_run_program
        |  File "<workbook>", line 1
        |    print('x'
        |         ^
        |SyntaxError: '(' was never closed
        |""".stripMargin
    assertEquals(error(traceback), Some("  File \"<workbook>\", line 1\n    print('x'\n         ^\nSyntaxError: '(' was never closed"))
    assertEquals(error(traceback, frames = false), Some("SyntaxError: '(' was never closed"))
  }

  test("a repeated frame keeps its repetition note; source lines below a program frame stay with it") {
    val traceback =
      """Traceback (most recent call last):
        |  File "<exec>", line 65, in __edusquirrel_run_program
        |    exec(compile(source, "<workbook>", "exec"), namespace, namespace)
        |    ~~~~^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
        |  File "<workbook>", line 3, in <module>
        |    countdown(5)
        |  File "<workbook>", line 2, in countdown
        |    return countdown(n - 1)
        |  [Previous line repeated 996 more times]
        |  File "/lib/python3.14/site-packages/helper.py", line 4, in helper
        |    raise RecursionError("maximum recursion depth exceeded")
        |  [Previous line repeated 2 more times]
        |RecursionError: maximum recursion depth exceeded
        |""".stripMargin
    assertEquals(error(traceback), Some(
      """  File "<workbook>", line 3, in <module>
        |    countdown(5)
        |  File "<workbook>", line 2, in countdown
        |    return countdown(n - 1)
        |  [Previous line repeated 996 more times]
        |RecursionError: maximum recursion depth exceeded""".stripMargin))
  }

  test("chained errors keep the line between them and each error's program frames") {
    val traceback =
      """PythonError: Traceback (most recent call last):
        |  File "<workbook>", line 2, in <module>
        |ZeroDivisionError: division by zero
        |
        |During handling of the above exception, another exception occurred:
        |
        |Traceback (most recent call last):
        |  File "/lib/python314.zip/_pyodide/_base.py", line 411, in run_async
        |  File "<exec>", line 65, in __edusquirrel_run_program
        |  File "<workbook>", line 4, in <module>
        |NameError: name 'undefined_name' is not defined
        |""".stripMargin
    assertEquals(error(traceback), Some(
      """  File "<workbook>", line 2, in <module>
        |ZeroDivisionError: division by zero
        |
        |During handling of the above exception, another exception occurred:
        |
        |  File "<workbook>", line 4, in <module>
        |NameError: name 'undefined_name' is not defined""".stripMargin))
  }

  test("an error message of several lines is kept whole") {
    val traceback = "Traceback (most recent call last):\n  File \"<exec>\", line 65, in __edusquirrel_run_program\n" +
      "  File \"<workbook>\", line 2, in g\nValueError: line one\n  line two\n"
    assertEquals(error(traceback), Some("  File \"<workbook>\", line 2, in g\nValueError: line one\n  line two"))
  }

  test("a text without a traceback is no Python error") {
    assertEquals(error("Worker execution client closed"), None)
    assertEquals(error("NameError: name 'x' is not defined"), None)
  }
}

object PythonProgramErrorSpec {
  /** A failed run as Pyodide reports it: the interpreter's frames, the wrapper's, then the program's. */
  val pyodideNameError: String =
    """PythonError: Traceback (most recent call last):
      |  File "/lib/python314.zip/_pyodide/_base.py", line 597, in eval_code_async
      |    await CodeRunner(
      |    ...<9 lines>...
      |    .run_async(globals, locals)
      |  File "/lib/python314.zip/_pyodide/_base.py", line 411, in run_async
      |    coroutine = eval(self.code, globals, locals)
      |  File "<exec>", line 73, in <module>
      |  File "<exec>", line 65, in __edusquirrel_run_program
      |  File "<workbook>", line 11, in <module>
      |  File "<workbook>", line 10, in main
      |NameError: name 'my_test' is not defined
      |""".stripMargin
}
