package it.evadid.vm


import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName

case class BeProgram(fullProgram: BeExpression) {
  override val toString: String = s"BeProgram($fullProgram)"
}

object BeProgram {
  /** Reserved source name of the `number`th Snap script without a startup hat (counted from 1):
    * `unused_code`, `unused_code_2`, … in Python and `unusedCode`, `unusedCode2`, … in Java.
    */
  def unusedCodeName(number: Int): BeEntityName =
    BeEntityName.fromUniversalNameInParts(if number == 1 then "unused_code" else s"unused_code_$number")

  /** Java's `unusedCode2` reads back as `unused_code2`, so the separator before the number is optional. */
  private val UnusedCodeUniversalName = "unused_code(?:_?[0-9]+)?".r

  /** Whether a universal (snake case) name is reserved for a script without a startup hat. */
  def isUnusedCodeName(universalName: String): Boolean = UnusedCodeUniversalName.matches(universalName)

  def isUnusedCode(function: BeDefineFunction): Boolean =
    isUnusedCodeName(function.universalName)

  /** `expression` and its descendants, depth first in source order, without the unused code (scripts without a
    * startup hat, [[isUnusedCode]]): what can run. Static checks of what a program does judge only this code.
    */
  def usedCode(expression: BeExpression): Vector[BeExpression] = expression match {
    case function: BeDefineFunction if isUnusedCode(function) => Vector.empty
    case other => other +: other.children.flatMap(usedCode)
  }

  lazy val empty: BeProgram = BeProgram(BeStartProgram(BeExpression.pass))

  def miniProgramExpression(): BeExpression = {
    val forwardName: BeEntityName = BeEntityName.fromMapInCodeNotation(Map(AppLanguage.German -> "vorwärts", AppLanguage.English -> "forward"))

    val distanceName: BeEntityName = BeEntityName.fromMapInCodeNotation(Map(AppLanguage.German -> "distanz", AppLanguage.English -> "distance"))

    val parameter: BeDefineVariable = BeDefineVariable(distanceName, BeDataType.Numeric)

    val forwardFunc = BeDefineFunction(
      List(parameter), None, BeExpression.pass, BeDefineFunction.functionInfo(forwardName)
    )

    BeStartProgram(
      BeSequence.optionalBody(
        List[BeExpression](
          BeFunctionCall.fromDefinition(
            forwardFunc,
            Map(parameter -> BeUseValue(BeDataValueLiteral("100"), Some(parameter)))
          ),
          BeFunctionCall.fromDefinition(
            forwardFunc,
            Map(parameter -> BeUseValue(BeDataValueLiteral("100"), Some(parameter)))
          )
        )
      )
    )
  }

  def miniProgram(): BeProgram =
    BeProgram(miniProgramExpression())

}
