package it.evadid.vm.conversion.parsed

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.conversion.parsed.ParsedExpression as E
import it.evadid.vm.conversion.parsed.ParsedStatement as S
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Fills in the types an untyped source leaves out, before the shared tree is built, so that typed targets
  * such as Java receive compilable signatures.
  *
  *  - An unannotated parameter of a function takes the one type its evidence agrees on: the arguments
  *    passed to it, and its own direct uses as an argument of a typed function or an operand of arithmetic.
  *  - A function that returns a value without declaring a result takes the one type its returned values
  *    share, otherwise `AnyValue`; it never stays a function returning nothing.
  *
  *  - A variable assigned whole and fractional numbers holds `Numeric` values from its first assignment on, as Java's
  *    `double` would; one assigned only whole numbers stays an `int`.
  *
  * Annotations in the source are kept; conflicting or missing evidence leaves a parameter untyped. Whole numbers are
  * `Integer` and fractional ones `Numeric`; evidence of both is `Numeric`, and an arithmetic use only says "a number".
  */
object ParsedTypeInference {
  private val arithmetic = Set("+", "-", "*", "/", "//", "%", "fmod", "quotient", "**")
  private val logic = Set("<", "<=", ">", ">=", "==", "!=", "and", "or", "&&", "||", "not", "!")

  def infer(program: ParsedProgram): ParsedProgram = {
    // Signatures depend on each other through calls: rounds settle chains of helper functions before the
    // remaining results fall back to `AnyValue`.
    val settled = Iterator.iterate(program)(round(_, fallback = false)).sliding(2).collectFirst { case Seq(a, b) if a == b => a }
    round(settled.getOrElse(program), fallback = true)
  }

  private def round(program: ParsedProgram, fallback: Boolean): ParsedProgram = {
    val functions = definitions(program.statements).map(definition => definition.name -> definition).toMap
    val calls = callsIn(program.statements)
    val typed = program.statements.map(rewrite(_, functions, calls, fallback))
    val module = variableTypes(typed, Map.empty, functions)
    ParsedProgram(widened(typed, module).map {
      case definition: S.FunctionDef => withWidenedLocals(definition, module, functions)
      case owner: S.ClassDef => owner.copy(methods = owner.methods.map(withWidenedLocals(_, module, functions)))
      case other => other
    })
  }

  /** A number for which an arithmetic use is the only evidence: it agrees with whole and fractional numbers. */
  private val someNumber = ParsedType.Union(Seq(ParsedType.Integer, ParsedType.Numeric))

  /** The types of the variables `statements` assign (nested definitions aside), knowing `outer` ones: what all their
    * assigned values agree on, a variable's values settling over rounds as they use each other.
    */
  private def variableTypes(statements: Seq[ParsedStatement], outer: Map[String, ParsedType],
      functions: Map[String, S.FunctionDef]): Map[String, ParsedType] = {
    val assignments = assignmentsIn(statements)
    val declared = assignments.collect { case S.Assign(name, Some(hint), _) => name -> hint }.toMap
    Iterator.iterate(declared)(known => {
      val locals = outer ++ known
      declared ++ assignments.collect { case S.Assign(name, None, value) if !declared.contains(name) => name -> typeOf(value, locals, functions) }
        .groupMap(_._1)(_._2).flatMap((name, evidence) => agreed(evidence).filterNot(_ == someNumber).map(name -> _))
    }).sliding(2).collectFirst { case Seq(a, b) if a == b => a }.getOrElse(declared)
  }

  /** A variable that also holds fractional numbers is declared `Numeric` where it is first assigned a whole one. */
  private def widened(statements: Seq[ParsedStatement], types: Map[String, ParsedType]): Seq[ParsedStatement] = {
    val first = assignmentsIn(statements).collect { case assignment @ S.Assign(name, None, _) if types.get(name).contains(ParsedType.Numeric) => name -> assignment }
      .groupMapReduce(_._1)(_._2)((earlier, _) => earlier).values.toSet
    def update(statement: ParsedStatement): ParsedStatement = statement match {
      case assignment: S.Assign if first.exists(_ eq assignment) => assignment.copy(typeHint = Some(ParsedType.Numeric))
      case _: S.FunctionDef | _: S.ClassDef => statement
      case other => mapBodies(other, update)
    }
    statements.map(update)
  }

  private def withWidenedLocals(definition: S.FunctionDef, module: Map[String, ParsedType], functions: Map[String, S.FunctionDef]): S.FunctionDef = {
    val parameters = definition.parameters.flatMap(parameter => parameter.typeHint.map(parameter.name -> _)).toMap
    val locals = variableTypes(definition.body, module ++ parameters, functions)
    definition.copy(body = widened(definition.body, locals -- parameters.keys))
  }

  /** Assignments of these statements, nested definitions aside, in source order. */
  private def assignmentsIn(statements: Seq[ParsedStatement]): Seq[S.Assign] = statements.flatMap {
    case assignment: S.Assign => Seq(assignment)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(assignmentsIn)
  }

  private def rewrite(statement: ParsedStatement, functions: Map[String, S.FunctionDef], calls: Seq[E.Call],
      fallback: Boolean): ParsedStatement =
    statement match {
      case definition: S.FunctionDef if definition.kind == ParsedFunctionKind.Function =>
        val parameters = definition.parameters.zipWithIndex.map { (parameter, index) =>
          parameter.typeHint.fold(parameter.copy(typeHint = parameterType(definition, parameter.name, index, functions, calls)))(_ => parameter)
        }
        val typed = definition.copy(parameters = parameters, body = definition.body.map(rewrite(_, functions, calls, fallback)))
        if typed.returnType.nonEmpty || !returnsValue(typed.body) then typed
        else returnedType(typed, functions).orElse(Option.when(fallback)(ParsedType.AnyValue))
          .fold(typed)(result => typed.copy(returnType = Some(result)))
      // A method that returns a value takes the type of what it returns too; a constructor returns nothing.
      case owner: S.ClassDef => owner.copy(methods = owner.methods.map { method =>
        if method.kind == ParsedFunctionKind.Constructor || method.returnType.nonEmpty || !returnsValue(method.body) then method
        else returnedType(method, functions).orElse(Option.when(fallback)(ParsedType.AnyValue))
          .fold(method)(result => method.copy(returnType = Some(result)))
      })
      case other => mapBodies(other, rewrite(_, functions, calls, fallback))
    }

  private def parameterType(definition: S.FunctionDef, name: String, index: Int, functions: Map[String, S.FunctionDef],
      calls: Seq[E.Call]): Option[ParsedType] = {
    val passed = calls.collect { case E.Call(Seq(`definition`.name), arguments) if arguments.size > index => arguments(index) }
      .map(typeOf(_, Map.empty, functions))
    val used = expressionsIn(definition.body).flatMap(usesAs(name, _, functions))
    agreed(passed ++ used)
  }

  /** The types a direct use of `name` requires: an argument of a typed function, or an arithmetic operand. */
  private def usesAs(name: String, expression: ParsedExpression, functions: Map[String, S.FunctionDef]): Seq[Option[ParsedType]] =
    expression match {
      case E.Call(Seq(callee), arguments) =>
        arguments.zipWithIndex.collect { case (E.Name(`name`), index) => argumentType(callee, index, functions) }
      case E.Binary(operator, left, right) if arithmetic(operator) && operator != "+" =>
        Seq(left, right).collect { case E.Name(`name`) => Some(someNumber) }
      case E.Binary("+", E.Name(`name`), other) => Seq(typeOf(other, Map.empty, functions).filter(isNumber).map(_ => someNumber))
      case E.Binary("+", other, E.Name(`name`)) => Seq(typeOf(other, Map.empty, functions).filter(isNumber).map(_ => someNumber))
      case _ => Nil
    }

  private def isNumber(parsed: ParsedType): Boolean = parsed == ParsedType.Numeric || parsed == ParsedType.Integer || parsed == someNumber

  private def asEvidence(parsed: ParsedType): ParsedType = parsed

  /** A parameter of a built-in or library command that takes decimal numbers takes whole ones too: only "a number". */
  private def argumentType(callee: String, index: Int, functions: Map[String, S.FunctionDef]): Option[ParsedType] =
    functions.get(callee).flatMap(_.parameters.lift(index).flatMap(_.typeHint)).map(asEvidence)
      .orElse(known(callee).flatMap(_.inputs.lift(index)).flatMap(input => parsedType(input.variableType))
        .map(found => if found == ParsedType.Numeric then someNumber else found))

  private def known(name: String): Option[BeDefineFunction] =
    TurtleCommand.resolveTurtleMethod(name)
      .orElse(DefaultDefinitions.builtinFunctionDefinitions.collectFirst { case (`name`, definition) => definition })

  private def returnedType(definition: S.FunctionDef, functions: Map[String, S.FunctionDef]): Option[ParsedType] = {
    val locals = definition.parameters.flatMap(parameter => parameter.typeHint.map(parameter.name -> _)).toMap
    agreed(returns(definition.body).map(typeOf(_, locals, functions)))
  }

  /** The type of an expression when it is evident from its form alone. */
  private def typeOf(expression: ParsedExpression, locals: Map[String, ParsedType], functions: Map[String, S.FunctionDef]): Option[ParsedType] =
    expression match {
      case E.Literal(raw) => parsedType(BeUseValue(BeDataValueLiteral(raw), None).staticInformationExpression.staticType)
      case E.Name(name) => locals.get(name).map(asEvidence)
      case E.Unary(operator, _) if logic(operator) => Some(ParsedType.Boolean)
      case E.Unary("-", operand) => typeOf(operand, locals, functions).filter(isNumber)
      case E.Binary(operator, _, _) if logic(operator) => Some(ParsedType.Boolean)
      case E.Binary(operator, left, right) if arithmetic(operator) =>
        (typeOf(left, locals, functions), typeOf(right, locals, functions)) match {
          case (Some(ParsedType.Integer), Some(ParsedType.Integer)) if operator != "/" && operator != "quotient" && operator != "fmod" =>
            Some(ParsedType.Integer)
          case (Some(first), Some(second)) if isNumber(first) && isNumber(second) => Some(ParsedType.Numeric)
          case (Some(ParsedType.Text), _) | (_, Some(ParsedType.Text)) if operator == "+" => Some(ParsedType.Text)
          case _ => None
        }
      case E.ListOf(_, Some(element)) => Some(ParsedType.ListOf(element))
      case E.ListOf(items, None) if items.nonEmpty => agreed(items.map(typeOf(_, locals, functions))).map(ParsedType.ListOf(_))
      case E.ListFilled(_, value, element) => element.orElse(typeOf(value, locals, functions)).map(ParsedType.ListOf(_))
      case E.Call(Seq(callee), _) =>
        functions.get(callee).flatMap(_.returnType).filterNot(_ == ParsedType.AnyValue).map(asEvidence)
          .orElse(known(callee).flatMap(_.outputs).flatMap(output => parsedType(output.variableType)))
      case _ => None
    }

  private def parsedType(dataType: BeDataType): Option[ParsedType] =
    if dataType == BeDataType.Int then Some(ParsedType.Integer)
    else if dataType == BeDataType.Numeric then Some(ParsedType.Numeric)
    else if dataType == BeDataType.Boolean then Some(ParsedType.Boolean)
    else if dataType == BeDataType.String then Some(ParsedType.Text)
    else None

  /** The single type all known evidence agrees on; unknown evidence is ignored, conflicting evidence is none. Numbers
    * agree as `Numeric` once one is fractional, as `Integer` if all are whole, and as `Numeric` if none says.
    */
  private def agreed(evidence: Seq[Option[ParsedType]]): Option[ParsedType] = evidence.flatten.distinct match {
    case Seq(single) => Some(if single == someNumber then ParsedType.Numeric else single)
    case numbers if numbers.nonEmpty && numbers.forall(isNumber) =>
      Some(if numbers.contains(ParsedType.Numeric) then ParsedType.Numeric
        else if numbers.contains(ParsedType.Integer) then ParsedType.Integer else ParsedType.Numeric)
    case _ => None
  }

  private def definitions(statements: Seq[ParsedStatement]): Seq[S.FunctionDef] = statements.flatMap {
    case definition: S.FunctionDef => definition +: definitions(definition.body)
    case other => bodies(other).flatMap(definitions)
  }

  private def returnsValue(statements: Seq[ParsedStatement]): Boolean = returns(statements).nonEmpty

  /** Values returned by this body, not counting nested definitions. */
  private def returns(statements: Seq[ParsedStatement]): Seq[ParsedExpression] = statements.flatMap {
    case S.Return(Some(value)) => Seq(value)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(returns)
  }

  private def callsIn(statements: Seq[ParsedStatement]): Seq[E.Call] =
    expressionsIn(statements, nested = true).flatMap(subexpressions).collect { case call: E.Call => call }

  /** The expressions of these statements; with `nested`, also those inside nested definitions and classes. */
  private def expressionsIn(statements: Seq[ParsedStatement], nested: Boolean = false): Seq[ParsedExpression] = statements.flatMap {
    case S.Declare(_, _, initial) => initial.toSeq.flatMap(subexpressions)
    case S.Assign(_, _, value) => subexpressions(value)
    case S.AssignMember(receiver, _, value) => subexpressions(receiver) ++ subexpressions(value)
    case S.AssignIndex(receiver, index, value) => Seq(receiver, index, value).flatMap(subexpressions)
    case S.If(condition, thenBody, elseBody) => subexpressions(condition) ++ expressionsIn(thenBody, nested) ++ expressionsIn(elseBody, nested)
    case S.While(condition, body) => subexpressions(condition) ++ expressionsIn(body, nested)
    case S.Repeat(times, body) => subexpressions(times) ++ expressionsIn(body, nested)
    case S.For(_, start, end, body, _, _) => subexpressions(start) ++ subexpressions(end) ++ expressionsIn(body, nested)
    case S.ForEach(_, list, body, _) => subexpressions(list) ++ expressionsIn(body, nested)
    case S.Return(value) => value.toSeq.flatMap(subexpressions)
    case S.Evaluate(value) => subexpressions(value)
    case definition: S.FunctionDef if nested => expressionsIn(definition.body, nested)
    case definition: S.ClassDef if nested => definition.methods.flatMap(method => expressionsIn(method.body, nested))
    case _ => Nil
  }

  private def subexpressions(expression: ParsedExpression): Seq[ParsedExpression] = expression +: (expression match {
    case E.Unary(_, operand) => subexpressions(operand)
    case E.Binary(_, left, right) => subexpressions(left) ++ subexpressions(right)
    case E.Call(_, arguments) => arguments.flatMap(subexpressions)
    case E.MethodCall(receiver, _, arguments) => subexpressions(receiver) ++ arguments.flatMap(subexpressions)
    case E.Member(receiver, _) => subexpressions(receiver)
    case E.Construct(_, arguments) => arguments.flatMap(subexpressions)
    case E.ListOf(items, _) => items.flatMap(subexpressions)
    case E.ListFilled(length, value, _) => subexpressions(length) ++ subexpressions(value)
    case E.Index(receiver, index, _) => subexpressions(receiver) ++ subexpressions(index)
    case _ => Nil
  })

  private def bodies(statement: ParsedStatement): Seq[Seq[ParsedStatement]] = statement match {
    case S.If(_, thenBody, elseBody) => Seq(thenBody, elseBody)
    case S.While(_, body) => Seq(body)
    case S.Repeat(_, body) => Seq(body)
    case S.For(_, _, _, body, _, _) => Seq(body)
    case S.ForEach(_, _, body, _) => Seq(body)
    case _ => Nil
  }

  private def mapBodies(statement: ParsedStatement, update: ParsedStatement => ParsedStatement): ParsedStatement = statement match {
    case branch: S.If => branch.copy(thenBody = branch.thenBody.map(update), elseBody = branch.elseBody.map(update))
    case loop: S.While => loop.copy(body = loop.body.map(update))
    case loop: S.Repeat => loop.copy(body = loop.body.map(update))
    case loop: S.For => loop.copy(body = loop.body.map(update))
    case loop: S.ForEach => loop.copy(body = loop.body.map(update))
    case other => other
  }
}
