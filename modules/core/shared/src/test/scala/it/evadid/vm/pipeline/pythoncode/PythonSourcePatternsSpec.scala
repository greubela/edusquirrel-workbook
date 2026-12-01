package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{Program, ProgramPart}
import munit.FunSuite

class PythonSourcePatternsSpec extends FunSuite {
  private def program(source: String) = Program(Python, globalCode = Vector(PythonProgramParser.parseModule(ProgramPart.GlobalCode, source)))

  /** The module's statements after `pattern`, without positions. */
  private def applied(pattern: PythonTreePattern, source: String): String =
    pattern.applyTo(program(source))._1.globalCode.head.statements.map(shape).mkString("; ")

  private def shape(value: Any): String = value match {
    case product: Product if product.productArity == 0 => product.productPrefix
    case Some(inner) => s"Some(${shape(inner)})"
    case values: Seq[?] => values.map(shape).mkString("[", " ", "]")
    case product: Product =>
      product.productIterator.filterNot(_.isInstanceOf[SourceSpan]).map(shape).mkString(s"${product.productPrefix}(", " ", ")")
    case other => other.toString
  }

  test("the module-level main guard becomes module code; one with else stays") {
    assertEquals(applied(RemoveMainGuard, "if __name__ == \"__main__\":\n    main()\n"),
      "PythonExpressionStatement(PythonCall(PythonName(main) []))")
    assert(applied(RemoveMainGuard, "if __name__ == '__main__':\n    main()\nelse:\n    pass\n").startsWith("PythonIf"))
  }

  test("augmented assignments expand, also on subscripts") {
    assertEquals(applied(ExpandAugmentedAssignments, "xs[0] += 1\n"),
      "PythonAssignment(PythonSubscript(PythonName(xs) [PythonLiteral(Integer 0)]) None " +
        "Some(PythonBinary(PythonSubscript(PythonName(xs) [PythonLiteral(Integer 0)]) Plus PythonLiteral(Integer 1))))")
  }

  test("chained comparisons become conjunctions") {
    assertEquals(applied(ExpandChainedComparisons, "b = 0 < x < 9\n"),
      "PythonAssignment(PythonName(b) None Some(PythonBinary(PythonBinary(PythonLiteral(Integer 0) Less PythonName(x)) And " +
        "PythonBinary(PythonName(x) Less PythonLiteral(Integer 9)))))")
  }

  test("negative literal indices count from the end; computed receivers stay") {
    assertEquals(applied(NegativeIndicesFromEnd, "y = xs[-2]\n"),
      "PythonAssignment(PythonName(y) None Some(PythonSubscript(PythonName(xs) [PythonBinary(PythonCall(PythonName(len) [PythonName(xs)]) " +
        "Minus PythonLiteral(Integer 2))])))")
    assert(!applied(NegativeIndicesFromEnd, "y = f()[-1]\n").contains("len"))
    assert(!applied(NegativeIndicesFromEnd, "y = xs[1]\n").contains("len"))
  }

  test("printing to the error stream becomes print_to_err") {
    assertEquals(applied(PrintToErrorStream, "print(\"x\", file=sys.stderr)\n"),
      "PythonExpressionStatement(PythonCall(PythonName(print_to_err) [PythonLiteral(Text \"x\")]))")
  }
}
