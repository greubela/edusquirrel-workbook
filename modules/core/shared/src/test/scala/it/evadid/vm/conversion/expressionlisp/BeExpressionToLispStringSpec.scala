package it.evadid.vm.conversion.expressionlisp

import it.evadid.core.datastructures.language.AppLanguage.{English, Lisp}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import munit.FunSuite

class BeExpressionToLispStringSpec extends FunSuite {
  private val lispPrinter = BeExpressionToLispString(English, skipUnparsable = false)
  private def print(expression: BeExpression): String = lispPrinter.forExpression(expression)
  private def literal(text: String) = BeUseValue(BeDataValueLiteral(text), None)
  private val variable = BeDefineVariable(BeEntityName.fromUniversalNameInParts("step_size"), BeDataType.Int)
  private val one = literal("1")
  private val body = BeSequence.optionalBody(List(BeReturn(Some(one))))

  test("literals, references, assignments and optional initializers retain their values") {
    assertEquals(print(one), "1")
    assertEquals(print(BeUseValue(BeDataValueUnit(), None)), "nil")
    assertEquals(print(BeUseValue(BeUseValueReference(variable), None)), "step_size")
    assertEquals(print(variable), "(defparameter step_size nil)")
    assertEquals(print(variable.copy(initValue = Some(one))), "(defparameter step_size 1)")
    assertEquals(print(BeAssignVariable(variable, one)), "(setf step_size 1)")
    assertEquals(print(BeReturn(None)), "(return nil)")
    assertEquals(print(BeReturn(Some(one))), "(return 1)")
  }

  test("empty and populated startup bodies and nested sequences are balanced") {
    assertEquals(print(BeStartProgram()), "(progn)")
    assertEquals(print(BeExpression.pass), "(progn)")
    assertEquals(print(BeStartProgram(Some(body))), "(progn\n    (return 1)\n)")
    assertEquals(print(BeRepeatNr.times(3, body)), "(dotimes (_ 3) (progn\n    (return 1)\n))")
    assertEquals(print(BeWhile(BeSequence.optionalBody(List(literal("t"))), body)),
      "(loop while (progn\n    t\n) do (progn\n    (return 1)\n))")
    val conditional = print(BeIfElse(BeSequence.optionalBody(List(literal("t"))), body, BeExpression.pass))
    assert(conditional.startsWith("(if (progn    t)\n"), conditional)
    assert(conditional.contains("(return 1)"), conditional)
    assertEquals(conditional.count(_ == '('), conditional.count(_ == ')'))
  }

  test("function and class definitions and free calls use canonical names") {
    val function = BeDefineFunction(Nil, None, body, BeDefineFunction.functionInfo(BeEntityName.fromUniversalNameInParts("draw_line")))
    assertEquals(print(function), "(defun draw_line () (progn\n    (return 1)\n))")
    assertEquals(print(BeFunctionCall.fromDefinition(function, Map.empty)), "(draw_line )")
    assertEquals(print(BeDefineClass(BeEntityName.fromUniversalNameInParts("shape"), Nil, Nil)), "(defclass shape () ())")
  }

  test("unparsable source is preserved or explicitly skipped, unsupported source stays visible") {
    val broken = BeExpressionUnparsable("(unfinished", "missing parenthesis", Some(Lisp))
    assertEquals(print(broken), "(unfinished")
    assertEquals(BeExpressionToLispString(English, skipUnparsable = true).forExpression(broken), "nil")
    assertEquals(print(BeExpressionUnsupported("(special-form)", Some(Lisp))), "(special-form)")
  }
}
