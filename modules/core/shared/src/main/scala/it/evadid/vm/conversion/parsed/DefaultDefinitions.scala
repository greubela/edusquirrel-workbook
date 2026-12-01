package it.evadid.vm.conversion.parsed

import it.evadid.vm.types.BeDataType.{AnyType, Boolean => BooleanType, Int => IntType, Numeric => NumericType, String => StringType}

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.naming.{BeEntityName, KnownBeEntityNames}
import it.evadid.vm.types.BeDataType

object DefaultDefinitions {

  type NamedFunction = (String, BeDefineFunction)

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
    val function = BeDefineFunction(parameters, output, BeExpression.pass, BeDefineFunction.operatorInfo(symbol, 0))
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
    val function = BeDefineFunction(parameters, output, BeExpression.pass, BeDefineFunction.operatorInfo(symbol, 1))
    symbol -> function
  }

  private def builtinFunctionDefinition(
      name: String,
      parameters: List[(String, BeDataType)],
      returnType: Option[BeDataType],
      intrinsic: Option[it.evadid.vm.code.defining.BeIntrinsic] = None
  ): NamedFunction = {
    val inputs = parameters.map { case (paramName, dataType) =>
      BeDefineVariable(BeEntityName.fromUniversalNameInParts(paramName), dataType)
    }
    val output = returnType.map(dataType =>
      BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), dataType)
    )
    val functionInfo = BeDefineFunction.functionInfo(KnownBeEntityNames.resolveCanonicalNames(name)
      .getOrElse(BeEntityName.fromUniversalNameInParts(name)))
    val function = BeDefineFunction(inputs, output, BeExpression.pass, functionInfo, intrinsic)
    name -> function
  }

  val operatorDefinitionsWithSymbols: List[NamedFunction] = {
    // Whole numbers stay whole under + - * // % ** (an `int` in Python and Java); `/` always divides exactly.
    val wholeOperators = List("+", "-", "*", "//", "%", "**").map(symbol => binaryOperatorDefinition(symbol, IntType, IntType, IntType)) ++
      List(unaryOperatorDefinition("-", IntType, IntType), unaryOperatorDefinition("+", IntType, IntType))
    val arithmeticOperators = wholeOperators ++ List(
      binaryOperatorDefinition("+", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("+", StringType, StringType, StringType),
      binaryOperatorDefinition("+", StringType, AnyType, StringType),
      binaryOperatorDefinition("+", AnyType, StringType, StringType),
      binaryOperatorDefinition("-", NumericType, NumericType, NumericType),
      unaryOperatorDefinition("-", NumericType, NumericType),
      unaryOperatorDefinition("+", NumericType, NumericType),
      binaryOperatorDefinition("*", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("*", StringType, NumericType, StringType),
      binaryOperatorDefinition("*", NumericType, StringType, StringType),
      binaryOperatorDefinition("/", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("//", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("%", NumericType, NumericType, NumericType),
      binaryOperatorDefinition("quotient", NumericType, NumericType, NumericType),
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
      binaryOperatorDefinition("&", IntType, IntType, IntType),
      binaryOperatorDefinition("|", IntType, IntType, IntType),
      binaryOperatorDefinition("^", IntType, IntType, IntType),
      binaryOperatorDefinition("<<", IntType, IntType, IntType),
      binaryOperatorDefinition(">>", IntType, IntType, IntType),
      unaryOperatorDefinition("~", IntType, IntType)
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

    arithmeticOperators ++ comparisonOperators ++ bitwiseOperators ++ booleanOperators ++ identityOperators
  }

  val builtinFunctionDefinitions: List[NamedFunction] = List(
    builtinFunctionDefinition("str", List("value" -> AnyType), Some(StringType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToText)),
    builtinFunctionDefinition("int", List("value" -> AnyType), Some(IntType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToInteger)),
    builtinFunctionDefinition("float", List("value" -> AnyType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToNumber)),
    builtinFunctionDefinition("bool", List("value" -> AnyType), Some(BooleanType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToBoolean)),
    builtinFunctionDefinition("abs", List("value" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Absolute)),
    builtinFunctionDefinition("max", List("first" -> NumericType, "second" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Maximum)),
    builtinFunctionDefinition("min", List("first" -> NumericType, "second" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Minimum)),
    builtinFunctionDefinition("sqrt", List("value" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.SquareRoot)),
    builtinFunctionDefinition("random", Nil, Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Random)),
    // Python's own `round` rounds halves to even, so the shared rounding has a name of its own.
    builtinFunctionDefinition("round_half_up", List("value" -> NumericType), Some(IntType), Some(it.evadid.vm.code.defining.BeIntrinsic.RoundHalfUp)),
    builtinFunctionDefinition("pi", Nil, Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Pi)),
    builtinFunctionDefinition("randint", List("low" -> it.evadid.vm.types.BeDataType.Int, "high" -> it.evadid.vm.types.BeDataType.Int),
      Some(it.evadid.vm.types.BeDataType.Int),
      Some(it.evadid.vm.code.defining.BeIntrinsic.RandomInteger)),
    builtinFunctionDefinition("print_to_err", List("value" -> AnyType), Some(BeDataType.Unit), Some(it.evadid.vm.code.defining.BeIntrinsic.PrintErr)),
    builtinFunctionDefinition("print", List("value" -> AnyType), Some(BeDataType.Unit), Some(it.evadid.vm.code.defining.BeIntrinsic.Print)),
    builtinFunctionDefinition("fetch_text", List("url" -> StringType), Some(StringType), Some(it.evadid.vm.code.defining.BeIntrinsic.FetchText))
  )

  /** `abs`, `max` and `min` of whole numbers give a whole number, as in Python and Java. */
  lazy val wholeVariants: Map[it.evadid.vm.code.defining.BeIntrinsic, BeDefineFunction] = {
    import it.evadid.vm.code.defining.BeIntrinsic
    def whole(name: String, intrinsic: BeIntrinsic) = builtinFunctionsByName.get(name).map(definition => intrinsic -> definition.copy(
      inputs = definition.inputs.map(_.copy(variableType = IntType)), outputs = definition.outputs.map(_.copy(variableType = IntType))))
    Seq(whole("abs", BeIntrinsic.Absolute), whole("max", BeIntrinsic.Maximum), whole("min", BeIntrinsic.Minimum)).flatten.toMap
  }

  val operatorDefinitions: List[BeDefineFunction] = operatorDefinitionsWithSymbols.map(_._2)

  lazy val operatorDefinitionsBySymbolAndArity: Map[(String, Int), BeDefineFunction] =
    operatorDefinitionsWithSymbols.foldLeft(Map.empty[(String, Int), BeDefineFunction]) { case (acc, (symbol, function)) =>
      acc.updated(symbol -> function.inputs.length, function)
    }

  lazy val builtinFunctionsByName: Map[String, BeDefineFunction] =
    builtinFunctionDefinitions.foldLeft(Map.empty[String, BeDefineFunction]) { case (acc, (name, function)) =>
      acc.updated(name, function)
    }
}
