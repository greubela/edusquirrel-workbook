package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.intrinsics.{OperatorIntrinsics, SharedOperations}

import it.evadid.vm.diagnostics.{CodeLocation, UnsupportedReason}
import it.evadid.vm.conversion.arduinocode.ArduinoType.{ArrayOf, Named, PointerTo, ReferenceTo}
import it.evadid.vm.conversion.cfamily.NumericWidth
import it.evadid.vm.conversion.layer.Phase.Adjusted
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralCountingHead, NeutralFunctionKind, NeutralOperator, NeutralParameter, NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S

/** Arduino C's lowering: its Adjusted syntax tree (after [[NormalizeArduino]] and [[AdjustArduinoUnsupported]]) becomes
  * the language-neutral [[NeutralProgram]], sketch by sketch ([[sketch]]), then joined ([[joined]]).
  *
  *  - A global is a module variable; C starts a global without a value at its type's zero, so it gets that value.
  *  - A `struct` is a class of its fields with one constructor taking every field in order, which its initializers
  *    (`Plant p = {2, 300};`) call; a struct declared without a value is constructed from its fields' zeros.
  *  - Arrays are lists: `int xs[3];` holds three zeros, `{1, 2}` is a list of its items.
  *  - `/` and `%` of whole numbers keep C's meaning (truncating, the remainder's sign that of the dividend), the
  *    overflow Python's numbers leave out reported ([[ArduinoNumberModel]]); of operands the source does not show to be
  *    numbers of a known width they are unsupported, as in Java's reading.
  *  - Calls keep their paths (`Serial.println`, `digitalWrite`); [[it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls]]
  *    gives the built-ins and the Arduino library their shared meaning. A method of a variable's value (`text.length()`)
  *    is a method call.
  */
private[conversion] object ArduinoToNeutral {
  /** A sketch lowered: its statements in order. */
  def sketch(texts: Map[ModuleId, String], program: Program[ArduinoSketch[Adjusted]]): Vector[NeutralStatement] =
    new ArduinoToNeutral(texts, program).part

  /** The program of its sketches' statements, in module order, followed by its start where it defines one: `setup()`,
    * then `loop()` once (decision C4).
    */
  def joined(parts: Vector[Vector[NeutralStatement]]): NeutralProgram = {
    val statements = parts.flatten
    val starts = Seq(setupName, loopName).filter(name => statements.exists {
      case function: S.FunctionDef => function.name == name && function.parameters.isEmpty
      case _ => false
    })
    NeutralProgram(statements ++ starts.map(name => S.Evaluate(E.Call(Seq(name), Nil))))
  }

  val setupName = "setup"
  val loopName = "loop"
}

private final class ArduinoToNeutral(texts: Map[ModuleId, String], program: Program[ArduinoSketch[Adjusted]]) {
  private val sketches = program.globalCode

  private val topLevel: Vector[ArduinoStatement[Adjusted]] = sketches.flatMap(_.statements)

  private val structs: Map[String, Vector[ArduinoVariableDeclaration[Adjusted]]] =
    topLevel.collect { case struct: ArduinoStructDef[Adjusted] => struct.name -> struct.fields }.toMap

  private val globals: Map[String, ArduinoType] =
    topLevel.collect { case variable: ArduinoVariableDeclaration[Adjusted] => variable.name -> variable.arduinoType }.toMap

  /** The functions and structs the sketch defines itself. */
  private val defined: Set[String] = topLevel.collect { case function: ArduinoFunctionDef[Adjusted] => function.name }.toSet ++ structs.keySet

  private val widths = ArduinoNumericWidths(structs.view.mapValues(_.map(field => field.name -> field.arduinoType).toMap).toMap,
    topLevel.collect { case function: ArduinoFunctionDef[Adjusted] => function.name -> function.returnType }.toMap)

  private def text(node: ArduinoAstElement[Adjusted]): String = node.span.relativeText(texts(node.origin.module))

  private def lowered(value: ArduinoType): NeutralType = ArduinoTypeLowering.lowered(value)

  /** The names in scope with their declared types: the globals, then a function's parameters and its locals declared so far. */
  private final case class Scope(variables: Map[String, ArduinoType]) {
    def declaring(variable: ArduinoVariableDeclaration[Adjusted]): Scope = Scope(variables.updated(variable.name, variable.arduinoType))

    def declaring(statement: ArduinoStatement[Adjusted]): Scope = statement match {
      case variable: ArduinoVariableDeclaration[Adjusted] => declaring(variable)
      case _ => this
    }
  }

  lazy val part: Vector[NeutralStatement] = topLevel.flatMap(member => located(member, global(member, Scope(globals))))

  /** `lowered` with `node`'s place where the statements have none, and its text for an unsupported one. */
  private def located(node: ArduinoStatement[Adjusted], statements: Seq[NeutralStatement]): Seq[NeutralStatement] = statements.map {
    case unsupported: S.Unsupported => unsupported.copy(source = if unsupported.source.isEmpty then text(node) else unsupported.source,
      origin = unsupported.origin.orElse(Some(node.location)), definition = unsupported.definition.orElse(node.asDefinition))
    case function: S.FunctionDef => function.copy(origin = function.origin.orElse(Some(node.location)))
    case loop: S.ForEach => loop.copy(origin = Some(node.location))
    case other => S.located(other, node.location)
  }

  private def unsupported(reason: UnsupportedReason, unparsable: Boolean = false): NeutralStatement = S.Unsupported("", reason, unparsable)

  // The sketch's members

  private def global(member: ArduinoStatement[Adjusted], scope: Scope): Seq[NeutralStatement] = member match {
    case struct: ArduinoStructDef[Adjusted] => Seq(structDef(struct))
    case function: ArduinoFunctionDef[Adjusted] => Seq(functionDef(function, scope))
    case variable: ArduinoVariableDeclaration[Adjusted] =>
      Seq(S.Declare(variable.name, Some(lowered(variable.arduinoType)), Some(variable.value.fold(zero(variable.arduinoType))(initial(_, variable.arduinoType, scope)))))
    case other => statement(other, scope)
  }

  /** A struct as a class of its fields with the constructor its initializers call. */
  private def structDef(struct: ArduinoStructDef[Adjusted]): NeutralStatement = {
    val fields = struct.fields.map(field => S.Field(field.name, Some(lowered(field.arduinoType)), None, origin = Some(field.location)))
    val constructor = S.FunctionDef(struct.name, struct.fields.map(field => NeutralParameter(field.name, Some(lowered(field.arduinoType)))), None,
      struct.fields.map(field => S.AssignMember(E.Self, field.name, E.Name(field.name))), NeutralFunctionKind.Constructor)
    S.ClassDef(struct.name, fields, Seq(constructor), s"struct ${struct.name}", origin = Some(struct.location))
  }

  private def functionDef(function: ArduinoFunctionDef[Adjusted], scope: Scope): NeutralStatement = {
    val parameters = function.parameters.map(parameter => NeutralParameter(parameter.name, Some(lowered(parameter.arduinoType))))
    S.FunctionDef(function.name, parameters, ArduinoTypeLowering.result(function.returnType),
      statements(function.statements, function.parameters.foldLeft(scope)(_.declaring(_))), NeutralFunctionKind.Function, Some(function.location))
  }

  // Statements

  /** Declarations extend the scope of the statements that follow them. */
  private def statements(values: Seq[ArduinoStatement[Adjusted]], scope: Scope): Seq[NeutralStatement] =
    values.foldLeft((Vector.empty[NeutralStatement], scope)) { case ((done, current), value) =>
      (done ++ located(value, statement(value, current)), current.declaring(value))
    }._1

  private def block(value: ArduinoBlock[Adjusted], scope: Scope): Seq[NeutralStatement] = statements(value.statements, scope)

  private def statement(value: ArduinoStatement[Adjusted], scope: Scope): Seq[NeutralStatement] = value match {
    case ArduinoComment(_, comment) => Seq(S.Comment(comment))
    case _: ArduinoEmptyStatement[Adjusted] | _: ArduinoInclude[Adjusted] => Nil
    case node: ArduinoUnparsable[Adjusted] => Seq(unsupported(node.reason, unparsable = true))
    case node: ArduinoUnsupportedStatement => Seq(unsupported(node.reason))
    case _: ArduinoStructDef[Adjusted] | _: ArduinoFunctionDef[Adjusted] => Seq(unsupported(UnsupportedReason.NestedFunctions))
    case variable: ArduinoVariableDeclaration[Adjusted] => Seq(declaration(variable, scope))
    case ArduinoAssignment(_, target, assigned) => Seq(assign(target, expression(assigned, scope), scope))
    case ArduinoExpressionStatement(_, ArduinoAssignmentExpression(_, target, assigned)) => Seq(assign(target, expression(assigned, scope), scope))
    case ArduinoExpressionStatement(_, evaluated) => Seq(S.Evaluate(expression(evaluated, scope)))
    case ArduinoIf(_, condition, thenBlock, elseBlock) =>
      Seq(S.If(expression(condition, scope), block(thenBlock, scope), elseBlock.toSeq.flatMap(block(_, scope))))
    case loop@ArduinoWhile(_, condition, body) => Seq(S.While(expression(condition, scope), block(body, scope), Some(loop.location)))
    case loop: ArduinoFor[Adjusted] => forLoop(loop, scope)
    case ArduinoReturn(_, returned) => Seq(S.Return(returned.map(expression(_, scope))))
  }

  /** A local: with its value, or without one a struct constructed from its fields' zeros, an array of its size of
    * zeros, else declared only (C leaves it undefined until assigned).
    */
  private def declaration(variable: ArduinoVariableDeclaration[Adjusted], scope: Scope): NeutralStatement = {
    val declared = Some(lowered(variable.arduinoType))
    variable.value match {
      case Some(value) => S.Assign(variable.name, declared, initial(value, variable.arduinoType, scope))
      case None => ArduinoType.unqualified(variable.arduinoType) match {
        case _: Named | _: ArrayOf if !ArduinoType.isText(variable.arduinoType) => S.Assign(variable.name, declared, zero(variable.arduinoType))
        case _ => S.Declare(variable.name, declared)
      }
    }
  }

  private def assign(target: ArduinoExpression[Adjusted], value: NeutralExpression, scope: Scope): NeutralStatement = target match {
    case ArduinoName(_, name) => S.Assign(name, None, value)
    case ArduinoMember(_, receiver, name, _) => S.AssignMember(expression(receiver, scope), name, value)
    case ArduinoSubscript(_, receiver, index) => S.AssignIndex(expression(receiver, scope), expression(index, scope), value)
    case ArduinoParenthesized(_, inner) => assign(inner, value, scope)
    // A name, a member or an item, as the adjusting step leaves no other target (ArduinoUnsupported).
    case other => throw IllegalStateException(s"The assignment target ${text(other)} reached the lowering.")
  }

  /** A `for` that declares one counter, compares it with a bound and changes it by a whole number towards the bound,
    * without its body assigning the counter or a name of the bound, is a counting loop
    * ([[NeutralStatement.countingLoop]]); its counter lives in the loop, as in Java. Any other loop whose updates are
    * assignments runs its initialisation, then a while loop that ends with them.
    */
  private def forLoop(loop: ArduinoFor[Adjusted], scope: Scope): Seq[NeutralStatement] = {
    val inner = loop.init.foldLeft(scope)(_.declaring(_))
    countingLoop(loop, scope, inner).getOrElse {
      if loop.update.forall(_.isInstanceOf[ArduinoAssignmentExpression[Adjusted]]) then
        S.loopWithUpdate(statements(loop.init, scope), loop.condition.fold[NeutralExpression](E.Literal("True"))(expression(_, inner)),
          block(loop.body, inner), loop.update.flatMap(update => statement(ArduinoExpressionStatement(update.origin, update), inner)))
      else Seq(unsupported(UnsupportedReason.ForUpdate))
    }
  }

  private val comparisons = Set(ArduinoBinaryOperator.Less, ArduinoBinaryOperator.LessEqual, ArduinoBinaryOperator.Greater, ArduinoBinaryOperator.GreaterEqual)

  private def countingLoop(loop: ArduinoFor[Adjusted], scope: Scope, inner: Scope): Option[Seq[NeutralStatement]] = loop match {
    case ArduinoFor(_, Vector(counter@ArduinoVariableDeclaration(_, name, _, counterType, Some(start))),
      Some(ArduinoBinary(_, ArduinoName(_, compared), comparison, limit)), Vector(update), body) if compared == name && comparisons(comparison) =>
      val step = update match {
        case ArduinoAssignmentExpression(_, ArduinoName(_, `name`), ArduinoBinary(_, ArduinoName(_, `name`),
          operator@(ArduinoBinaryOperator.Plus | ArduinoBinaryOperator.Minus), ArduinoLiteral(_, ArduinoLiteralKind.Integer, amount))) =>
          amount.toIntOption.map(value => if operator == ArduinoBinaryOperator.Plus then value else -value)
        case _ => None
      }
      val ascending = comparison == ArduinoBinaryOperator.Less || comparison == ArduinoBinaryOperator.LessEqual
      val stable = !assigned(body).exists(changed => changed == name || mentions(limit, changed))
      step.filter(value => value != 0 && (value > 0) == ascending && stable).map { step =>
        val bound = expression(limit, scope)
        val stop = comparison match {
          case ArduinoBinaryOperator.LessEqual => E.offset(bound, 1)
          case ArduinoBinaryOperator.GreaterEqual => E.offset(bound, -1)
          case _ => bound
        }
        // The head as written, which binding compares with the head Arduino C writes back ([[ArduinoWrittenForms]]).
        val written = NeutralCountingHead(comparison == ArduinoBinaryOperator.Less || comparison == ArduinoBinaryOperator.Greater, step,
          start match {
            case ArduinoLiteral(_, ArduinoLiteralKind.Integer, "0") => true
            case _ => false
          })
        S.countingLoop(name, expression(start, scope), stop, step, block(body, inner), counterObserved = mentions(body, name),
          typeHint = Some(lowered(counterType)), head = Some(written))
      }
    case _ => None
  }

  private def mentions(node: GenericAstElement, name: String): Boolean = node.subtree.exists {
    case ArduinoName(_, `name`) => true
    case _ => false
  }

  /** The variables a node assigns: `x`, `p.x` and `xs[i]` assign `x`, `p` and `xs`. */
  private def assigned(node: GenericAstElement): Set[String] = {
    def target(value: ArduinoExpression[Adjusted]): Option[String] = value match {
      case ArduinoName(_, name) => Some(name)
      case ArduinoMember(_, receiver, _, _) => target(receiver)
      case ArduinoSubscript(_, receiver, _) => target(receiver)
      case ArduinoParenthesized(_, inner) => target(inner)
      case _ => None
    }

    node.subtree.flatMap {
      case ArduinoAssignment(_, written, _) => target(written.asInstanceOf[ArduinoExpression[Adjusted]])
      case ArduinoAssignmentExpression(_, written, _) => target(written.asInstanceOf[ArduinoExpression[Adjusted]])
      case _ => None
    }.toSet
  }

  // Values

  /** The value a declaration of `declared` starts with: an initializer list is a struct's construction or an array's items. */
  private def initial(value: ArduinoExpression[Adjusted], declared: ArduinoType, scope: Scope): NeutralExpression =
    (value, ArduinoType.unqualified(declared)) match {
      case (ArduinoInitializer(_, items), ArrayOf(element, _)) if !ArduinoType.isText(declared) =>
        E.ListOf(items.map(initial(_, element, scope)), Some(lowered(element)))
      case (ArduinoInitializer(_, items), Named(struct)) => structs.get(struct).filter(_.size >= items.size).fold[NeutralExpression](
        E.Unsupported(text(value), Some(value.location), UnsupportedReason.Construct("{...}"))) { fields =>
        E.Construct(struct, fields.zipWithIndex.map((field, index) => items.lift(index).fold(zero(field.arduinoType))(initial(_, field.arduinoType, scope))))
      }
      case _ => expression(value, scope)
    }

  /** The zero C starts a value of `declared` with: `0`, `false` or the empty text, a struct of its fields' zeros, an
    * array of its size of zeros. Arrays without a written size, or of a size other than a whole number, have none.
    */
  private def zero(declared: ArduinoType): NeutralExpression = ArduinoType.unqualified(declared) match {
    case _ if ArduinoType.isText(declared) => E.Literal("\"\"")
    case ArduinoType.Primitive.Bool => E.Literal("False")
    case ArduinoType.Primitive.Float | ArduinoType.Primitive.Double => E.Literal("0.0")
    case Named(struct) => structs.get(struct).fold[NeutralExpression](E.Unsupported(struct, reason = UnsupportedReason.Construct(struct)))(fields =>
      E.Construct(struct, fields.map(field => zero(field.arduinoType))))
    case ArrayOf(row @ ArrayOf(element, Some(columns)), Some(rows)) if !ArduinoType.isText(row) =>
      E.ListTable(E.Literal(rows), E.Literal(columns), zero(element), Some(lowered(element)))
    // Of a written size, as the adjusting step leaves no other array without a value (ArduinoUnsupported).
    case ArrayOf(element, size) => E.ListFilled(E.Literal(size.flatMap(_.toIntOption).get.toString), zero(element), Some(lowered(element)))
    case PointerTo(_) | ReferenceTo(_) => E.NoneValue
    case _ => E.Literal("0")
  }

  private def expression(value: ArduinoExpression[Adjusted], scope: Scope): NeutralExpression = expressionValue(value, scope) match {
    case unsupported: E.Unsupported => unsupported.copy(source = if unsupported.source.isEmpty then text(value) else unsupported.source,
      origin = unsupported.origin.orElse(Some(value.location)))
    case index: E.Index => index.copy(origin = index.origin.orElse(Some(value.location)))
    case other => other
  }

  private def unsupportedExpression(reason: UnsupportedReason): NeutralExpression = E.Unsupported("", reason = reason)

  private def expressionValue(value: ArduinoExpression[Adjusted], scope: Scope): NeutralExpression = value match {
    case node: ArduinoUnsupportedExpression => unsupportedExpression(node.reason)
    case ArduinoLiteral(_, ArduinoLiteralKind.Null, _) => E.NoneValue
    case ArduinoLiteral(_, ArduinoLiteralKind.Boolean, raw) => E.Literal(raw.capitalize)
    case ArduinoLiteral(_, ArduinoLiteralKind.OtherNumber, raw) =>
      ArduinoNumberLiteral.read(raw).fold(unsupportedExpression, (_, decimal) => E.Literal(decimal))
    case ArduinoLiteral(_, _, raw) => E.Literal(raw)
    case ArduinoName(_, name) => E.Name(name)
    case ArduinoParenthesized(_, inner) => expression(inner, scope)
    case ArduinoMember(_, receiver, name, _) => E.Member(expression(receiver, scope), name)
    case ArduinoSubscript(_, receiver, index) => E.Index(expression(receiver, scope), expression(index, scope))
    case ArduinoCall(_, None, name, arguments, _) => call(Seq(name), arguments, scope)
    // A method of a variable's value; any other receiver names a library object (`Serial`).
    case ArduinoCall(_, Some(receiver@ArduinoName(_, owner)), name, arguments, _) if !scope.variables.contains(owner) =>
      call(Seq(owner, name), arguments, scope)
    case ArduinoCall(_, Some(receiver), name, arguments, _) => E.MethodCall(expression(receiver, scope), name, arguments.map(expression(_, scope)))
    case ArduinoCast(_, cast, operand) => ArduinoTypeLowering.lowered(cast) match {
      case NeutralType.Integer => E.Call(Seq("int"), Seq(expression(operand, scope)))
      case NeutralType.Numeric => E.Call(Seq("float"), Seq(expression(operand, scope)))
      case NeutralType.Boolean => E.Call(Seq("bool"), Seq(expression(operand, scope)))
      case _ => throw IllegalStateException(s"A cast to ${cast.spelling} reached the lowering.")
    }
    case ArduinoUnary(_, operator, operand) => E.Unary(shared(operator.symbol), expression(operand, scope))
    case ArduinoBinary(_, left, ArduinoBinaryOperator.Divide, right) => division(left, right, scope)
    case ArduinoBinary(_, left, ArduinoBinaryOperator.Remainder, right) => remainder(left, right, scope)
    case ArduinoBinary(_, left, operator, right) => E.Binary(shared(operator.symbol), expression(left, scope), expression(right, scope))
    case _: ArduinoInitializer[Adjusted] => unsupportedExpression(UnsupportedReason.Construct("{...}"))
    // An assignment used as a value; a loop's update is read by the loop.
    case _: ArduinoAssignmentExpression[Adjusted] => unsupportedExpression(UnsupportedReason.Construct("... = ..."))
  }

  private def call(path: Seq[String], arguments: Seq[ArduinoExpression[Adjusted]], scope: Scope): NeutralExpression = {
    val values = arguments.map(expression(_, scope))
    SharedOperations.misfitting(AppLanguage.ArduinoC, path, values, defined).fold(E.Call(path, values))(unsupportedExpression)
  }

  /** The shared operator of a C operator the shared tree holds ([[ArduinoUnsupported]]): `&&`, `||` and `!` are `and`,
    * `or` and `not`.
    */
  private def shared(symbol: String): NeutralOperator = OperatorIntrinsics.read(AppLanguage.ArduinoC, symbol).get

  private def width(value: ArduinoExpression[Adjusted], scope: Scope): NumericWidth = widths.of(value, scope.variables)

  /** C's division: true for decimals, truncating for whole numbers, reporting the overflow the shared tree leaves out. */
  private def division(left: ArduinoExpression[Adjusted], right: ArduinoExpression[Adjusted], scope: Scope): NeutralExpression = {
    val quotient = E.Binary(NeutralOperator.Divide, expression(left, scope), expression(right, scope))
    val operands = Seq(width(left, scope), width(right, scope))
    val truncated = E.Call(Seq("int"), Seq(quotient))
    if operands.contains(NumericWidth.Floating) then quotient
    else if operands.contains(NumericWidth.Unknown) then unsupportedExpression(UnsupportedReason.UnknownNumberDivision)
    else if operands.forall(_ == NumericWidth.Int32) then
      // Only Integer.MIN_VALUE / -1 overflows: a constant divisor other than -1 rules it out.
      if E.wholeNumber(expression(right, scope)).exists(divisor => divisor != 0 && divisor != -1) then truncated
      else E.Differing(truncated, ArduinoNumberModel.intQuotientOverflow)
    else ArduinoNumberModel.wholeNumbers(operands).fold(truncated)(E.Differing(truncated, _))
  }

  /** C's `%`, whose sign follows the dividend (the shared `fmod`); `((a % b) + b) % b`, whose sign follows the divisor,
    * is the shared remainder, as the writer spells it.
    */
  private def remainder(left: ArduinoExpression[Adjusted], right: ArduinoExpression[Adjusted], scope: Scope): NeutralExpression = {
    def unparenthesized(value: ArduinoExpression[Adjusted]): ArduinoExpression[Adjusted] = value match {
      case ArduinoParenthesized(_, inner) => unparenthesized(inner)
      case other => other
    }

    val operands = Seq(width(left, scope), width(right, scope))
    val divisor = expression(right, scope)
    val value = unparenthesized(left) match {
      case ArduinoBinary(_, shifted, ArduinoBinaryOperator.Plus, added) => unparenthesized(shifted) match {
        case ArduinoBinary(_, dividend, ArduinoBinaryOperator.Remainder, inner) if Set(text(inner), text(added)) == Set(text(right)) =>
          E.Binary(NeutralOperator.Remainder, expression(dividend, scope), divisor)
        case _ => E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
      }
      case _ => E.Binary(NeutralOperator.Fmod, expression(left, scope), divisor)
    }
    if operands.contains(NumericWidth.Unknown) then unsupportedExpression(UnsupportedReason.UnknownNumberRemainder)
    else if operands.contains(NumericWidth.Floating) then value
    else ArduinoNumberModel.wholeNumbers(operands).fold(value)(E.Differing(value, _))
  }
}
