package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.vm.diagnostics.{DiagnosticKind, UnsupportedReason}
import it.evadid.vm.state.ProgramFixtures.python
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.{BeExpressionUnsupported, ProgrammingConversionException}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.modules.SetFunctionality
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

/** Set algebra: Python's operators and methods and Java's copy with `addAll`/`retainAll`/`removeAll` read into the same
  * intrinsics, which every language prints and reads back and the shared runtime runs. Java has no expression for a new
  * set of two sets, so a union, intersection or difference is the whole value of an assignment.
  */
class SetAlgebraConversionSpec extends FunSuite {
  private def java(main: String) =
    ProgrammingState.fromRaw(s"import java.util.*;\n\nclass Main {\npublic static void main(String[] args) {\n$main\n}\n}\n", Java, KnownDependencies.libraries)

  private def intrinsics(state: ProgrammingState): Set[BeIntrinsic] =
    state.toBeExpression.expression.subtree.collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet

  private def unsupported(state: ProgrammingState) =
    state.toBeExpression.expression.subtree.collect { case value: BeExpressionUnsupported => value }

  private def reasons(source: String) = unsupported(python(source)).map(_.reason)

  private val pythonAlgebra = python(
    """a = {1, 2, 3}
      |b = {3, 4}
      |either = a | b
      |both = a & b
      |only = a - b
      |joined = a.union({5})
      |kept = a.intersection(b)
      |rest = a.difference(b)
      |print(either)
      |print(both)
      |print(only)
      |print(joined)
      |print(kept)
      |print(rest)
      |print(a)
      |print(b)
      |print(a >= both)
      |print(both <= a)
      |print(a.issuperset(b))
      |print(both.issubset(b))
      |alias = a
      |a |= {7}
      |a &= {1, 2, 7}
      |a -= {2}
      |print(alias)
      |a = a | {9}
      |print(alias)
      |c = {9}
      |c.update([8])
      |print(c)
      |""".stripMargin)

  // `a op= b` changes the set `alias` refers to, `a = a | b` does not.
  private val algebraOutput = "{1, 2, 3, 4}\n{3}\n{1, 2}\n{1, 2, 3, 5}\n{3}\n{1, 2}\n{1, 2, 3}\n{3, 4}\nTrue\nTrue\nFalse\nTrue\n{1, 7}\n{1, 7}\n{9, 8}\n"

  test("Python's set operators and methods read into the set algebra intrinsics and run, leaving the operands unchanged") {
    assertEquals(unsupported(pythonAlgebra), Vector.empty)
    assert(Set(BeIntrinsic.SetUnion, BeIntrinsic.SetIntersection, BeIntrinsic.SetDifference, BeIntrinsic.SetAddAll, BeIntrinsic.SetRetainAll,
      BeIntrinsic.SetRemoveAll, BeIntrinsic.SetContainsAll).subsetOf(intrinsics(pythonAlgebra)), intrinsics(pythonAlgebra).toString)
    assertEquals(pythonAlgebra.toBeExpression.programExecution.stdout, algebraOutput)
  }

  test("Python prints the operators; Java a copy and the in-place operation, and containsAll") {
    val printed = pythonAlgebra.toBeExpression.toPythonCode
    Seq("either = a | b", "both = a & b", "only = a - b", "joined = a | {5}", "kept = a & b", "rest = a - b", "print(a >= both)",
      "print(a >= b)", "print(b >= both)", "a.update({7})", "a.intersection_update({1, 2, 7})", "a.difference_update({2})",
      "a = a | {9}", "c.update([8])").foreach(line => assert(printed.contains(line), printed))
    val java = pythonAlgebra.toBeExpression.toJavaCode
    Seq("either = new LinkedHashSet<>(a);\n        either.addAll(b);", "both = new LinkedHashSet<>(a);\n        both.retainAll(b);",
      "only = new LinkedHashSet<>(a);\n        only.removeAll(b);", "joined.addAll(new LinkedHashSet<>(List.of(5)));", "a.containsAll(both)",
      "a.containsAll(b)", "b.containsAll(both)", "a.addAll(new LinkedHashSet<>(List.of(7)));", "a = new LinkedHashSet<>(a);\n        a.addAll(new LinkedHashSet<>(List.of(9)));",
      "c.addAll(new ArrayList<>(List.of(8)));").foreach(line => assert(java.contains(line), java))
  }

  test("set algebra survives Python -> BeExpression -> Java -> Python and Java -> Python -> Java, and runs alike") {
    val viaJava = ProgrammingState.fromRaw(pythonAlgebra.toJavaCode, Java, KnownDependencies.libraries)
    assertEquals(unsupported(viaJava), Vector.empty, pythonAlgebra.toJavaCode)
    assertEquals(viaJava.toBeExpression.programExecution.stdout, algebraOutput)
    val back = python(viaJava.toPythonCode)
    assertEquals(back.toBeExpression.toPythonCode, pythonAlgebra.toBeExpression.toPythonCode)
    assertEquals(back.toBeExpression.toJavaCode, viaJava.toBeExpression.toJavaCode)
  }

  private val javaAlgebra = java(
    """Set<Integer> a = new HashSet<>(List.of(1, 2, 3));
      |Set<Integer> b = Set.of(3, 4);
      |Set<Integer> union = new HashSet<>(a);
      |union.addAll(b);
      |Set<Integer> common = new LinkedHashSet<>(a);
      |common.retainAll(b);
      |a.removeAll(common);
      |System.out.println(union);
      |System.out.println(common);
      |System.out.println(a.containsAll(common));
      |System.out.println(a);""".stripMargin)

  test("Java's copy and addAll/retainAll read as one assignment of the set algebra; a change of another set stays in place") {
    assertEquals(unsupported(javaAlgebra), Vector.empty)
    assertEquals(javaAlgebra.toBeExpression.programExecution.stdout, "{1, 2, 3, 4}\n{3}\nFalse\n{1, 2}\n")
    val printed = javaAlgebra.toBeExpression.toPythonCode
    Seq("union: set[int] = a | b", "common: set[int] = a & b", "a.difference_update(common)", "print(a >= common)")
      .foreach(line => assert(printed.contains(line), printed))
    val viaPython = python(printed)
    assertEquals(viaPython.toBeExpression.programExecution.stdout, "{1, 2, 3, 4}\n{3}\nFalse\n{1, 2}\n")
    val back = ProgrammingState.fromRaw(viaPython.toJavaCode, Java, KnownDependencies.libraries)
    assertEquals(back.toBeExpression.toJavaCode, javaAlgebra.toBeExpression.toJavaCode)
    assertEquals(back.toBeExpression.expression, viaPython.toBeExpression.expression)
  }

  test("| of values of unknown type stays the bitwise operator, and augmented operators on numbers stay assignments") {
    val augmented = python("def combine(x, y):\n    return x | y\nn = 6\nn |= 1\nn &= 3\nn ^= 2\nstep = 1\nn -= step\nn -= 1\nprint(n)\n")
    val explicit = python("def combine(x, y):\n    return x | y\nn = 6\nn = n | 1\nn = n & 3\nn = n ^ 2\nstep = 1\nn = n - step\nn = n - 1\nprint(n)\n")
    assertEquals(unsupported(augmented), Vector.empty)
    assert(intrinsics(augmented).intersect(SetFunctionality.intrinsics).isEmpty, intrinsics(augmented).toString)
    assertEquals(augmented.toBeExpression.expression, explicit.toBeExpression.expression)
    val printed = augmented.toBeExpression.toPythonCode
    Seq("return x | y", "n = n | 1", "n = n & 3", "n = n ^ 2", "n = n - step", "n = n - 1").foreach(line => assert(printed.contains(line), printed))
  }

  test("set algebra Java cannot write, symmetric differences and subset tests that reorder effects stay unsupported, with reasons") {
    Seq("print(len(a | b))", "b = a | b", "c = a | (a & b)", "for x in a - b:\n    print(x)").foreach(line =>
      assertEquals(reasons(s"a = {1}\nb = {2}\n$line\n"), Vector(UnsupportedReason.SetAlgebraPlacement), line))
    assertEquals(reasons("def joined(a: set[int], b: set[int]) -> set[int]:\n    return a | b\n"), Vector(UnsupportedReason.SetAlgebraPlacement))
    Seq("c = a ^ b", "a ^= b", "c = a.symmetric_difference(b)").foreach(line =>
      assertEquals(reasons(s"a = {1}\nb = {2}\n$line\n"), Vector(UnsupportedReason.SymmetricDifference), line))
    assert(reasons("def f() -> set[int]:\n    return {1}\na = {1}\nprint(f() <= a)\n").exists(_.english.contains("subset")))
    assert(reasons("a = {1}\nb = [1]\nc = a | b\n").nonEmpty)
    assert(reasons("a = {1}\nb = {2}\nprint(a < b)\n").nonEmpty)
  }

  test("Snap has no sets: writing set algebra fails with a reason") {
    val failure = intercept[ProgrammingConversionException](python("a = {1}\nb = a | {2}\nforward(len(b))\n").toBeExpression.toSnapXml)
    assertEquals(failure.diagnostic.kind, DiagnosticKind.Unsupported(UnsupportedReason.SnapCollections))
  }
}
