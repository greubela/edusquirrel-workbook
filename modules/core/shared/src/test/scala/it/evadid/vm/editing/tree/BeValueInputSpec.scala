package it.evadid.vm.editing.tree

import it.evadid.vm.BeProgram
import it.evadid.vm.code.controlStructures.BeRepeatNr
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, StringLiteral}
import it.evadid.vm.types.BeChildRole.{BodySequence, ExpressionInSequence, FunctionParameter, ValueInAssignment}
import munit.FunSuite
import it.evadid.vm.code.abstractions.BeExpression

class BeValueInputSpec extends FunSuite {
  private def value(text: String) = BeUseValue(BeDataValueLiteral(text), None)

  private def variable(name: String, kind: BeDataType) = BeDefineVariable(BeEntityName.fromUniversalNameInParts(name), kind)

  private def program(items: BeExpression*) =
    BeProgram(BeStartProgram(Some(BeSequence.optionalBody(items.toList))))

  private val first = BeNodePath.root / BodySequence(0) / ExpressionInSequence(0)

  test("repeat counts and assignments are value positions with the declared type") {
    val count = first / ExpressionInSequence(0)
    val repeated = program(BeRepeatNr.times(3, BeSequence.optionalBody(Nil)))
    assert(BeValueInput.isValuePosition(repeated, count))
    assertEquals(BeValueInput.expectedType(repeated, count), BeDataType.Int)
    val target = variable("enabled", BeDataType.Boolean)
    val assigned = program(BeAssignVariable(target, value("false")))
    val rhs = first / ValueInAssignment
    assert(BeValueInput.isValuePosition(assigned, rhs))
    assertEquals(BeValueInput.expectedType(assigned, rhs), BeDataType.Boolean)
    assert(!BeValueInput.isValuePosition(assigned, first))
    assertEquals(BeValueInput.expectedType(assigned, first / FunctionParameter(99)), BeDataType.AnyType)
  }

  test("typed literal inputs normalize booleans and dates but preserve text whitespace") {
    val cases = Seq(
      (BeDataType.Boolean, " TRUE ", "true"),
      (BeDataType.Date, " 2024-05-01 ", "2024-05-01"),
      (BeDataType.String, "  hello world  ", "  hello world  "),
      (BeDataType.Int, " 12 ", "12"))
    cases.foreach { (kind, input, expected) =>
      assertEquals(BeValueInput.parse(BeProgram.empty, kind, input), Right(value(expected)))
    }
    assertEquals(BeValueInput.kind(BeDataType.Date), BeValueInput.Kind.Date)
    assertEquals(BeValueInput.kind(BeDataType.String), BeValueInput.Kind.Text)
    assertEquals(BeValueInput.kind(BeDataType.Boolean), BeValueInput.Kind.Boolean)
    assertEquals(BeValueInput.kind(BeDataType.AnyType), BeValueInput.Kind.AnyValue)
    assert(BeValueInput.parse(BeProgram.empty, BeDataType.Int, "2.5").isLeft)
    assert(BeValueInput.parse(BeProgram.empty, BeDataType.Date, "not a date").isLeft)
    assert(BeValueInput.parse(BeProgram.empty, BeDataType.Boolean, "").isLeft)
  }

  test("folded text stays a quoted literal of its text, its quotes escaped and digits still text") {
    assertEquals(BeValueInput.parse(BeProgram.empty, BeDataType.String, """"a\"" + "b""""), Right(value(StringLiteral.quote("a\"b"))))
    assertEquals(BeValueInput.parse(BeProgram.empty, BeDataType.String, "str(1 + 2)"), Right(value(StringLiteral.quote("3"))))
  }

  test("unions accept any member literal and reject values fitting none") {
    val union = BeDataType.BeUnionAllowedTypes(Set(BeDataType.Boolean, BeDataType.Int))
    assert(BeValueInput.parse(BeProgram.empty, union, "12").isRight)
    assert(BeValueInput.parse(BeProgram.empty, union, "false").isRight)
    assert(BeValueInput.parse(BeProgram.empty, union, "not valid").isLeft)
  }

  test("declared function parameters are recognized and unknown names rejected") {
    val parameter = variable("distance", BeDataType.Numeric)
    val function = BeDefineFunction(List(parameter), None, BeSequence.optionalBody(Nil),
      BeDefineFunction.functionInfo(BeEntityName.fromUniversalNameInParts("draw")))
    assert(BeValueInput.parse(program(function), BeDataType.Numeric, "distance").isRight)
    assert(BeValueInput.parse(BeProgram.empty, BeDataType.Numeric, "distance").isLeft)
    val assigned = program(BeAssignVariable(parameter, value("10")))
    assert(BeValueInput.parse(assigned, BeDataType.Numeric, "distance").isRight)
  }

  test("updating a literal preserves its context and missing paths return rejection") {
    val context = variable("length", BeDataType.Int)
    val original = program(BeUseValue(BeDataValueLiteral("3"), Some(context)))
    assertEquals(BeValueInput.expectedType(original, first), BeDataType.Int)
    val updated = BeValueInput.update(original, first, "4").toOption.get
    assertEquals(BeProgramEditing.find(updated, first), Some(BeUseValue(BeDataValueLiteral("4"), Some(context))))
    assert(BeValueInput.update(original, first / FunctionParameter(99), "4").isLeft)
    assertEquals(BeValueInput.textAt(original, first / FunctionParameter(99)), None)
  }
}
