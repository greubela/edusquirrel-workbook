package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.neutral.*
import it.evadid.vm.conversion.intrinsics.MathIntrinsics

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
  *  - An untyped attribute that starts as `None` takes the one type of object, text or collection assigned to it anywhere
  *    ([[attributeType]]).
  *  - A function or method that returns a value without declaring a result takes the one type its returned values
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
    withVariableTypes(round(settled(program)(round(_, fallback = false)), fallback = true))
  }

  /** `program` with each untyped variable typed at its untyped declaration, or else its first assignment, in its scope (the module, or a function or
    * method of which it is a local): it takes the one type all values assigned to it in that scope agree on, numbers of
    * both kinds widening to `Numeric`. A variable whose values disagree stays untyped, so binding reports the change of
    * its type. Runs once the signatures have settled, so the values' types are final.
    */
  private def withVariableTypes(program: NeutralProgram): NeutralProgram = {
    val code = KnownCode.of(program.statements)
    val moduleNames = declared(program.statements) ++ untypedDeclarations(program.statements) ++ assignments(program.statements).map(_._1)
    val globalAssignments = definitions(program.statements).flatMap { definition =>
      val globals = definition.body.collect { case S.Global(names) => names }.flatten.toSet
      assignments(definition.body).filter((name, _) => globals(name))
    }
    val moduleTypes = scopeTypes(assignments(program.statements) ++ globalAssignments, declared(program.statements), Map.empty, code)

    def function(code: KnownCode)(definition: S.FunctionDef): S.FunctionDef = {
      val parameters = hinted(definition.parameters)
      val globals = definition.body.collect { case S.Global(names) => names }.flatten.toSet
      // A local declared here hides the module variable of its name.
      val excluded = declared(definition.body) ++ definition.parameters.map(_.name) ++ globals ++ (moduleNames -- untypedDeclarations(definition.body))
      val locals = scopeTypes(assignments(definition.body), excluded, moduleTypes ++ parameters, code)
      definition.copy(body = typedFirst(definition.body, locals, nested = true)._1)
    }

    def typedFirst(statements: Seq[NeutralStatement], types: Map[String, NeutralType], nested: Boolean,
        typed: Set[String] = Set.empty): (Seq[NeutralStatement], Set[String]) =
      statements.foldLeft((Vector.empty[NeutralStatement], typed)) { case ((done, seen), statement) =>
        statement match {
          case S.Declare(name, None, initial, origin) if !seen(name) => (done :+ S.Declare(name, types.get(name), initial, origin), seen + name)
          case S.Assign(name, None, value, origin) if !seen(name) && types.contains(name) =>
            (done :+ S.Assign(name, types.get(name), value, origin), seen + name)
          case definition: S.FunctionDef => (done :+ (if nested then definition else function(code)(definition)), seen)
          case definition: S.ClassDef => (done :+ definition.copy(methods = definition.methods.map(function(code.in(definition)))), seen)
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
      code: KnownCode): Map[String, NeutralType] = {
    val values = assigned.filterNot((name, _) => excluded(name)).groupMap(_._1)(_._2)

    def step(known: Map[String, NeutralType]): Map[String, NeutralType] =
      values.flatMap((name, assignedValues) => agreed(assignedValues.map(typeOf(_, outer ++ known, code))).filterNot(_ == NeutralType.AnyValue).map(name -> _))

    settled(Map.empty[String, NeutralType])(step)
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
    val code = KnownCode.of(program.statements)
    val moduleTypes = variableTypes(program.statements, Map.empty, code)
    val scopes = scopesOf(program.statements, moduleTypes, code)
    val calls = scopes.flatMap(scope => expressionsIn(scope.statements).flatMap(call => argumentsOf(call).map(arguments => TypedCall(call, arguments.map(scope.typeOf)))))
    val assigned = scopes.flatMap(attributeAssignments)
    NeutralProgram(program.statements.map(rewrite(_, code, calls, fallback, moduleTypes)).map {
      case owner: S.ClassDef => owner.copy(fields = owner.fields.map(field =>
        if field.typeHint.nonEmpty || !startsAsNone(field) then field else field.copy(typeHint = attributeType(owner.name, field.name, assigned))))
      case other => other
    })
  }

  /** What the program's definitions tell about its expressions.
    *
    * @param callables  what a call reaches by its name and number of arguments: the functions, and the classes, each as the
    *                   function making an object of it
    * @param classes    the classes by name
    * @param attributes the types of the attributes, by class and name, as far as known
    * @param self       the class whose code it is, whose object `self` names
    */
  private final case class KnownCode(callables: Map[(String, Int), S.FunctionDef], classes: Map[String, S.ClassDef],
      attributes: Map[(String, String), NeutralType] = Map.empty, self: Option[String] = None) {
    def in(owner: S.ClassDef): KnownCode = copy(self = Some(owner.name))
  }

  private object KnownCode {
    def of(statements: Seq[NeutralStatement]): KnownCode = {
      val owners = statements.collect { case owner: S.ClassDef => owner }
      val constructed = owners.map(owner => S.FunctionDef(owner.name, owner.methods.find(_.kind == NeutralFunctionKind.Constructor).fold(Nil)(_.parameters),
        Some(NeutralType.Named(owner.name)), Nil, NeutralFunctionKind.Constructor))
      val code = KnownCode((constructed ++ definitions(statements)).map(definition => (definition.name, definition.parameters.size) -> definition).toMap,
        owners.map(owner => owner.name -> owner).toMap)

      // Attributes start with values of each other.
      def step(attributes: Map[(String, String), NeutralType]): Map[(String, String), NeutralType] = owners.flatMap { owner =>
        owner.fields.distinctBy(_.name).flatMap { field =>
          val (value, parameters) = field.initial.map(_ -> Seq.empty[NeutralParameter]).orElse(field.assigned).unzip
          field.typeHint.orElse(value.flatMap(typeOf(_, hinted(parameters.toSeq.flatten), code.copy(attributes = attributes).in(owner))))
            .map((owner.name, field.name) -> _)
        }
      }.toMap

      code.copy(attributes = settled(Map.empty[(String, String), NeutralType])(step))
    }
  }

  /** The types `parameters` declare, by name. */
  private def hinted(parameters: Seq[NeutralParameter]): Map[String, NeutralType] =
    parameters.flatMap(parameter => parameter.typeHint.map(parameter.name -> _)).toMap

  /** `start` after as many steps of `next` as change it. */
  private def settled[T](start: T)(next: T => T): T =
    Iterator.iterate(start)(next).sliding(2).collectFirst { case Seq(a, b) if a == b => a }.getOrElse(start)

  /** The `statements` of the module, a function or a method, whose variables have `types`. */
  private final case class Scope(statements: Seq[NeutralStatement], types: Map[String, NeutralType], code: KnownCode) {
    def typeOf(expression: NeutralExpression): Option[NeutralType] = ParsedTypeInference.typeOf(expression, types, code)
  }

  /** The scope of `statements` and those of the functions and methods they define. */
  private def scopesOf(statements: Seq[NeutralStatement], types: Map[String, NeutralType], code: KnownCode): Seq[Scope] = {
    def functions(defined: Seq[S.FunctionDef], code: KnownCode) =
      defined.flatMap(definition => scopesOf(definition.body, variableTypes(definition.body, types ++ hinted(definition.parameters), code), code))

    Scope(statements, types, code) +: (functions(definedIn(statements), code) ++
      statements.collect { case owner: S.ClassDef => functions(owner.methods, code.in(owner)) }.flatten)
  }

  /** A call with the types of its arguments, as far as known. */
  private final case class TypedCall(call: NeutralExpression, arguments: Seq[Option[NeutralType]])

  private def argumentsOf(expression: NeutralExpression): Option[Seq[NeutralExpression]] = expression match {
    case E.Call(_, arguments) => Some(arguments)
    case E.Construct(_, arguments) => Some(arguments)
    case E.MethodCall(_, _, arguments) => Some(arguments)
    case _ => None
  }

  /** An assignment of a value of `valueType` to the attribute `name` of an object of the class `owner`, as far as known. */
  private final case class AttributeAssignment(owner: Option[String], name: String, valueType: Option[NeutralType])

  private def attributeAssignments(scope: Scope): Seq[AttributeAssignment] = scope.statements.flatMap {
    case S.AssignMember(receiver, name, value, _) =>
      Seq(AttributeAssignment(scope.typeOf(receiver).collect { case NeutralType.Named(owner) => owner }, name, scope.typeOf(value)))
    case other => bodies(other).flatMap(body => attributeAssignments(scope.copy(statements = body)))
  }

  private def startsAsNone(field: S.Field): Boolean = (field.initial ++ field.assigned.map(_._1)).headOption.contains(E.NoneValue)

  /** The type of the attribute `name` of `owner`, which starts as `None`: the one its `assigned` values agree on, if a
    * variable of that type can be empty in every language (Java's numbers and truth values cannot).
    */
  private def attributeType(owner: String, name: String, assigned: Seq[AttributeAssignment]): Option[NeutralType] =
    agreed(assigned.collect { case AttributeAssignment(receiver, `name`, valueType) if receiver.forall(_ == owner) => valueType })
      .filterNot(found => isNumber(found) || found == NeutralType.Boolean)

  private def rewrite(statement: NeutralStatement, code: KnownCode, calls: Seq[TypedCall], fallback: Boolean,
      moduleTypes: Map[String, NeutralType]): NeutralStatement =
    statement match {
      case definition: S.FunctionDef if definition.kind == NeutralFunctionKind.Function =>
        val parameters = definition.parameters.zipWithIndex.map { (parameter, index) =>
          parameter.typeHint.fold(parameter.copy(typeHint = parameterType(definition, parameter.name, index, code, calls)))(_ => parameter)
        }
        withResult(definition.copy(parameters = parameters, body = definition.body.map(rewrite(_, code, calls, fallback, moduleTypes))),
          code, fallback, moduleTypes)
      case definition: S.ClassDef =>
        val own = code.in(definition)
        val methods = definition.methods.map(method => withResult(method.copy(parameters = method.parameters.zipWithIndex.map { (parameter, index) =>
          parameter.typeHint.fold(parameter.copy(typeHint = memberParameterType(definition.name, method, definition.methods.count(_.name == method.name) > 1,
            parameter.name, index, own, calls)))(_ => parameter)
        }), own, fallback, moduleTypes))
        val retyped = definition.methods.map(_.parameters).zip(methods.map(_.parameters)).toMap
        definition.copy(methods = methods, fields = definition.fields.map(field =>
          field.copy(assigned = field.assigned.map((value, parameters) => (value, retyped.getOrElse(parameters, parameters))))))
      case other => mapBodies(other, rewrite(_, code, calls, fallback, moduleTypes))
    }

  /** `definition`, which returns a value without declaring a result, with the type its returned values share. */
  private def withResult(definition: S.FunctionDef, code: KnownCode, fallback: Boolean, moduleTypes: Map[String, NeutralType]): S.FunctionDef =
    if definition.returnType.nonEmpty || !returnsValue(definition.body) then definition
    else returnedType(definition, code, moduleTypes).orElse(Option.when(fallback)(NeutralType.AnyValue))
      .fold(definition)(result => definition.copy(returnType = Some(result)))

  /** Whether a call passing `arguments` many values reaches the `index`th of `parameters` parameters: a call reaches the overload of
    * its number of arguments, or the function of its name when there are no overloads.
    */
  private def reaches(arguments: Int, index: Int, parameters: Int, overloaded: Boolean): Boolean =
    arguments == parameters || !overloaded && arguments > index

  /** The function a call of `callee` with `arity` arguments reaches ([[reaches]]). */
  private def called(code: KnownCode, callee: String, arity: Int): Option[S.FunctionDef] =
    code.callables.get(callee -> arity).orElse(code.callables.collect { case ((`callee`, _), definition) => definition }.toList match {
      case List(only) => Some(only)
      case _ => None
    })

  private def memberParameterType(owner: String, method: S.FunctionDef, overloaded: Boolean, name: String, index: Int,
      code: KnownCode, calls: Seq[TypedCall]): Option[NeutralType] = {
    def reached(arguments: Seq[Option[NeutralType]]) = Option.when(reaches(arguments.size, index, method.parameters.size, overloaded))(arguments(index))

    val constructs = method.kind == NeutralFunctionKind.Constructor
    val passed = calls.flatMap {
      case TypedCall(E.Construct(`owner`, _), arguments) if constructs => arguments.lift(index)
      case TypedCall(E.Call(Seq(`owner`), _), arguments) if constructs => arguments.lift(index)
      case TypedCall(E.Call(path, _), arguments) if !constructs && path.size > 1 && path.last == method.name => reached(arguments)
      case TypedCall(E.MethodCall(_, method.name, _), arguments) if !constructs => reached(arguments)
      case _ => None
    }
    val used = expressionsIn(method.body).flatMap(usesAs(name, _, code))
    agreed(passed).orElse(agreed(used))
  }

  private def parameterType(definition: S.FunctionDef, name: String, index: Int, code: KnownCode,
      calls: Seq[TypedCall]): Option[NeutralType] = {
    val overloaded = code.callables.keys.count(_._1 == definition.name) > 1
    val passed = calls.collect { case TypedCall(E.Call(Seq(definition.name), _), arguments)
      if reaches(arguments.size, index, definition.parameters.size, overloaded) => arguments(index)
    }
    val used = expressionsIn(definition.body).flatMap(usesAs(name, _, code))
    agreed(passed).orElse(agreed(used))
  }

  /** The types a direct use of `name` requires: an argument of a typed function, or an arithmetic operand. */
  private def usesAs(name: String, expression: NeutralExpression, code: KnownCode): Seq[Option[NeutralType]] =
    expression match {
      case E.Call(Seq(callee), arguments) =>
        arguments.zipWithIndex.collect { case (E.Name(`name`), index) => argumentType(callee, arguments.size, index, code) }
      case E.Binary(operator, E.Name(`name`), other) if arithmetic(operator) =>
        Seq(typeOf(other, Map.empty, code).filter(isNumber))
      case E.Binary(operator, other, E.Name(`name`)) if arithmetic(operator) =>
        Seq(typeOf(other, Map.empty, code).filter(isNumber))
      case _ => Nil
    }

  private def argumentType(callee: String, arity: Int, index: Int, code: KnownCode): Option[NeutralType] =
    called(code, callee, arity).flatMap(_.parameters.lift(index).flatMap(_.typeHint))
      .orElse(TypeEvidence.library(callee).flatMap(_.inputs.lift(index)).flatMap(input => parsedType(input.variableType)))

  private def returnedType(definition: S.FunctionDef, code: KnownCode, moduleTypes: Map[String, NeutralType]): Option[NeutralType] = {
    val locals = variableTypes(definition.body, moduleTypes ++ hinted(definition.parameters), code)
    agreed(returns(definition.body).map(typeOf(_, locals, code)))
  }

  /** Source-order evidence for values passed through module variables and locals. Functions own their scopes. */
  private def variableTypes(statements: Seq[NeutralStatement], initial: Map[String, NeutralType],
      code: KnownCode): Map[String, NeutralType] = statements.foldLeft(initial) { (known, statement) =>
    def assigned(name: String, hint: Option[NeutralType], value: Option[E]) =
      hint.orElse(value.flatMap(typeOf(_, known, code))).fold(known)(kind => known.updated(name, kind))

    statement match {
      case S.Assign(name, hint, value, _) => assigned(name, hint, Some(value))
      case S.Declare(name, hint, value, _) => assigned(name, hint, value)
      case _: S.FunctionDef | _: S.ClassDef => known
      case other => bodies(other).foldLeft(known)((scope, body) => variableTypes(body, scope, code))
    }
  }

  /** The type of an expression when it is evident from its form alone. */
  private def typeOf(expression: NeutralExpression, locals: Map[String, NeutralType], code: KnownCode): Option[NeutralType] =
    expression match {
      case E.Literal(raw) => parsedType(TypeEvidence.literal(raw))
      case E.Name(name) => locals.get(name)
      case E.Self => code.self.map(NeutralType.Named(_))
      case E.Member(receiver, name) => typeOf(receiver, locals, code).collect { case NeutralType.Named(owner) => owner -> name }.flatMap(code.attributes.get)
      case E.MethodCall(receiver, name, arguments) => typeOf(receiver, locals, code).collect { case NeutralType.Named(owner) => owner }
        .flatMap(methodResult(_, name, arguments.size, code))
      case E.Unary(operator, _) if logic(operator) => Some(NeutralType.Boolean)
      case E.Unary(NeutralOperator.Minus, operand) => typeOf(operand, locals, code).filter(isNumber)
      case E.Binary(NeutralOperator.BitOr | NeutralOperator.BitAnd | NeutralOperator.Minus, left, right)
        if typeOf(left, locals, code).exists(_.isInstanceOf[NeutralType.SetOf]) && typeOf(right, locals, code).exists(_.isInstanceOf[NeutralType.SetOf]) =>
        typeOf(left, locals, code)
      case E.Binary(operator, _, _) if logic(operator) => Some(NeutralType.Boolean)
      case E.Binary(operator, left, right) if arithmetic(operator) =>
        (typeOf(left, locals, code), typeOf(right, locals, code)) match {
          case (Some(a), Some(b)) if isNumber(a) && isNumber(b) =>
            Some(if a == NeutralType.Integer && b == NeutralType.Integer &&
              operator != NeutralOperator.Divide &&
              (operator != NeutralOperator.Power || E.wholeNumber(right).exists(_ >= 0)) then NeutralType.Integer else NeutralType.Numeric)
          case (Some(NeutralType.Text), _) | (_, Some(NeutralType.Text)) if operator == NeutralOperator.Plus => Some(NeutralType.Text)
          case _ => None
        }
      case E.ListOf(_, Some(element)) => Some(NeutralType.ListOf(element))
      case E.ListOf(items, None) if items.nonEmpty => agreed(items.map(typeOf(_, locals, code))).map(NeutralType.ListOf(_))
      case E.ListFilled(_, value, element) => element.orElse(typeOf(value, locals, code)).map(NeutralType.ListOf(_))
      case E.ListTable(_, _, value, element) => element.orElse(typeOf(value, locals, code)).map(item => NeutralType.ListOf(NeutralType.ListOf(item)))
      case E.SetOf(_, Some(element)) => Some(NeutralType.SetOf(element))
      case E.SetOf(items, None) if items.nonEmpty => agreed(items.map(typeOf(_, locals, code))).map(NeutralType.SetOf(_))
      case E.DictOf(_, Some((key, value))) => Some(NeutralType.DictOf(key, value))
      case E.DictOf(entries, None) if entries.nonEmpty =>
        for {
          key <- agreed(entries.map((key, _) => typeOf(key, locals, code)))
          value <- agreed(entries.map((_, value) => typeOf(value, locals, code)))
        } yield NeutralType.DictOf(key, value)
      case E.CollectionOperation(NeutralCollectionOperation.Contains, _, _) => Some(NeutralType.Boolean)
      case E.CollectionOperation(NeutralCollectionOperation.Update(operator), target, Seq(change)) => typeOf(E.Binary(operator, target, change), locals, code)
      case E.CollectionOperation(operation, source, _) => typeOf(source, locals, code).collect {
        case NeutralType.ListOf(item) if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(item)
        case NeutralType.SetOf(item) if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(item)
        case NeutralType.DictOf(key, _) if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(key)
        case NeutralType.Text if operation == NeutralCollectionOperation.ToList => NeutralType.ListOf(NeutralType.Text)
        case NeutralType.ListOf(item) if operation == NeutralCollectionOperation.ToSet => NeutralType.SetOf(item)
        case NeutralType.SetOf(item) if operation == NeutralCollectionOperation.ToSet => NeutralType.SetOf(item)
        case NeutralType.DictOf(key, _) if operation == NeutralCollectionOperation.ToSet => NeutralType.SetOf(key)
        case dict: NeutralType.DictOf if operation == NeutralCollectionOperation.ToDict => dict
      }
      case E.Call(Seq(callee), arguments) if TypeEvidence.library(callee).flatMap(_.intrinsic).exists(MathIntrinsics.integerPreserving) &&
        arguments.nonEmpty && arguments.forall(typeOf(_, locals, code).contains(NeutralType.Integer)) => Some(NeutralType.Integer)
      case E.Call(Seq(callee), arguments) =>
        called(code, callee, arguments.size).flatMap(_.returnType).filterNot(_ == NeutralType.AnyValue)
          .orElse(TypeEvidence.library(callee).flatMap(_.output).flatMap(output => parsedType(output.variableType)))
      case E.Call(path, arguments) if path.size > 1 && code.classes.contains(path.head) && !locals.contains(path.head) =>
        Option.when(path.size == 2)(path.head).flatMap(methodResult(_, path.last, arguments.size, code))
      case E.Call(path, arguments) if path.size > 1 =>
        typeOf(E.MethodCall(E.read(path.init), path.last, arguments), locals, code)
      case _ => None
    }

  /** The result type of the method `name` of the class `owner` that a call with `arity` arguments reaches. */
  private def methodResult(owner: String, name: String, arity: Int, code: KnownCode): Option[NeutralType] =
    code.classes.get(owner).flatMap(_.methods.find(method => method.name == name && method.parameters.size == arity)).flatMap(_.returnType)
      .filterNot(_ == NeutralType.AnyValue)

  /** A type as evidence: only numbers, truth values and text are; other types give none. */
  private def parsedType(dataType: BeDataType): Option[NeutralType] =
    Some(TypeEvidence.neutral(dataType)).filter(Set(NeutralType.Integer, NeutralType.Numeric, NeutralType.Boolean, NeutralType.Text))

  /** The functions these statements define, not counting those nested in them. */
  private def definedIn(statements: Seq[NeutralStatement]): Seq[S.FunctionDef] = statements.flatMap {
    case definition: S.FunctionDef => Seq(definition)
    case other => bodies(other).flatMap(definedIn)
  }

  /** The functions these statements define, with those nested in them. */
  private def definitions(statements: Seq[NeutralStatement]): Seq[S.FunctionDef] =
    definedIn(statements).flatMap(definition => definition +: definitions(definition.body))

  private def returnsValue(statements: Seq[NeutralStatement]): Boolean = returns(statements).nonEmpty

  /** Values returned by this body, not counting nested definitions. */
  private def returns(statements: Seq[NeutralStatement]): Seq[NeutralExpression] = statements.flatMap {
    case S.Return(Some(value), _) => Seq(value)
    case _: S.FunctionDef | _: S.ClassDef => Nil
    case other => bodies(other).flatMap(returns)
  }

  /** The expressions of these statements, not counting nested definitions. */
  private def expressionsIn(statements: Seq[NeutralStatement]): Seq[NeutralExpression] = statements.flatMap {
    case S.Declare(_, _, initial, _) => initial.toSeq.flatMap(subexpressions)
    case S.Assign(_, _, value, _) => subexpressions(value)
    case S.AssignMember(receiver, _, value, _) => subexpressions(receiver) ++ subexpressions(value)
    case S.AssignIndex(receiver, index, value, _, _) => Seq(receiver, index, value).flatMap(subexpressions)
    case S.DeleteIndex(receiver, index, _) => Seq(receiver, index).flatMap(subexpressions)
    case S.If(condition, thenBody, elseBody, _) => subexpressions(condition) ++ expressionsIn(thenBody) ++ expressionsIn(elseBody)
    case S.While(condition, body, _) => subexpressions(condition) ++ expressionsIn(body)
    case S.Repeat(times, body, _, _) => subexpressions(times) ++ expressionsIn(body)
    case S.For(_, start, end, body, _, _, _, _) => subexpressions(start) ++ subexpressions(end) ++ expressionsIn(body)
    case S.ForEach(_, collection, body, _) => subexpressions(collection) ++ expressionsIn(body)
    case S.Return(value, _) => value.toSeq.flatMap(subexpressions)
    case S.Evaluate(value, _) => subexpressions(value)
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
