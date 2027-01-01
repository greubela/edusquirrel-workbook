package it.evadid.vm.conversion.binding

import it.evadid.vm.code.defining.BeFunctionKind
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.state.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeExpressionUnparsable}
import it.evadid.vm.code.usage.*
import munit.FunSuite

class PythonObjectConversionSpec extends FunSuite {
  val source =
    """class Counter:
      |    def __init__(self, initial: float):
      |        self.value = initial
      |    def read(self) -> float:
      |        return self.value
      |    def next(self) -> float:
      |        return self.read()
      |    @staticmethod
      |    def zero() -> float:
      |        return 0
      |counter = Counter(3)
      |counter.value = 7
      |result = counter.next()
      |zero = Counter.zero()
      |""".stripMargin

  def nodes(expression: BeExpression): Seq[BeExpression] = expression.subtree

  test("Python binds constructors, fields, receivers and static calls without source placeholders") {
    val state = ProgrammingState.fromRaw(source, Python).toBeExpression
    val all = nodes(state.expression)
    assert(!all.exists(value => value.isInstanceOf[BeExpressionUnsupported] || value.isInstanceOf[BeExpressionUnparsable]), state)
    val targets = all.collect { case call: BeFunctionCall => call.signature.kind }
    assert(targets.exists(_.isInstanceOf[BeFunctionKind.Constructor]))
    assert(targets.count(_.isInstanceOf[BeFunctionKind.Method]) == 2)
    assert(targets.exists(_.isInstanceOf[BeFunctionKind.StaticMethod]))
    assertEquals(all.count(_.isInstanceOf[BeAssignMember]), 2)
    val normalized = state.toPythonState
    assertEquals(normalized.toBeExpression.toPythonState, normalized)
    assert(normalized.toPythonCode.contains("self.value = initial"), normalized.toPythonCode)
    assert(normalized.toPythonCode.contains("counter.next()"), normalized.toPythonCode)
    intercept[Exception](state.toSnapXml)
  }

  test("inheritance and unknown decorators are retained explicitly instead of silently discarded") {
    for code <- Seq("class Derived(Base):\n    pass\n", "class Decorated:\n    @custom\n    def method(self):\n        pass\n") do {
      val all = nodes(ProgrammingState.fromRaw(code, Python).toBeExpression.expression)
      assert(all.exists(_.isInstanceOf[BeExpressionUnsupported]), code)
    }
  }
}
