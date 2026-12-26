package it.evadid.vm.conversion.layer

import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.layer.PatternId
import it.evadid.vm.conversion.javacode.{JavaAssignment, JavaClassDef, JavaFrontend, JavaMethodDef}
import it.evadid.vm.conversion.layer.AppliedPattern
import munit.FunSuite

class OriginSpec extends FunSuite {
  private val text = "class Main {\n  void run() {\n    x += 2;\n  }\n}"

  test("read nodes name their module and span; nodes a step creates keep the origin they replace") {
    val parsed = JavaFrontend.parse(JavaFrontend.single(text)).toOption.get.program.classDefinitions.head
    assertEquals(parsed.origin.module, JavaFrontend.module)
    val normalized = Pipelines.java.normalized(JavaFrontend.single(text)).toOption.get.program.classDefinitions.head
    val owner = normalized.statements.collect { case owner: JavaClassDef[?] => owner }.head
    val run = owner.members.collect { case method: JavaMethodDef[?] => method }.head
    val assignment = run.body.get.statements.collect { case assignment: JavaAssignment[?] => assignment }.head
    assertEquals(assignment.origin.span.text(text), "x += 2;")
    assertEquals(assignment.origin match {
      case Origin.Replaced(by, Origin.Source(module, _)) => (by, module)
      case other => fail(s"unexpected $other")
    }, (PatternId("java-compound-assignment"), JavaFrontend.module))
  }

  test("applied patterns are located in their module") {
    val result = Pipelines.java.normalized(JavaFrontend.single(text))
    val applied = AppliedPattern.from(result.warnings).filter(_.patternId == PatternId("java-compound-assignment"))
    assertEquals(applied.map(pattern => (pattern.location.map(_.module), pattern.span.map(_.text(text)))), Vector((Some(JavaFrontend.module), Some("x += 2;"))))
    assert(result.warnings.flatMap(_.diagnostics).forall(_.kind.isInstanceOf[DiagnosticKind.AppliedPattern]))
  }
}
