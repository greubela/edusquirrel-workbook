package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.types.BeDataType.{AnyType, Boolean => BooleanType, Numeric => NumericType, String => StringType}

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Module 5: the core library, which every program has: the shared operators and built-in functions (`str`, `int`,
  * `abs`, `max`, `print`, …), always available, like any library a dependency ([[dependency]]). How each language writes
  * them is [[IntrinsicSpellings]].
  */
private[vm] object CoreLibrary {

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
    val functionInfo = BeDefineFunction.functionInfo(SystemIntrinsics.named(name).map(_.name)
      .getOrElse(BeEntityName.fromUniversalNameInParts(name)))
    val function = BeDefineFunction(inputs, output, BeExpression.pass, functionInfo, intrinsic)
    name -> function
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

  private val standardFunctions: List[NamedFunction] = List(
    builtinFunctionDefinition("str", List("value" -> AnyType), Some(StringType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToText)),
    builtinFunctionDefinition("int", List("value" -> AnyType), Some(BeDataType.Int), Some(it.evadid.vm.code.defining.BeIntrinsic.ToInteger)),
    builtinFunctionDefinition("float", List("value" -> AnyType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToNumber)),
    builtinFunctionDefinition("bool", List("value" -> AnyType), Some(BooleanType), Some(it.evadid.vm.code.defining.BeIntrinsic.ToBoolean)),
    builtinFunctionDefinition("abs", List("value" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Absolute)),
    builtinFunctionDefinition("max", List("first" -> NumericType, "second" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Maximum)),
    builtinFunctionDefinition("min", List("first" -> NumericType, "second" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Minimum)),
    builtinFunctionDefinition("sqrt", List("value" -> NumericType), Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.SquareRoot)),
    builtinFunctionDefinition("random", Nil, Some(NumericType), Some(it.evadid.vm.code.defining.BeIntrinsic.Random)),
    builtinFunctionDefinition("print_to_err", List("value" -> AnyType), Some(BeDataType.Unit), Some(it.evadid.vm.code.defining.BeIntrinsic.PrintErr)),
    builtinFunctionDefinition("print", List("value" -> AnyType), Some(BeDataType.Unit), Some(it.evadid.vm.code.defining.BeIntrinsic.Print)),
    builtinFunctionDefinition("print_inline", List("value" -> AnyType), Some(BeDataType.Unit), Some(it.evadid.vm.code.defining.BeIntrinsic.PrintInline)),
    builtinFunctionDefinition("print_inline_to_err", List("value" -> AnyType), Some(BeDataType.Unit), Some(it.evadid.vm.code.defining.BeIntrinsic.PrintInlineErr)),
    builtinFunctionDefinition("fetch_text", List("url" -> StringType), Some(StringType), Some(it.evadid.vm.code.defining.BeIntrinsic.FetchText))
  )

  lazy val builtinFunctionDefinitions: List[NamedFunction] = standardFunctions ++ IntrinsicSpellings.themes.flatMap(_.definitions).toList

  val operatorDefinitions: List[BeDefineFunction] = operatorDefinitionsWithSymbols.map(_._2)

  lazy val operatorDefinitionsBySymbolAndArity: Map[(String, Int), BeDefineFunction] =
    operatorDefinitionsWithSymbols.foldLeft(Map.empty[(String, Int), BeDefineFunction]) { case (acc, (symbol, function)) =>
      acc.updated(symbol -> function.inputs.length, function)
    }

  lazy val builtinFunctionsByName: Map[String, BeDefineFunction] =
    builtinFunctionDefinitions.foldLeft(Map.empty[String, BeDefineFunction]) { case (acc, (name, function)) =>
      acc.updated(name, function)
    }

  /** Integer powers have a statically nonnegative whole exponent; other powers retain decimal semantics. */
  def specializedOperator(symbol: String, function: BeDefineFunction, arguments: Seq[BeExpression]): BeDefineFunction =
    if symbol == "**" && arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) && arguments.lift(1).exists {
      case it.evadid.vm.code.usage.BeUseValue(it.evadid.vm.types.BeDataValueLiteral(raw), _) => raw.toIntOption.exists(_ >= 0)
      case _ => false
    } then function.copy(inputs = function.inputs.map(_.copy(variableType = BeDataType.Int)),
      outputs = function.outputs.map(_.copy(variableType = BeDataType.Int))) else function

  /** Integer-preserving numeric functions keep the operand type, just as their real APIs do. */
  def specialized(function: BeDefineFunction, arguments: Seq[BeExpression]): BeDefineFunction =
    if function.intrinsic.exists(MathIntrinsics.integerPreserving) && arguments.nonEmpty &&
        arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) then
      function.copy(inputs = function.inputs.map(_.copy(variableType = BeDataType.Int)),
        outputs = function.outputs.map(_.copy(variableType = BeDataType.Int)))
    else function

  /** The core library as a dependency: always available, so states do not list it. */
  lazy val dependency: it.evadid.vm.code.defining.BeDependency = it.evadid.vm.code.defining.BeDependency(
      BeEntityName.fromLiteral("Core"), Map.empty, definedFunctions = (operatorDefinitions ++ builtinFunctionsByName.values))
}

