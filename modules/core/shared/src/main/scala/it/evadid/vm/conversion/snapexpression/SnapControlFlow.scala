package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.vm.state.snap.SnapTurtleCatalog

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.{BeControlStructure, BeExpression}
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeCallTarget, BeFunctionCall, BeUseValue}
import it.evadid.vm.modules.{ListFunctionality, SystemFunctionality}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference}
import it.evadid.vm.state.snap.SnapTurtleCatalog.SnapInputKind
import it.evadid.vm.conversion.intrinsics.TextIntrinsics

/**
  * Shared helpers for Snap control-flow blocks ↔ BeProgram AST mapping.
  */
object SnapControlFlow {

  // The supported Snap language blocks. Lists are in palette order; the sets classify selectors.

  val ControlSelectorOrder: Seq[String] = List("doRepeat", "doIf", "doIfElse", "doUntil", "doFor")
  val ControlSelectors: Set[String] = ControlSelectorOrder.toSet

  /** Variable commands in palette order; reading a variable is the `reportGetVar` reporter. */
  val VariableCommandOrder: Seq[String] = List("doSetVar", "doChangeVar")
  val VariableSelectors: Set[String] = VariableCommandOrder.toSet ++ Set("reportGetVar", "doDeclareVariables")

  val ArithmeticSelectorOrder: Seq[String] =
    List("reportVariadicSum", "reportDifference", "reportVariadicProduct", "reportQuotient", "reportModulus", "reportPower")
  val ArithmeticSelectors: Set[String] = ArithmeticSelectorOrder.toSet

  private val ComparisonAndLogicOrder: Seq[String] = List(
    "reportVariadicLessThan", "reportVariadicGreaterThan", "reportVariadicEquals", "reportVariadicLessThanOrEquals",
    "reportVariadicGreaterThanOrEquals", "reportVariadicNotEquals", "reportVariadicAnd", "reportVariadicOr", "reportNot")
  val ConditionSelectors: Set[String] = (ComparisonAndLogicOrder ++ Seq("reportTrue", "reportFalse", "reportBoolean")).toSet

  /** The operator blocks the palette offers; `true`/`false` come from the boolean block's menu. */
  val OperatorPaletteOrder: Seq[String] = ("reportBoolean" +: ArithmeticSelectorOrder) ++ ComparisonAndLogicOrder

  enum SnapReporterKind:
    case Variadic, Binary, Unary, Literal

  final case class SnapReporter(selector: String, kind: SnapReporterKind)

  val OperatorToSnapReporter: Map[String, SnapReporter] = Map(
    "<" -> SnapReporter("reportVariadicLessThan", SnapReporterKind.Variadic),
    ">" -> SnapReporter("reportVariadicGreaterThan", SnapReporterKind.Variadic),
    "==" -> SnapReporter("reportVariadicEquals", SnapReporterKind.Variadic),
    "<=" -> SnapReporter("reportVariadicLessThanOrEquals", SnapReporterKind.Variadic),
    ">=" -> SnapReporter("reportVariadicGreaterThanOrEquals", SnapReporterKind.Variadic),
    "!=" -> SnapReporter("reportVariadicNotEquals", SnapReporterKind.Variadic),
    "and" -> SnapReporter("reportVariadicAnd", SnapReporterKind.Variadic),
    "or" -> SnapReporter("reportVariadicOr", SnapReporterKind.Variadic),
    "not" -> SnapReporter("reportNot", SnapReporterKind.Unary),
    "+" -> SnapReporter("reportVariadicSum", SnapReporterKind.Variadic),
    "-" -> SnapReporter("reportDifference", SnapReporterKind.Binary),
    "*" -> SnapReporter("reportVariadicProduct", SnapReporterKind.Variadic),
    "/" -> SnapReporter("reportQuotient", SnapReporterKind.Binary),
    "%" -> SnapReporter("reportModulus", SnapReporterKind.Binary),
    "**" -> SnapReporter("reportPower", SnapReporterKind.Binary)
  )

  def passiveOperand(value: BeExpression): Boolean = value match {
    case BeUseValue(_: BeDataValueLiteral | _: BeUseValueReference, _) => true
    case call: BeFunctionCall if isNumberWidening(call) => passiveOperand(call.arguments.head)
    case call: BeFunctionCall if call.operatorSymbol.exists(OperatorToSnapReporter.contains) =>
      call.arguments.forall(passiveOperand)
    case _ => false
  }

  private def supportedOperator(call: BeFunctionCall): Boolean = {
    val symbol = call.funcDef.universalName
    OperatorToSnapReporter.contains(symbol) || symbol == "//" ||
      (symbol == "fmod" && call.arguments.size == 2 && passiveOperand(call.arguments.head))
  }

  def topLevelStatements(expression: BeExpression): List[BeExpression] =
    expression match
      case BeStartProgram(Some(sequence)) => sequence.body.toList
      case BeStartProgram(None) => Nil
      case seq: BeSequence => seq.body.toList
      case other => List(other)

  def hasSupportedStatements(expression: BeExpression): Boolean =
    hasSupportedStatements(expression, Map.empty)

  def hasSupportedStatements(expression: BeExpression, userFunctions: Map[String, Int]): Boolean =
    topLevelStatements(expression).exists(containsSupportedStatement(_, userFunctions))

  def containsSupportedStatement(expression: BeExpression): Boolean =
    containsSupportedStatement(expression, Map.empty)

  def containsSupportedStatement(expression: BeExpression, userFunctions: Map[String, Int]): Boolean =
    expression match
      case call: BeFunctionCall =>
        callProblems(call, userFunctions).isEmpty
      case assign: BeAssignVariable =>
        isSupportedAssignment(assign, userFunctions)
      case BeReturn(Some(value)) =>
        isSupportedArgument(value, userFunctions)
      case BeReturn(None) => true
      case _: BeUseValue => true
      case ifElse: BeIfElse =>
        isSupportedConditionSequence(ifElse.condition, userFunctions) &&
          bodyHasSupported(ifElse.thenBody, userFunctions) &&
          bodyHasSupported(ifElse.elseBody, userFunctions)
      case whileExpr: BeWhile =>
        isSupportedConditionSequence(whileExpr.condition, userFunctions) &&
          bodyHasSupported(whileExpr.body, userFunctions)
      case repeat: BeRepeatNr =>
        repeat.fixedAmount.forall(_ >= 0) && isSupportedValue(repeat.amount, userFunctions) && bodyHasSupported(repeat.body, userFunctions)
      case forExpr: BeFor =>
        isSupportedValue(forExpr.start, userFunctions) &&
          isSupportedValue(forExpr.end, userFunctions) &&
          bodyHasSupported(forExpr.body, userFunctions)
      case loop: BeForEach =>
        iteratesList(loop) && isSupportedValue(loop.collection, userFunctions) && bodyHasSupported(loop.body, userFunctions)
      case defn: BeDefineFunction =>
        bodyHasSupported(defn.body, userFunctions)
      case seq: BeSequence =>
        bodyHasSupported(seq, userFunctions)
      case _ => false

  def validateStatements(expressions: List[BeExpression]): Either[String, List[BeExpression]] =
    validateStatements(expressions, Map.empty)

  def validateStatements(expressions: List[BeExpression], userFunctions: Map[String, Int]): Either[String, List[BeExpression]] =
    if expressions.isEmpty then Right(Nil)
    else
      val problems = expressions.flatMap(describeUnsupportedStatement(_, userFunctions))
      if problems.nonEmpty then Left("Unsupported for blocks: " + problems.take(3).mkString(" | "))
      else Right(expressions)

  def describeUnsupportedStatement(expression: BeExpression): Option[String] =
    describeUnsupportedStatement(expression, Map.empty)

  def describeUnsupportedStatement(expression: BeExpression, userFunctions: Map[String, Int]): Option[String] =
    expression match
      case call: BeFunctionCall =>
        callProblems(call, userFunctions)
      case assign: BeAssignVariable =>
        if isSupportedAssignment(assign, userFunctions) then None
        else Some(s"${variableName(assign.target)} = ...")
      case BeReturn(Some(value)) =>
        if isSupportedArgument(value, userFunctions) then None
        else Some("return ...")
      case BeReturn(None) => None
      // A value standing alone: its reporter standing in the script (SnapReporters.renderStandingValue).
      case _: BeUseValue => None
      case variable: BeDefineVariable =>
        variable.initValue.flatMap(value => describeUnsupportedStatement(BeAssignVariable(variable, value), userFunctions))
      case ifElse: BeIfElse =>
        conditionProblems(ifElse.condition, userFunctions)
          .orElse(bodyProblems(ifElse.thenBody, userFunctions))
          .orElse(bodyProblems(ifElse.elseBody, userFunctions))
      case whileExpr: BeWhile =>
        conditionProblems(whileExpr.condition, userFunctions).orElse(bodyProblems(whileExpr.body, userFunctions))
      case repeat: BeRepeatNr =>
        if repeat.fixedAmount.exists(_ < 0) then Some("negative repeat count")
        else if !isSupportedValue(repeat.amount, userFunctions) then Some("repeat count")
        else bodyProblems(repeat.body, userFunctions)
      case forExpr: BeFor =>
        if !isSupportedValue(forExpr.start, userFunctions) || !isSupportedValue(forExpr.end, userFunctions) then Some("for range")
        else bodyProblems(forExpr.body, userFunctions)
      case loop: BeForEach =>
        if !iteratesList(loop) then Some("for each item of a set or dictionary")
        else if !isSupportedValue(loop.collection, userFunctions) then Some("for each list")
        else bodyProblems(loop.body, userFunctions)
      case defn: BeDefineFunction =>
        if BeProgram.isUnusedCode(defn) && (defn.inputs.nonEmpty || defn.outputs.exists(_.variableType != BeDataType.Unit)) then
          Some("unusedCode must have no parameters or return value")
        else if defn.outputs.isEmpty && returnsValue(defn.body) then
          Some(s"${defn.universalName} returns a value but declares no result type")
        else bodyProblems(defn.body, userFunctions)
      case seq: BeSequence =>
        bodyProblems(seq, userFunctions)
      case _: BeSingleLineComment => None
      case u: BeExpressionUnsupported =>
        Some(preview(u.originalSource))
      case u: BeExpressionUnparsable =>
        Some(preview(u.originalSource))
      case other =>
        Some(preview(other.getClass.getSimpleName.replace("Be", "")))

  /** A `return` with a value in this body, not counting nested definitions. */
  private def returnsValue(expression: BeExpression): Boolean = expression match {
    case BeReturn(Some(_)) => true
    case _: BeDefineFunction => false
    case sequence: BeSequence => sequence.body.exists(returnsValue)
    case structure: BeControlStructure => structure.allPossibleBodies.exists(returnsValue)
    case _ => false
  }

  def invertCondition(expression: BeExpression): BeExpression =
    expression match
      case BeUseValue(BeDataValueLiteral("True"), _) =>
        BeUseValue(BeDataValueLiteral("False"), None)
      case BeUseValue(BeDataValueLiteral("False"), _) =>
        BeUseValue(BeDataValueLiteral("True"), None)
      case call: BeFunctionCall if call.operatorSymbol.contains("not") =>
        call.parameterValueMap.values.headOption.getOrElse(BeExpression.pass)
      case other =>
        operatorCall("not", List(other))

  /** @param userFunctions the program's own functions (name -> arity); those returning a value are Snap reporters */
  def isSupportedCondition(expression: BeExpression, userFunctions: Map[String, Int] = Map.empty): Boolean =
    expression match
      case BeUseValue(BeUseValueReference(_), _) => true
      case BeUseValue(BeDataValueLiteral(value), _) =>
        value == "True" || value == "False" || value.forall(c => c.isDigit || c == '.' || c == '-')
      case call: BeFunctionCall =>
        call.funcDef.functionTypeInfo.funcType match
          case BeDefineFunction.Operator(_) =>
            supportedOperator(call) &&
              call.arguments.forall(arg => isSupportedCondition(arg, userFunctions) || isSupportedValue(arg, userFunctions))
          case _ =>
            isUserReporterCall(call, userFunctions) ||
              (ListFunctionality.isListOperation(call.funcDef) || TextIntrinsics.intrinsics.exists(call.funcDef.intrinsic.contains)) && isSupportedValue(call, userFunctions)
      case _ => false

  /** @param userFunctions the program's own functions (name -> arity); those returning a value are Snap reporters */
  def isSupportedValue(expression: BeExpression, userFunctions: Map[String, Int] = Map.empty): Boolean =
    expression match
      case BeUseValue(BeDataValueLiteral(_), _) => true
      case BeUseValue(BeUseValueReference(_), _) => true
      case call: BeFunctionCall =>
        call.funcDef.functionTypeInfo.funcType match
          case BeDefineFunction.Operator(_) =>
            supportedOperator(call) &&
              call.arguments.forall(isSupportedValue(_, userFunctions))
          // Library reporters such as `url` produce a value in Snap as well.
          case _ if isToText(call) || isNumberWidening(call) || isMathReporter(call) || TextIntrinsics.intrinsics.exists(call.funcDef.intrinsic.contains) => call.arguments.forall(isSupportedValue(_, userFunctions))
          case _ if ListFunctionality.isListOperation(call.funcDef) =>
            (!call.funcDef.intrinsic.exists(listCommands) || call.funcDef.intrinsic.contains(BeIntrinsic.ListRemoveAt)) && !call.funcDef.intrinsic.exists(listsWithoutBlocks) &&
              listInputs(call).forall(isSupportedValue(_, userFunctions))
          // The turtle's coordinates are Snap's `x position` and `y position` reporters.
          case _ if TurtleFunctionality.queryOf(call.funcDef).nonEmpty => call.arguments.isEmpty
          case _ =>
            isUserReporterCall(call, userFunctions) || call.funcDef.outputs.nonEmpty &&
              SnapTurtleCatalog.LibraryPrimitives.exists(_.pythonName == SnapExpressionSupport.pythonName(call)) &&
              call.arguments.forall(isSupportedValue(_, userFunctions))
      case _ => false

  /** A call of one of the program's own functions that returns a value: a custom reporter block in Snap. */
  private def isUserReporterCall(call: BeFunctionCall, userFunctions: Map[String, Int]): Boolean =
    call.funcDef.outputs.nonEmpty && call.target.isInstanceOf[BeCallTarget.Function] &&
      userFunctions.get(SnapExpressionSupport.pythonName(call)).exists(arity => hasSupportedArguments(call, arity, userFunctions))

  /** A value or condition, as user-function arguments and returned values may be. */
  private def isSupportedArgument(expression: BeExpression, userFunctions: Map[String, Int]): Boolean =
    isSupportedValue(expression, userFunctions) || isSupportedCondition(expression, userFunctions)

  /** Extra call arguments are dropped on write-back; missing ones become empty slots. */
  private def hasSupportedArguments(call: BeFunctionCall, arity: Int, userFunctions: Map[String, Int]): Boolean =
    call.arguments.take(arity).forall(isSupportedArgument(_, userFunctions))

  def isSupportedAssignment(assign: BeAssignVariable, userFunctions: Map[String, Int] = Map.empty): Boolean =
    variableName(assign.target).nonEmpty &&
      (isSupportedValue(assign.value, userFunctions) || changeVarAmount(assign).isDefined)

  def variableName(variable: BeDefineVariable): String =
    variable.name.universalInterpretation()

  def useVariable(variable: BeDefineVariable): BeUseValue =
    BeUseValue(BeUseValueReference(variable), Some(variable))

  /** The block and amount of `setx(xcor() + amount)` (or `sety(ycor() + amount)`) that Snap writes as `change x by
    * amount` ([[SnapTurtleCatalog.RelativeMoves]]).
    */
  def relativeMove(call: BeFunctionCall): Option[(String, BeExpression)] =
    Option.when(TurtleFunctionality.isTurtleMethod(call.funcDef))(call.arguments).flatMap {
      case List(sum: BeFunctionCall) if sum.operatorSymbol.contains("+") && !isTextJoin(sum) => sum.arguments match
        case List(coordinate: BeFunctionCall, amount) if coordinate.arguments.isEmpty && TurtleFunctionality.isTurtleMethod(coordinate.funcDef) =>
          val selectors = (SnapTurtleCatalog.snapSelectorByPythonName.get(SnapExpressionSupport.pythonName(call)),
            SnapTurtleCatalog.snapSelectorByPythonName.get(SnapExpressionSupport.pythonName(coordinate)))
          SnapTurtleCatalog.RelativeMoves.collectFirst { case (change, moves) if selectors == (Some(moves._1), Some(moves._2)) => change -> amount }
        case _ => None
      case _ => None
    }

  /** The amount of `x = x + amount` that Snap writes as `change x by amount`: a numeric addition only, as `change` adds
    * numbers; a text join stays `set x to join x amount`.
    */
  def changeVarAmount(assign: BeAssignVariable): Option[BeExpression] =
    assign.value match
      case call: BeFunctionCall if call.operatorSymbol.contains("+") && !isTextJoin(call) =>
        call.arguments match
          case List(BeUseValue(BeUseValueReference(referenced), _), amount)
            if variableName(referenced) == variableName(assign.target) && isSupportedValue(amount) =>
            Some(amount)
          case _ => None
      case _ => None

  /** Every function definition in the program, nested ones included, in walk order. Snap has no nested definitions, so
    * the writer hoists them to top-level block definitions and the validator checks their names and arities.
    */
  def definedFunctions(expression: BeExpression): List[BeDefineFunction] = expression match
    case defn: BeDefineFunction => defn :: definedFunctions(defn.body)
    case seq: BeSequence => seq.body.toList.flatMap(definedFunctions)
    case start: BeStartProgram => start.startSequence.toList.flatMap(_.body).flatMap(definedFunctions)
    case ifElse: BeIfElse => (ifElse.thenBody.body ++ ifElse.elseBody.body).toList.flatMap(definedFunctions)
    case whileExpr: BeWhile => whileExpr.body.body.toList.flatMap(definedFunctions)
    case repeat: BeRepeatNr => definedFunctions(repeat.amount) ++ repeat.body.body.toList.flatMap(definedFunctions)
    case forExpr: BeFor => forExpr.body.body.toList.flatMap(definedFunctions)
    case loop: BeForEach => definedFunctions(loop.collection) ++ loop.body.body.toList.flatMap(definedFunctions)
    case _ => Nil

  def collectVariableNames(expression: BeExpression): List[String] =
    declaredVariables(expression).map(_._1)

  /**
    * Scene variables in walk order, with the first literal assignment when one exists.
    * A later read does not replace that literal; a name that is only read has none.
    */
  def declaredVariables(expression: BeExpression, includeFunctions: Boolean = true): List[(String, Option[String])] = {
    /** The names in walk order and each name's first literal. */
    final case class Seen(order: Vector[String], literals: Map[String, String]) {
      def note(name: String): Seen = if name.isEmpty || order.contains(name) then this else copy(order = order :+ name)

      def noteLiteral(name: String, literal: String): Seen =
        if name.isEmpty || literals.contains(name) then note(name) else note(name).copy(literals = literals.updated(name, literal))
    }

    def all(nodes: Iterable[BeExpression], seen: Seen): Seen = nodes.foldLeft(seen)((done, node) => walk(node, done))

    def walk(node: BeExpression, seen: Seen): Seen = node match
      case variable: BeDefineVariable =>
        variable.initValue match
          case Some(value) => walk(BeAssignVariable(variable, value), seen)
          case None => seen.note(variableName(variable))
      case BeAssignVariable(target, value) =>
        val name = variableName(target)
        walk(value, value match
          case BeUseValue(BeDataValueLiteral(literal), _) => seen.noteLiteral(name, literal)
          case _ => seen.note(name))
      case BeUseValue(BeUseValueReference(variable), _) => seen.note(variableName(variable))
      case call: BeFunctionCall => all(call.arguments, seen)
      case BeReturn(value) => all(value.toList, seen)
      case ifElse: BeIfElse => all(ifElse.condition.body ++ ifElse.thenBody.body ++ ifElse.elseBody.body, seen)
      case whileExpr: BeWhile => all(whileExpr.condition.body ++ whileExpr.body.body, seen)
      case repeat: BeRepeatNr => all(repeat.body.body, walk(repeat.amount, seen))
      case forExpr: BeFor => all(forExpr.body.body, walk(forExpr.end, walk(forExpr.start, seen.note(variableName(forExpr.variable)))))
      case loop: BeForEach => all(loop.body.body, walk(loop.collection, seen.note(variableName(loop.variable))))
      case defn: BeDefineFunction if includeFunctions || BeProgram.isUnusedCode(defn) => walk(defn.body, seen)
      case seq: BeSequence => all(seq.body, seen)
      case BeStartProgram(Some(seq)) => all(seq.body, seen)
      case _ => seen

    val seen = walk(expression, Seen(Vector.empty, Map.empty))
    seen.order.toList.map(name => name -> seen.literals.get(name))
  }

  def operatorCall(symbol: String, args: List[BeExpression]): BeFunctionCall = {
    val params = args.indices.toList.map { idx =>
      BeDefineVariable(BeEntityName.fromCodeString(s"arg$idx"), BeDataType.AnyType)
    }
    val define = BeDefineFunction(
      params,
      None,
      BeExpression.pass,
      BeDefineFunction.operatorInfo(symbol, if args.size <= 1 then 0 else 1)
    )
    BeFunctionCall.fromDefinition(define, params.zip(args).toMap)
  }

  /** A `+` that joins text, which Snap writes as `join`. */
  def isTextJoin(call: BeFunctionCall): Boolean = call.operatorSymbol.contains("+") && call.arguments.exists(isText)

  def isText(value: BeExpression): Boolean = value.staticInformationExpression.staticType == BeDataType.String

  /** Snap's `pick random 0 to …` with this upper bound draws from [0, 1) like `random()`: a fractional bound
    * makes Snap draw a fraction instead of a whole number.
    */
  val RandomUpperBound: String = "0.9999999999999999"

  /** `sqrt`, `abs`, `random` and a whole-number truncation `int(x)` of a repeatable number: Snap shows the truncation as
    * `sign of x × floor of (abs of x)`, which [[it.evadid.vm.conversion.snapcode.SnapBlockLowering]] reads back.
    */
  def isMathReporter(call: BeFunctionCall): Boolean =
    call.funcDef.intrinsic.exists(Set(BeIntrinsic.SquareRoot, BeIntrinsic.Absolute, BeIntrinsic.Random, BeIntrinsic.RandomInteger,
      BeIntrinsic.Pi, BeIntrinsic.RoundHalfUp)) || isTruncation(call)

  /** A text's number truncates as well; a text literal does not, since a Snap slot shows `"4"` and `4` alike. */
  def isTruncation(call: BeFunctionCall): Boolean =
    call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger) && call.arguments.size == 1 && passiveOperand(call.arguments.head) &&
      (call.arguments.head match {
        case text@BeUseValue(_: BeDataValueLiteral, _) => !isText(text)
        case _ => true
      })

  /** `str(value)`; Snap's `join` converts on its own. */
  def isToText(call: BeFunctionCall): Boolean = call.funcDef.intrinsic.contains(BeIntrinsic.ToText)

  /** Snap numbers already include whole values; widening needs no visible block where a typed slot or variable takes
    * the value, as reading widens it again, only where the value is shown as text ([[shownWidening]]).
    */
  def isNumberWidening(call: BeFunctionCall): Boolean =
    call.funcDef.intrinsic.contains(BeIntrinsic.ToNumber) && call.arguments.size == 1 &&
      Set(BeDataType.Int, BeDataType.Numeric)(call.arguments.head.staticInformationExpression.staticType)

  /** A widening whose value `shown` shows as text (printed, converted to text or joined): text shows a decimal's
    * fraction (`3.0`), so Snap keeps it as a block.
    */
  def shownWidening(shown: BeFunctionCall, value: BeExpression): Boolean =
    (SystemFunctionality.isOutput(shown.funcDef) || isToText(shown) || isTextJoin(shown)) && (value match {
      case call: BeFunctionCall => isNumberWidening(call)
      case _ => false
    })

  /** List operations that are Snap commands (`replace item`, `add`); the others are reporters. */
  private val listCommands: Set[BeIntrinsic] = Set(BeIntrinsic.ListSet, BeIntrinsic.ListAppend, BeIntrinsic.ListRemoveAt, BeIntrinsic.ListInsert)

  /** List operations Snap has no block for: copying a computed list or set into a new list. */
  private val listsWithoutBlocks: Set[BeIntrinsic] = Set(BeIntrinsic.ListFrom)

  /** Snap's `for each item in list` iterates lists only. */
  private def iteratesList(loop: BeForEach): Boolean = loop.collection.staticInformationExpression.staticType match {
    case _: BeDataType.SetType | _: BeDataType.DictType => false
    case _ => true
  }

  /** The list a list method is called on, then its arguments. */
  private def listInputs(call: BeFunctionCall): List[BeExpression] = call.target.receiver.toList ++ call.arguments

  /** Snap's position of the item at `index` (counted from 0): `index + 1`, folding literals and a trailing `- 1`. */
  def listPosition(index: BeExpression): BeExpression = shiftedIndex(index, 1)

  private def shiftedIndex(value: BeExpression, amount: Int): BeExpression = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) if raw.trim.toIntOption.nonEmpty =>
      BeUseValue(BeDataValueLiteral((raw.trim.toInt + amount).toString), None)
    case call: BeFunctionCall if call.arguments.size == 2 &&
      call.operatorSymbol.contains(if amount > 0 then "-" else "+") && (call.arguments(1) match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim == amount.abs.toString
      case _ => false
    }) => call.arguments.head
    case other => operatorCall(if amount > 0 then "+" else "-", List(other, BeUseValue(BeDataValueLiteral(amount.abs.toString), None)))
  }

  /** Snap's direction of a turtle heading, and the heading of a Snap direction ([[SnapTurtleCatalog.directionOf]]):
    * `90 - value`, folding number literals and an operand already written as `90 - x`.
    */
  def snapDirection(heading: BeExpression): BeExpression = heading match {
    case BeUseValue(BeDataValueLiteral(raw), _) if SnapTurtleCatalog.directionOf(raw).nonEmpty =>
      BeUseValue(BeDataValueLiteral(SnapTurtleCatalog.directionOf(raw).get), None)
    case call: BeFunctionCall if call.arguments.size == 2 && call.operatorSymbol.contains("-") && (call.arguments.head match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.toDoubleOption.contains(SnapTurtleCatalog.RightDirection)
      case _ => false
    }) => call.arguments(1)
    case other => operatorCall("-", List(BeUseValue(BeDataValueLiteral(SnapTurtleCatalog.RightDirection.toInt.toString), None), other))
  }

  /** The heading of `setheading(…)` when Snap writes the call as `point in direction`. */
  def headingSetting(call: BeFunctionCall): Option[BeExpression] =
    Option.when(TurtleFunctionality.isTurtleMethod(call.funcDef) && call.arguments.size == 1 &&
      SnapTurtleCatalog.snapSelectorByPythonName.get(SnapExpressionSupport.pythonName(call)).contains(SnapTurtleCatalog.HeadingSelector))(
      call.arguments.head)

  /** Problems of a call that stands alone as a command; inputs are checked by [[isSupportedValue]]. */
  private def callProblems(call: BeFunctionCall, userFunctions: Map[String, Int]): Option[String] = {
    val name = SnapExpressionSupport.pythonName(call)
    if BeProgram.isUnusedCodeName(name) then
      Some("unusedCode is reserved for detached scripts and cannot be called")
    // Snap has no block for a widening: it would write its bare operand, which SnapBlockLowering reads as no command.
    else if isNumberWidening(call) then Some(s"$name(...)")
    // A reporter standing in a script evaluates its value, as an expression statement does: SnapBlockLowering reads it back as one.
    else if isSupportedArgument(call, userFunctions) then None
    else if ListFunctionality.isListOperation(call.funcDef) then
      Option.when(!call.funcDef.intrinsic.exists(listCommands) || !listInputs(call).forall(isSupportedValue(_, userFunctions)))(s"list $name(...)")
    // Snap's say and think bubbles show one value each; no block continues a line.
    else if call.funcDef.intrinsic.exists(SystemFunctionality.inline) then
      Some(s"$name(...) prints without ending the line; Snap has no block for it")
    else if !call.target.isInstanceOf[BeCallTarget.Function] &&
      !TurtleFunctionality.isTurtleMethod(call.funcDef) &&
      !SystemFunctionality.isOutput(call.funcDef) then
      Some("object methods and constructors have no Snap block representation")
    else if call.isOperator then Some(s"$name(...)")
    else
      SnapTurtleCatalog.primitiveByPythonName.get(name) match
        case Some(primitive) =>
          SnapTurtleCatalog.validateCallArity(name, call.arguments.size).orElse {
            val invalidSlot = call.arguments.zip(primitive.inputKinds).find { (arg, kind) =>
              !SnapInputCodec.isValidForKind(kind, arg, userFunctions)
            }
            invalidSlot match
              case Some((_, SnapInputKind.Color)) => Some(s"$name has an unsupported color")
              case Some(_) => Some(s"$name(...)")
              case None => None
          }
        case None =>
          userFunctions.get(name) match
            case Some(arity) if hasSupportedArguments(call, arity, userFunctions) => None
            case _ => Some(s"$name(...)")
  }

  private def bodyHasSupported(sequence: BeSequence, userFunctions: Map[String, Int] = Map.empty): Boolean =
    isPassSequence(sequence) || sequence.body.forall(containsSupportedStatement(_, userFunctions))

  private def bodyProblems(sequence: BeSequence, userFunctions: Map[String, Int] = Map.empty): Option[String] =
    if isPassSequence(sequence) then None
    else sequence.body.flatMap(describeUnsupportedStatement(_, userFunctions)).headOption

  private def isPassSequence(sequence: BeSequence): Boolean =
    sequence.body.isEmpty || sequence.body.forall {
      case nested: BeSequence => isPassSequence(nested)
      case _ => false
    }

  private def isSupportedConditionSequence(sequence: BeSequence, userFunctions: Map[String, Int]): Boolean =
    sequence.body.forall(isSupportedCondition(_, userFunctions))

  private def conditionProblems(sequence: BeSequence, userFunctions: Map[String, Int]): Option[String] =
    sequence.body.find(!isSupportedCondition(_, userFunctions)).map(expr => preview(expr.getClass.getSimpleName))


  private def preview(text: String): String =
    val trimmed = text.trim
    if trimmed.length <= 40 then trimmed
    else trimmed.take(37) + "..."
}
