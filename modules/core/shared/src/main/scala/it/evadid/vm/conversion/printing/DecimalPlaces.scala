package it.evadid.vm.conversion.printing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeReturn
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.parsed.DefaultDefinitions
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Whole numbers where the program holds decimal numbers, written as decimals: `x: float = 3.0`, `f(float(n))`.
  *
  * A `Numeric` variable, attribute, parameter or result holds decimal numbers. Java's `double` turns a whole number
  * into one on its own; Python keeps a value's own type whatever the annotation says, so its printer makes the
  * conversion explicit, and both languages print `3.0`.
  */
object DecimalPlaces {
  def explicit(expression: BeExpression): BeExpression = rewrite(expression, None)

  private def rewrite(expression: BeExpression, result: Option[BeDataType]): BeExpression = BeExpression.rewritten(expression) {
    case function: BeDefineFunction =>
      function.copy(body = rewrite(function.body, function.outputs.map(_.variableType)).asInstanceOf[BeSequence])
    case BeReturn(Some(value)) if result.contains(BeDataType.Numeric) => BeReturn(Some(decimal(rewrite(value, result))))
    case BeAssignVariable(target, value) if target.variableType == BeDataType.Numeric => BeAssignVariable(target, decimal(rewrite(value, result)))
    case BeAssignMember(receiver, member, value) if member.variableType == BeDataType.Numeric =>
      BeAssignMember(rewrite(receiver, result), member, decimal(rewrite(value, result)))
    case variable @ BeDefineVariable(_, BeDataType.Numeric, Some(value), _) => variable.copy(initValue = Some(decimal(rewrite(value, result))))
    // Calls of the program's own functions; built-ins and operators take whole numbers as they are.
    case call: BeFunctionCall if !call.isOperator && call.funcDef.intrinsic.isEmpty && call.funcDef.inputs.exists(_.variableType == BeDataType.Numeric) =>
      call.copy(parameterValueMap = call.parameterValueMap.map((parameter, value) =>
        parameter -> (if parameter.variableType == BeDataType.Numeric then decimal(rewrite(value, result)) else rewrite(value, result))))
  }

  /** A whole number as a decimal: a literal with `.0`, any other value converted with `float(...)`. */
  private def decimal(value: BeExpression): BeExpression =
    if value.staticInformationExpression.staticType != BeDataType.Int then value
    else value match {
      case BeUseValue(BeDataValueLiteral(raw), context) => BeUseValue(BeDataValueLiteral(raw.trim + ".0"), context)
      case other =>
        val toNumber = DefaultDefinitions.builtinFunctionsByName("float")
        BeFunctionCall.fromDefinition(toNumber, Map(toNumber.inputs.head -> other))
    }
}
