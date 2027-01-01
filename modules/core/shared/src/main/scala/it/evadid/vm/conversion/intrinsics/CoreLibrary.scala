package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.types.BeDataType
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}

/** Module 5: the core library, which every program has: the shared operators and built-in functions (`str`, `int`,
  * `abs`, `max`, `print`, …), always available, of [[SharedOperations]].
  */
private[vm] object CoreLibrary {

  type NamedFunction = (String, BeFunctionSignature)

  /** The operators by symbol. */
  lazy val operatorDefinitionsWithSymbols: List[NamedFunction] = SharedOperations.operatorSignatures.toList

  /** The built-in functions by the names the neutral layer gives them (`sqrt`, `text_split`). */
  lazy val builtinFunctionDefinitions: List[NamedFunction] = SharedOperations.builtIns.toList.map((_, definition) => definition.universalName -> definition)

  /** The first definition of the binary operator `symbol`. */
  def operator(symbol: String): Option[BeFunctionSignature] =
    operatorDefinitionsWithSymbols.collectFirst { case (`symbol`, function) if function.inputs.size == 2 => function }

  /** `left symbol right` by [[operator]]. */
  def operation(symbol: String, left: BeExpression, right: BeExpression): Option[BeExpression] =
    operator(symbol).map(BeFunctionCall(_, List(left, right)))

  lazy val builtinFunctionsByName: Map[String, BeFunctionSignature] =
    builtinFunctionDefinitions.foldLeft(Map.empty[String, BeFunctionSignature]) { case (acc, (name, function)) =>
      acc.updated(name, function)
    }

  private lazy val byIntrinsic: Map[BeIntrinsic, BeFunctionSignature] = SharedOperations.builtIns.toMap

  /** The signature of the built-in `intrinsic`, which is the same for every call. */
  def definition(intrinsic: BeIntrinsic): BeFunctionSignature = byIntrinsic(intrinsic)

  /** The name a call of the built-in `intrinsic` has in the neutral layer. */
  def nameOf(intrinsic: BeIntrinsic): String = definition(intrinsic).universalName

  /** Integer powers have a statically nonnegative whole exponent; other powers retain decimal semantics. */
  def specializedOperator(symbol: String, function: BeFunctionSignature, arguments: Seq[BeExpression]): BeFunctionSignature =
    if symbol == "**" && arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) && arguments.lift(1).flatMap(BeUseValue.wholeNumber).exists(_ >= 0) then function.copy(inputs = function.inputs.map(_.copy(variableType = BeDataType.Int)),
      output = function.output.map(_.copy(variableType = BeDataType.Int))) else function

  /** Integer-preserving numeric functions keep the operand type, just as their real APIs do. */
  def specialized(function: BeFunctionSignature, arguments: Seq[BeExpression]): BeFunctionSignature =
    if function.intrinsic.exists(MathIntrinsics.integerPreserving) && arguments.nonEmpty &&
      arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) then
      function.copy(inputs = function.inputs.map(_.copy(variableType = BeDataType.Int)),
        output = function.output.map(_.copy(variableType = BeDataType.Int)))
    else function
}
