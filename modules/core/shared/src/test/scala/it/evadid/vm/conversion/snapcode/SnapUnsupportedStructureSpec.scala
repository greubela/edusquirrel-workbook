package it.evadid.vm.conversion.snapcode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionSignature}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.code.others.BeReturn
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import munit.FunSuite

class SnapUnsupportedStructureSpec extends FunSuite {
  private val broken = BeExpressionUnsupported("unsupported value")
  private val one = BeUseValue(BeDataValueLiteral("1"), None)
  private val truth = BeSequence.conditionalBody(List(BeUseValue(BeDataValueLiteral("True"), None)))
  private val badCondition = BeSequence.conditionalBody(List(broken))
  private val badBody = BeSequence.optionalBody(List(broken))
  private val empty = BeExpression.pass
  private val counter = BeDefineVariable(BeEntityName.fromCodeString("i"), BeDataType.Int)

  test("unsupported conditions, loop bounds and nested bodies prevent partial Snap conversion") {
    val cases = Seq(
      BeIfElse(badCondition, empty, empty), BeIfElse(truth, badBody, empty), BeIfElse(truth, empty, badBody),
      BeWhile(badCondition, empty), BeWhile(truth, badBody), BeRepeatNr(broken, empty),
      BeFor(counter, broken, one, empty), BeFor(counter, one, broken, empty), BeFor(counter, one, one, badBody),
      BeReturn(Some(broken)))
    cases.foreach { expression =>
      assert(!SnapControlFlow.containsSupportedStatement(expression), expression.toString)
      assert(SnapControlFlow.describeUnsupportedStatement(expression).nonEmpty, expression.toString)
    }
    assert(SnapControlFlow.containsSupportedStatement(BeReturn(None)))
    assertEquals(SnapControlFlow.describeUnsupportedStatement(BeReturn(None)), None)
  }

  test("a function with a value-return must declare a result even inside control structures") {
    val body = BeSequence.optionalBody(List(BeRepeatNr.times(2, BeSequence.optionalBody(List(BeReturn(Some(one)))))))
    val name = BeEntityName.fromCodeString("compute")
    val function = BeFunctionSignature.function(name, Nil).defined(body)
    val problem = SnapControlFlow.describeUnsupportedStatement(function).get
    assert(problem.contains("returns a value"), problem)
    val typed = function.copy(signature = function.signature.copy(output = Some(counter)))
    assertEquals(SnapControlFlow.describeUnsupportedStatement(typed), None)
  }

  test("unsupported source diagnostics use bounded previews while preserving short text") {
    assertEquals(SnapControlFlow.describeUnsupportedStatement(BeExpressionUnparsable(" bad ", UnsupportedReason.Unreadable)), Some("bad"))
    val preview = SnapControlFlow.describeUnsupportedStatement(BeExpressionUnparsable("x" * 100, UnsupportedReason.Unreadable)).get
    assertEquals(preview, "x" * 37 + "...")
  }
}
