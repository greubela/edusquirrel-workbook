package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.types.BeDataType.{AnyType, Boolean => BooleanType, Numeric => NumericType, String => StringType}

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}

/** Module 5: the core library, which every program has: the shared operators and built-in functions (`str`, `int`,
  * `abs`, `max`, `print`, …), always available. How each language writes them is [[IntrinsicSpellings]].
  */
private[vm] object CoreLibrary {

  type NamedFunction = (String, BeFunctionSignature)

  private def unaryOperatorDefinition(
      symbol: String,
      operandType: BeDataType,
      resultType: BeDataType
  ): NamedFunction = {
    val parameters =
      List(BeDefineVariable(BeEntityName.fromUniversalNameInParts("value"), operandType))
    val output = Some(
      BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), resultType)
    )
    val function = BeFunctionSignature(BeFunctionKind.Operator(BeEntityName.fromLiteral(symbol), 0), parameters, output)
    symbol -> function
  }

  private def binaryOperatorDefinition(
      symbol: String,
      leftType: BeDataType,
      rightType: BeDataType,
      resultType: BeDataType
  ): NamedFunction = {
    val parameters = List(
      BeDefineVariable(BeEntityName.fromUniversalNameInParts("left"), leftType),
      BeDefineVariable(BeEntityName.fromUniversalNameInParts("right"), rightType)
    )
    val output = Some(
      BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), resultType)
    )
    val function = BeFunctionSignature(BeFunctionKind.Operator(BeEntityName.fromLiteral(symbol), 1), parameters, output)
    symbol -> function
  }

  private def builtinFunctionDefinition(
      name: String,
      parameters: List[(String, BeDataType)],
      returnType: Option[BeDataType],
      intrinsic: Option[BeIntrinsic] = None
  ): NamedFunction = {
    val inputs = parameters.map { case (paramName, dataType) =>
      BeDefineVariable(BeEntityName.fromUniversalNameInParts(paramName), dataType)
    }
    val output = returnType.map(dataType =>
      BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), dataType)
    )
    val shared = intrinsic.filter(SystemIntrinsics.sharedName.contains).map(SystemIntrinsics.nameOf)
      .getOrElse(BeEntityName.fromUniversalNameInParts(name))
    name -> BeFunctionSignature.function(shared, inputs, output, intrinsic)
  }

  val operatorDefinitionsWithSymbols: List[NamedFunction] = {
    val arithmeticOperators = List(
      binaryOperatorDefinition("+", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("+", StringType, StringType, StringType),
      binaryOperatorDefinition("+", StringType, AnyType, StringType),
      binaryOperatorDefinition("+", AnyType, StringType, StringType),
      binaryOperatorDefinition("-", NumericType, NumericType, NumericType),
      unaryOperatorDefinition("-", NumericType, NumericType),
      unaryOperatorDefinition("+", NumericType, NumericType),
      binaryOperatorDefinition("*", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("*", StringType, BeDataType.Int, StringType),
      binaryOperatorDefinition("*", BeDataType.Int, StringType, StringType),
      binaryOperatorDefinition("/", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("//", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("%", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("fmod", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("**", NumericType, NumericType, NumericType)
    )

    // TODO: Add matrix multiplication (@) when a matrix/list data type is available.

    val comparisonOperators = List(
      binaryOperatorDefinition("<", StringType, StringType, BooleanType),
      binaryOperatorDefinition("<=", StringType, StringType, BooleanType),
      binaryOperatorDefinition(">", StringType, StringType, BooleanType),
      binaryOperatorDefinition(">=", StringType, StringType, BooleanType),
      binaryOperatorDefinition("<", NumericType, NumericType, BooleanType),
      binaryOperatorDefinition("<=", NumericType, NumericType, BooleanType),
      binaryOperatorDefinition(">", NumericType, NumericType, BooleanType),
      binaryOperatorDefinition(">=", NumericType, NumericType, BooleanType),
      binaryOperatorDefinition("==", AnyType, AnyType, BooleanType),
      binaryOperatorDefinition("!=", AnyType, AnyType, BooleanType)
    )

    val bitwiseOperators = List(
      binaryOperatorDefinition("&", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("|", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("^", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("<<", NumericType, NumericType, NumericType),
      binaryOperatorDefinition(">>", NumericType, NumericType, NumericType),
      unaryOperatorDefinition("~", NumericType, NumericType)
    )

    val booleanOperators = List(
      binaryOperatorDefinition("and", BooleanType, BooleanType, BooleanType),
      binaryOperatorDefinition("or", BooleanType, BooleanType, BooleanType),
      unaryOperatorDefinition("not", BooleanType, BooleanType)
    )

    val identityOperators = List(
      binaryOperatorDefinition("is", AnyType, AnyType, BooleanType),
      binaryOperatorDefinition("is not", AnyType, AnyType, BooleanType)
    )

    // TODO: Add membership operators (in / not in) once collection data types such as lists become available.

    val integers = List("+", "-", "*", "//", "%", "fmod", "&", "|", "^", "<<", ">>")
      .map(binaryOperatorDefinition(_, BeDataType.Int, BeDataType.Int, BeDataType.Int)) ++
      List("+", "-", "~").map(unaryOperatorDefinition(_, BeDataType.Int, BeDataType.Int))
    integers ++ arithmeticOperators ++ comparisonOperators ++ bitwiseOperators ++ booleanOperators ++ identityOperators
  }

  /** The conversions and numeric functions, by the names Python gives them (`str`, `abs`), which its binder reads. */
  val namedFunctions: List[NamedFunction] = List(
    builtinFunctionDefinition("str", List("value" -> AnyType), Some(StringType), Some(BeIntrinsic.ToText)),
    builtinFunctionDefinition("int", List("value" -> AnyType), Some(BeDataType.Int), Some(BeIntrinsic.ToInteger)),
    builtinFunctionDefinition("float", List("value" -> AnyType), Some(NumericType), Some(BeIntrinsic.ToNumber)),
    builtinFunctionDefinition("bool", List("value" -> AnyType), Some(BooleanType), Some(BeIntrinsic.ToBoolean)),
    builtinFunctionDefinition("abs", List("value" -> NumericType), Some(NumericType), Some(BeIntrinsic.Absolute)),
    builtinFunctionDefinition("max", List("first" -> NumericType, "second" -> NumericType), Some(NumericType), Some(BeIntrinsic.Maximum)),
    builtinFunctionDefinition("min", List("first" -> NumericType, "second" -> NumericType), Some(NumericType), Some(BeIntrinsic.Minimum)),
    builtinFunctionDefinition("sqrt", List("value" -> NumericType), Some(NumericType), Some(BeIntrinsic.SquareRoot)),
    builtinFunctionDefinition("random", Nil, Some(NumericType), Some(BeIntrinsic.Random)),
    builtinFunctionDefinition("fetch_text", List("url" -> StringType), Some(StringType), Some(BeIntrinsic.FetchText))
  )

  private val standardFunctions: List[NamedFunction] = namedFunctions ++ SystemIntrinsics.sharedName.toList.map((intrinsic, name) =>
    builtinFunctionDefinition(name, List("value" -> AnyType), Some(BeDataType.Unit), Some(intrinsic)))

  lazy val builtinFunctionDefinitions: List[NamedFunction] = standardFunctions ++ IntrinsicSpellings.themes.flatMap(_.definitions).toList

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

  private lazy val namesByIntrinsic: Map[BeIntrinsic, String] =
    builtinFunctionDefinitions.reverse.flatMap((name, function) => function.intrinsic.map(_ -> name)).toMap

  /** The name a call of the built-in `intrinsic` has in the neutral layer (`sqrt`, `text_split`). */
  def nameOf(intrinsic: BeIntrinsic): String = namesByIntrinsic(intrinsic)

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
