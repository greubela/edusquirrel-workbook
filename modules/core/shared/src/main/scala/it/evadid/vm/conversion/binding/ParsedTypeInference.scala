package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.neutral.*
import it.evadid.vm.conversion.intrinsics.MathIntrinsics

import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.binding.TypeEvidence.{agreed, arithmetic, isNumber, logic}

/** Fills in the types an untyped source leaves out, before the shared tree is built, so that typed targets
  * such as Java receive compilable signatures.
  *
  *  - An unannotated parameter of a function, method or constructor takes the one type its evidence agrees on:
  *    the arguments passed to it (a constructor's through `Owner(…)`, a method's through any `….name(…)` call),
  *    and its own direct uses as an argument of a typed function or an operand of arithmetic.
  *    An instance field assigned from such a parameter takes its type.
  *  - A function that returns a value without declaring a result takes the one type its returned values
  *    share, otherwise `AnyValue`; it never stays a function returning nothing.
  *  - An untyped module variable or local takes, at its declaration or else its first assignment, the one type all values
  *    assigned to it in its scope agree on ([[withVariableTypes]]).
  *  - A starting value that is the default of the variable's type ([[NeutralExpression.TypeDefault]]) is no evidence.
  *
  * Annotations in the source are kept; conflicting or missing evidence leaves a parameter untyped. Whole literals and integer-preserving operations infer `Integer`; mixed numeric evidence widens to `Numeric`.
  */
private[conversion] object ParsedTypeInference {
  def infer(program: NeutralProgram): NeutralProgram = {
    // Signatures depend on each other through calls: rounds settle chains of helper functions before the
    // remaining results fall back to `AnyValue`.
    val settled = Iterator.iterate(program)(round(_, fallback = false)).sliding(2).collectFirst { case Seq(a, b) if a == b => a }
    withVariableTypes(round(settled.getOrElse(program), fallback = true))
  }

  /** `program` with each untyped variable typed at its untyped declaration, or else its first assignment, in its scope (the module, or a function or
    * method of which it is a local): it takes the one type all values assigned to it in that scope agree on, numbers of
    * both kinds widening to `Numeric`. A variable whose values disagree stays untyped, so binding reports the change of
    * its type. Runs once the signatures have settled, so the values' types are final.
    */
  private def withVariableTypes(program: NeutralProgram): NeutralProgram = {
    val functions = definitions(program.statements).map(definition => (definition.name, definition.parameters.size) -> definition).toMap
    val moduleNames = declared(program.statements) ++ untypedDeclarations(program.statements) ++ assignments(program.statements).map(_._1)
    val globalAssignments = definitions(program.statements).flatMap { definition =>
      val globals = definition.body.collect { case S.Global(names) => names }.flatten.toSet
      assignments(definition.body).filter((name, _) => globals(name))
    }
    val moduleTypes = scopeTypes(assignments(program.statements) ++ globalAssignments, declared(program.statements), Map.empty, functions)

    def function(definition: S.FunctionDef): S.FunctionDef = {
      val parameters = definition.parameters.flatMap(parameter => parameter.typeHint.map(parameter.name -> _)).toMap
      val globals = definition.body.collect { case S.Global(names) => names }.flatten.toSet
      // A local declared here hides the module variable of its name.
      val excluded = declared(definition.body) ++ definition.parameters.map(_.name) ++ globals ++ (moduleNames -- untypedDeclarations(definition.body))
      val locals = scopeTypes(assignments(definition.body), excluded, moduleTypes ++ parameters, functions)
      definition.copy(body = typedFirst(definition.body, locals, nested = true)._1)
    }

    def typedFirst(statements: Seq[NeutralStatement], types: Map[String, NeutralType], nested: Boolean,
        typed: Set[String] = Set.empty): (Seq[NeutralStatement], Set[String]) =
      statements.foldLeft((Vector.empty[NeutralStatement], typed)) { case ((done, seen), statement) =>
        statement match {
          case S.Declare(name, None, initial, origin) if !seen(name) => (done :+ S.Declare(name, types.get(name), initial, origin), seen + name)
          case S.Assign(name, None, value, origin) if !seen(name) && types.contains(name) =>
            (done :+ S.Assign(name, types.get(name), value, origin), seen + name)
          case definition: S.FunctionDef => (done :+ (if nested then definition else function(definition)), seen)
          case definition: S.ClassDef => (done :+ definition.copy(methods = definition.methods.map(function)), seen)
          case other =>
            val (rewritten, after) = bodies(other).foldLeft((Vector.empty[Seq[NeutralStatement]], seen)) { case ((built, known), body) =>
              val (inner, next) = typedFirst(body, types, nested, known)
              (built :+ inner, next)
            }
            (done :+ withBodies(other, rewritten), after)
        }
      }

    NeutralProgram(typedFirst(program.statements, moduleTypes, nested = false)._1)
  }

  /** The types of the variables assigned in a scope (`assigned`, as name and value), all but the `excluded` ones: each the
    * type its values agree on, settled over the variables that read each other.
    */
  private def scopeTypes(assigned: Seq[(String, NeutralExpression)], excluded: Set[String], outer: Map[String, NeutralType],
      functions: Map[(String, Int), S.FunctionDef]): Map[String, NeutralType] = {
    val values = assigned.filterNot((name, _) => excluded(name)).groupMap(_._1)(_._2)

    def step(known: Map[String, NeutralType]): Map[String, NeutralType] =
      values.flatMap((name, assignedValues) => agreed(assignedValues.map(typeOf(_, outer ++ known, functions))).filterNot(_ == NeutralType.AnyValue).map(name -> _))

    Iterator.iterate(Map.empty[String, NeutralType])(step).sliding(2).collectFirst { case Seq(a, b) if a == b => a }.getOrElse(Map.empty)
  }

  /** The untyped assignments of these statements (untyped declarations' values included), in source order, not counting
    * nested definitions.
    */
  private def assignments(statements: Seq[NeutralStatement]): Seq[(String, NeutralExpression)] = statements.flatMap {
    case S.Assign(name, None, value, _) => Seq(name -> value)
    case S.Declare(name, None, Some(value), _) => Seq(name -> value)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(assignments)
  }

  /** The variables these statements declare with a type, not counting nested definitions. */
  private def declared(statements: Seq[NeutralStatement]): Set[String] = statements.flatMap {
    case S.Declare(name, Some(_), _, _) => Seq(name)
    case S.Assign(name, Some(_), _, _) => Seq(name)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(declared)
  }.toSet

  /** The variables these statements declare without a type, not counting nested definitions. */
  private def untypedDeclarations(statements: Seq[NeutralStatement]): Set[String] = statements.flatMap {
    case S.Declare(name, None, _, _) => Seq(name)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(untypedDeclarations)
  }.toSet

  private def round(program: NeutralProgram, fallback: Boolean): NeutralProgram = {
    // Overloads differ in their number of parameters; a call reaches the one of its number of arguments.
    val functions = definitions(program.statements).map(definition => (definition.name, definition.parameters.size) -> definition).toMap
    val calls = callsIn(program.statements)
    val memberCalls = expressionsIn(program.statements, nested = true).flatMap(subexpressions).collect {
      case call@(_: E.Call | _: E.Construct | _: E.MethodCall) => call
    }
    val moduleTypes = variableTypes(program.statements, Map.empty, functions)
    NeutralProgram(program.statements.map(rewrite(_, functions, calls, memberCalls, fallback, moduleTypes)))
  }

  private def rewrite(statement: NeutralStatement, functions: Map[(String, Int), S.FunctionDef], calls: Seq[E.Call],
      memberCalls: Seq[NeutralExpression], fallback: Boolean, moduleTypes: Map[String, NeutralType]): NeutralStatement =
    statement match {
      case definition: S.FunctionDef if definition.kind == NeutralFunctionKind.Function =>
        val parameters = definition.parameters.zipWithIndex.map { (parameter, index) =>
          parameter.typeHint.fold(parameter.copy(typeHint = parameterType(definition, parameter.name, index, functions, calls, moduleTypes)))(_ => parameter)
        }
        val typed = definition.copy(parameters = parameters, body = definition.body.map(rewrite(_, functions, calls, memberCalls, fallback, moduleTypes)))
        if typed.returnType.nonEmpty || !returnsValue(typed.body) then typed
        else returnedType(typed, functions, moduleTypes).orElse(Option.when(fallback)(NeutralType.AnyValue))
          .fold(typed)(result => typed.copy(returnType = Some(result)))
      case definition: S.ClassDef =>
        val methods = definition.methods.map(method => method.copy(parameters = method.parameters.zipWithIndex.map { (parameter, index) =>
          parameter.typeHint.fold(parameter.copy(typeHint = memberParameterType(definition.name, method, definition.methods.count(_.name == method.name) > 1,
            parameter.name, index, functions, memberCalls, moduleTypes)))(_ => parameter)
        }))
        val retyped = definition.methods.map(_.parameters).zip(methods.map(_.parameters)).toMap
        definition.copy(methods = methods, fields = definition.fields.map(field =>
          field.copy(assigned = field.assigned.map((value, parameters) => (value, retyped.getOrElse(parameters, parameters))))))
      case other => mapBodies(other, rewrite(_, functions, calls, memberCalls, fallback, moduleTypes))
    }

  /** Whether a call passing `arguments` reaches the `index`th of `parameters` parameters: a call reaches the overload of
    * its number of arguments, or the function of its name when there are no overloads.
    */
  private def reaches(arguments: Seq[NeutralExpression], index: Int, parameters: Int, overloaded: Boolean): Boolean =
    arguments.size == parameters || !overloaded && arguments.size > index

  /** The function a call of `callee` with `arity` arguments reaches ([[reaches]]). */
  private def called(functions: Map[(String, Int), S.FunctionDef], callee: String, arity: Int): Option[S.FunctionDef] =
    functions.get(callee -> arity).orElse(functions.collect { case ((`callee`, _), definition) => definition }.toList match {
      case List(only) => Some(only)
      case _ => None
    })

  private def memberParameterType(owner: String, method: S.FunctionDef, overloaded: Boolean, name: String, index: Int,
      functions: Map[(String, Int), S.FunctionDef], calls: Seq[NeutralExpression], moduleTypes: Map[String, NeutralType]): Option[NeutralType] = {
    def reached(arguments: Seq[NeutralExpression]) = Option.when(reaches(arguments, index, method.parameters.size, overloaded))(arguments(index))

    val passed = calls.flatMap {
      case E.Construct(`owner`, arguments) if method.kind == NeutralFunctionKind.Constructor => arguments.lift(index)
      case E.Call(Seq(`owner`), arguments) if method.kind == NeutralFunctionKind.Constructor => arguments.lift(index)
      case E.Call(path, arguments) if method.kind != NeutralFunctionKind.Constructor && path.size > 1 && path.last == method.name => reached(arguments)
      case E.MethodCall(_, method.name, arguments) if method.kind != NeutralFunctionKind.Constructor => reached(arguments)
      case _ => None
    }.map(typeOf(_, moduleTypes, functions))
    val used = expressionsIn(method.body).flatMap(usesAs(name, _, functions))
    agreed(passed).orElse(agreed(used))
  }

  private def parameterType(definition: S.FunctionDef, name: String, index: Int, functions: Map[(String, Int), S.FunctionDef],
      calls: Seq[E.Call], moduleTypes: Map[String, NeutralType]): Option[NeutralType] = {
    val overloaded = functions.keys.count(_._1 == definition.name) > 1
    val passed = calls.collect { case E.Call(Seq(`definition`.name), arguments)
        if reaches(arguments, index, definition.parameters.size, overloaded) => arguments(index)
      }
      .map(typeOf(_, moduleTypes, functions))
    val used = expressionsIn(definition.body).flatMap(usesAs(name, _, functions))
    agreed(passed).orElse(agreed(used))
  }

  /** The types a direct use of `name` requires: an argument of a typed function, or an arithmetic operand. */
  private def usesAs(name: String, expression: NeutralExpression, functions: Map[(String, Int), S.FunctionDef]): Seq[Option[NeutralType]] =
    expression match {
      case E.Call(Seq(callee), arguments) =>
        arguments.zipWithIndex.collect { case (E.Name(`name`), index) => argumentType(callee, arguments.size, index, functions) }
      case E.Binary(operator, E.Name(`name`), other) if arithmetic(operator) =>
        Seq(typeOf(other, Map.empty, functions).filter(isNumber))
      case E.Binary(operator, other, E.Name(`name`)) if arithmetic(operator) =>
        Seq(typeOf(other, Map.empty, functions).filter(isNumber))
      case _ => Nil
    }

  private def argumentType(callee: String, arity: Int, index: Int, functions: Map[(String, Int), S.FunctionDef]): Option[NeutralType] =
    called(functions, callee, arity).flatMap(_.parameters.lift(index).flatMap(_.typeHint))
      .orElse(known(callee).flatMap(_.inputs.lift(index)).flatMap(input => parsedType(input.variableType)))

  private def known(name: String): Option[BeDefineFunction] = TypeEvidence.library(name)

  private def returnedType(definition: S.FunctionDef, functions: Map[(String, Int), S.FunctionDef], moduleTypes: Map[String, NeutralType]): Option[NeutralType] = {
    val parameters = moduleTypes ++ definition.parameters.flatMap(parameter => parameter.typeHint.map(parameter.name -> _)).toMap
    val locals = variableTypes(definition.body, parameters, functions)
    agreed(returns(definition.body).map(typeOf(_, locals, functions)))
  }

  /** Source-order evidence for values passed through module variables and locals. Functions own their scopes. */
  private def variableTypes(statements: Seq[NeutralStatement], initial: Map[String, NeutralType],
      functions: Map[(String, Int), S.FunctionDef]): Map[String, NeutralType] = statements.foldLeft(initial) { (known, statement) =>
    def assigned(name: String, hint: Option[NeutralType], value: Option[E]) =
      hint.orElse(value.flatMap(typeOf(_, known, functions))).fold(known)(kind => known.updated(name, kind))

    statement match {
      case S.Assign(name, hint, value, _) => assigned(name, hint, Some(value))
      case S.Declare(name, hint, value, _) => assigned(name, hint, value)
      case _: S.FunctionDef | _: S.ClassDef => known
      case other => bodies(other).foldLeft(known)((scope, body) => variableTypes(body, scope, functions))
    }
  }

  /** The type of an expression when it is evident from its form alone. */
  private def typeOf(expression: NeutralExpression, locals: Map[String, NeutralType], functions: Map[(String, Int), S.FunctionDef]): Option[NeutralType] =
    expression match {
      case E.Literal(raw) => parsedType(TypeEvidence.literal(raw))
      case E.Name(name) => locals.get(name)
      case E.Unary(operator, _) if logic(operator) => Some(NeutralType.Boolean)
      case E.Unary(NeutralOperator.Minus, operand) => typeOf(operand, locals, functions).filter(isNumber)
      case E.Binary(NeutralOperator.BitOr | NeutralOperator.BitAnd | NeutralOperator.Minus, left, right)
        if typeOf(left, locals, functions).exists(_.isInstanceOf[NeutralType.SetOf]) && typeOf(right, locals, functions).exists(_.isInstanceOf[NeutralType.SetOf]) =>
        typeOf(left, locals, functions)
      case E.Binary(operator, _, _) if logic(operator) => Some(NeutralType.Boolean)
      case E.Binary(operator, left, right) if arithmetic(operator) =>
        (typeOf(left, locals, functions), typeOf(right, locals, functions)) match {
          case (Some(a), Some(b)) if isNumber(a) && isNumber(b) =>
            Some(if a == NeutralType.Integer && b == NeutralType.Integer &&
              operator != NeutralOperator.Divide &&
              (operator != NeutralOperator.Power || E.wholeNumber(right).exists(_ >= 0)) then NeutralType.Integer else NeutralType.Numeric)
          case (Some(NeutralType.Text), _) | (_, Some(NeutralType.Text)) if operator == NeutralOperator.Plus => Some(NeutralType.Text)
          case _ => None
        }
      case E.ListOf(_, Some(element)) => Some(NeutralType.ListOf(element))
      case E.ListOf(items, None) if items.nonEmpty => agreed(items.map(typeOf(_, locals, functions))).map(NeutralType.ListOf(_))
      case E.ListFilled(_, value, element) => element.orElse(typeOf(value, locals, functions)).map(NeutralType.ListOf(_))
      case E.ListTable(_, _, value, element) => element.orElse(typeOf(value, locals, functions)).map(item => NeutralType.ListOf(NeutralType.ListOf(item)))
      case E.SetOf(_, Some(element)) => Some(NeutralType.SetOf(element))
      case E.SetOf(items, None) if items.nonEmpty => agreed(items.map(typeOf(_, locals, functions))).map(NeutralType.SetOf(_))
      case E.DictOf(_, Some((key, value))) => Some(NeutralType.DictOf(key, value))
      case E.DictOf(entries, None) if entries.nonEmpty =>
        for {
          key <- agreed(entries.map((key, _) => typeOf(key, locals, functions)))
          value <- agreed(entries.map((_, value) => typeOf(value, locals, functions)))
        } yield NeutralType.DictOf(key, value)
      case E.CollectionOperation(NeutralCollectionOperation.Contains, _, _) => Some(NeutralType.Boolean)
      case E.CollectionOperation(NeutralCollectionOperation.Update(operator), target, Seq(change)) => typeOf(E.Binary(operator, target, change), locals, functions)
      case E.CollectionOperation(operation, source, _) => typeOf(source, locals, functions).collect {
        case NeutralType.ListOf(item) if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(item)
        case NeutralType.SetOf(item) if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(item)
        case NeutralType.DictOf(key, _) if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(key)
        case NeutralType.ListOf(item) if operation == NeutralCollectionOperation.ToSet => NeutralType.SetOf(item)
        case NeutralType.SetOf(item) if operation == NeutralCollectionOperation.ToSet => NeutralType.SetOf(item)
        case NeutralType.DictOf(key, _) if operation == NeutralCollectionOperation.ToSet => NeutralType.SetOf(key)
        case dict: NeutralType.DictOf if operation == NeutralCollectionOperation.ToDict => dict
      }
      case E.Call(Seq(callee), arguments) if known(callee).flatMap(_.intrinsic).exists(MathIntrinsics.integerPreserving) &&
        arguments.nonEmpty && arguments.forall(typeOf(_, locals, functions).contains(NeutralType.Integer)) => Some(NeutralType.Integer)
      case E.Call(Seq(callee), arguments) =>
        called(functions, callee, arguments.size).flatMap(_.returnType).filterNot(_ == NeutralType.AnyValue)
          .orElse(known(callee).flatMap(_.outputs).flatMap(output => parsedType(output.variableType)))
      case _ => None
    }

  /** A type as evidence: only numbers, truth values and text are; other types give none. */
  private def parsedType(dataType: BeDataType): Option[NeutralType] =
    Some(TypeEvidence.neutral(dataType)).filter(Set(NeutralType.Integer, NeutralType.Numeric, NeutralType.Boolean, NeutralType.Text))

  private def definitions(statements: Seq[NeutralStatement]): Seq[S.FunctionDef] = statements.flatMap {
    case definition: S.FunctionDef => definition +: definitions(definition.body)
    case other => bodies(other).flatMap(definitions)
  }

  private def returnsValue(statements: Seq[NeutralStatement]): Boolean = returns(statements).nonEmpty

  /** Values returned by this body, not counting nested definitions. */
  private def returns(statements: Seq[NeutralStatement]): Seq[NeutralExpression] = statements.flatMap {
    case S.Return(Some(value), _) => Seq(value)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(returns)
  }

  private def callsIn(statements: Seq[NeutralStatement]): Seq[E.Call] =
    expressionsIn(statements, nested = true).flatMap(subexpressions).collect { case call: E.Call => call }

  /** The expressions of these statements; with `nested`, also those inside nested definitions and classes. */
  private def expressionsIn(statements: Seq[NeutralStatement], nested: Boolean = false): Seq[NeutralExpression] = statements.flatMap {
    case S.Declare(_, _, initial, _) => initial.toSeq.flatMap(subexpressions)
    case S.Assign(_, _, value, _) => subexpressions(value)
    case S.AssignMember(receiver, _, value, _) => subexpressions(receiver) ++ subexpressions(value)
    case S.AssignIndex(receiver, index, value, _, _) => Seq(receiver, index, value).flatMap(subexpressions)
    case S.DeleteIndex(receiver, index, _) => Seq(receiver, index).flatMap(subexpressions)
    case S.If(condition, thenBody, elseBody, _) => subexpressions(condition) ++ expressionsIn(thenBody, nested) ++ expressionsIn(elseBody, nested)
    case S.While(condition, body, _) => subexpressions(condition) ++ expressionsIn(body, nested)
    case S.Repeat(times, body, _, _) => subexpressions(times) ++ expressionsIn(body, nested)
    case S.For(_, start, end, body, _, _, _, _) => subexpressions(start) ++ subexpressions(end) ++ expressionsIn(body, nested)
    case S.ForEach(_, collection, body, _) => subexpressions(collection) ++ expressionsIn(body, nested)
    case S.Return(value, _) => value.toSeq.flatMap(subexpressions)
    case S.Evaluate(value, _) => subexpressions(value)
    case definition: S.FunctionDef if nested => expressionsIn(definition.body, nested)
    case definition: S.ClassDef if nested => definition.methods.flatMap(method => expressionsIn(method.body, nested))
    case _ => Nil
  }

  private def subexpressions(expression: NeutralExpression): Seq[NeutralExpression] = expression +: (expression match {
    case E.Unary(_, operand) => subexpressions(operand)
    case E.Binary(_, left, right) => subexpressions(left) ++ subexpressions(right)
    case E.Call(_, arguments) => arguments.flatMap(subexpressions)
    case E.MethodCall(receiver, _, arguments) => subexpressions(receiver) ++ arguments.flatMap(subexpressions)
    case E.Member(receiver, _) => subexpressions(receiver)
    case E.Construct(_, arguments) => arguments.flatMap(subexpressions)
    case E.ListOf(items, _) => items.flatMap(subexpressions)
    case E.ListFilled(length, value, _) => subexpressions(length) ++ subexpressions(value)
    case E.ListTable(rows, columns, value, _) => Seq(rows, columns, value).flatMap(subexpressions)
    case E.Index(receiver, index, _, _) => subexpressions(receiver) ++ subexpressions(index)
    case E.ListOperation(_, list, arguments, _, _) => subexpressions(list) ++ arguments.flatMap(subexpressions)
    case E.SetOf(items, _) => items.flatMap(subexpressions)
    case E.DictOf(entries, _) => entries.flatMap((key, value) => subexpressions(key) ++ subexpressions(value))
    case E.CollectionOperation(_, collection, arguments) => subexpressions(collection) ++ arguments.flatMap(subexpressions)
    case _ => Nil
  })

  private def bodies(statement: NeutralStatement): Seq[Seq[NeutralStatement]] = statement match {
    case S.If(_, thenBody, elseBody, _) => Seq(thenBody, elseBody)
    case S.While(_, body, _) => Seq(body)
    case S.Repeat(_, body, _, _) => Seq(body)
    case S.For(_, _, _, body, _, _, _, _) => Seq(body)
    case S.ForEach(_, _, body, _) => Seq(body)
    case _ => Nil
  }

  /** `statement` with its [[bodies]] replaced, in their order. */
  private def withBodies(statement: NeutralStatement, replaced: Seq[Seq[NeutralStatement]]): NeutralStatement = statement match {
    case branch: S.If => branch.copy(thenBody = replaced(0), elseBody = replaced(1))
    case loop: S.While => loop.copy(body = replaced(0))
    case loop: S.Repeat => loop.copy(body = replaced(0))
    case loop: S.For => loop.copy(body = replaced(0))
    case loop: S.ForEach => loop.copy(body = replaced(0))
    case other => other
  }

  private def mapBodies(statement: NeutralStatement, update: NeutralStatement => NeutralStatement): NeutralStatement = statement match {
    case branch: S.If => branch.copy(thenBody = branch.thenBody.map(update), elseBody = branch.elseBody.map(update))
    case loop: S.While => loop.copy(body = loop.body.map(update))
    case loop: S.Repeat => loop.copy(body = loop.body.map(update))
    case loop: S.For => loop.copy(body = loop.body.map(update))
    case loop: S.ForEach => loop.copy(body = loop.body.map(update))
    case other => other
  }
}
