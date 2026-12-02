package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.{Program, ProgramPart}
import munit.FunSuite

class PythonSourcePatternsSpec extends FunSuite {
  private def program(source: String) = Program(Python, globalCode = Vector(PythonProgramParser.parseModule(it.evadid.vm.conversion.pythoncode.PythonFrontend.module, source)))

  /** The module's statements after `pattern`, without positions. */
  private def applied(pattern: PythonTreePattern, source: String): String =
    pattern.applyTo(program(source).map(NormalizePython.module))._1.globalCode.head.statements.map(shape).mkString("; ")

  /** The module's statements after normalizing, without positions. */
  private def normalized(source: String): String =
    NormalizePython.module(program(source).globalCode.head).statements.map(shape).mkString("; ")

  private def shape(value: Any): String = value match {
    case product: Product if product.productArity == 0 => product.productPrefix
    case Some(inner) => s"Some(${shape(inner)})"
    case values: Seq[?] => values.map(shape).mkString("[", " ", "]")
    case product: Product =>
      product.productIterator.filterNot(value => value.isInstanceOf[SourceSpan] || value.isInstanceOf[it.evadid.vm.conversion.layer.Origin]).map(shape).mkString(s"${product.productPrefix}(", " ", ")")
    case other => other.toString
  }

  test("the module-level main guard becomes module code; one with else stays") {
    assertEquals(applied(RemoveMainGuard, "if __name__ == \"__main__\":\n    main()\n"),
      "PythonExpressionStatement(PythonCall(PythonName(main) []))")
    assert(applied(RemoveMainGuard, "if __name__ == '__main__':\n    main()\nelse:\n    pass\n").startsWith("PythonIf"))
  }

  test("normalizing expands augmented assignments, also on subscripts") {
    assertEquals(normalized("xs[0] += 1\n"),
      "PythonAssignment(PythonSubscript(PythonName(xs) [PythonLiteral(Integer 0)]) None " +
        "Some(PythonBinary(PythonSubscript(PythonName(xs) [PythonLiteral(Integer 0)]) Plus PythonLiteral(Integer 1))))")
  }

  test("normalizing makes chained comparisons conjunctions") {
    assertEquals(normalized("b = 0 < x < 9\n"),
      "PythonAssignment(PythonName(b) None Some(PythonBinary(PythonBinary(PythonLiteral(Integer 0) Less PythonName(x)) And " +
        "PythonBinary(PythonName(x) Less PythonLiteral(Integer 9)))))")
  }

  test("printing to the error stream becomes print_to_err") {
    assertEquals(applied(PrintToErrorStream, "print(\"x\", file=sys.stderr)\n"),
      "PythonExpressionStatement(PythonCall(PythonName(print_to_err) [PythonLiteral(Text \"x\")]))")
  }
}
