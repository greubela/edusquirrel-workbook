package it.evadid.vm.conversion.parsed

import it.evadid.core.datastructures.language.AppLanguage.{English, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method, StaticMethod}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.BeReturn
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.parsed.ParsedExpression as E
import it.evadid.vm.conversion.parsed.ParsedStatement as S
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.parsed.SymbolTable.{CurrentlyKnownStructures, ParseContext, ParsedSources}
import it.evadid.vm.parsing.source.{SourceIdentity, SourceSpan}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.types.BeDataType.{BeUnionAllowedTypes, ListType}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.modules.{ListFunctionality, TextFunctionality}

/** Second front-end step: binds a [[ParsedProgram]] to definitions and builds the shared tree.
  *
  * Classes are declared (signatures first) before any body is read, and each block reserves the
  * names of the functions and classes it declares, so calls bind to user definitions before falling
  * back to known names such as turtle commands or `print`; library calls bind only to the libraries `environment`
  * provides. Each step reads the immutable [[ParseContext]] and passes on what it learned ([[ParseStep]]), in
  * source order, including where definitions and placeholders came from ([[ParsedSources]]).
  */
final class ParsedProgramBuilder(language: ProgrammingLanguage, environment: ProgrammingEnvironment = ProgrammingEnvironment.all) {
  import ParsedProgramBuilder.Result

  def build(source: ParsedProgram): Result = {
    val program = ParsedTypeInference.infer(source)
    val classes = program.statements.collect { case definition: S.ClassDef => definition }
    val named = classes.foldLeft(ParseContext.initial(CurrentlyKnownStructures.fromKnown(environment.knownStructures), environment)) { (context, definition) =>
      context.registerClass(definition.name, BeDefineClass(BeEntityName.fromCodeString(definition.name), Nil, Nil))
    }
    val declared = classes.foldLeft(named)((context, definition) => context.registerClass(definition.name, classSignatures(definition, context)._1))
    val (statements, context) = block(program.statements).run(declared)
    Result(BeSequence.optionalBody(statements), context, context.sources.functions, context.sources.origins)
  }

  /** `value`, recorded as coming from `origin` in the source. */
  private def located(value: BeExpression, origin: Option[SourceSpan]): ParseStep[BeExpression] =
    ParseStep(context => (value, origin.fold(context)(span => context.withSources(_.origin(value, span)))))

  private def keep(expression: BeExpression): Boolean = expression match {
    case BeSequence(body, info) => body.nonEmpty || info.mustEvaluateTo.nonEmpty
    case _ => true
  }

  private def block(statements: Seq[ParsedStatement]): ParseStep[List[BeExpression]] = for {
    _ <- ParseStep.update(_.reserveCallableNames(statements.collect {
      case definition: S.FunctionDef => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet))
    built <- ParseStep.traverse(typedCounters(statements))(statement)
  } yield built.filter(keep)

  /** A declaration without a value right before a loop over that name is the loop counter's type (Python's
    * `d: float` before `for d in range(3)`), as Python cannot annotate the counter itself.
    */
  private def typedCounters(statements: Seq[ParsedStatement]): Seq[ParsedStatement] = statements match {
    case S.Declare(name, typeHint, None) +: (loop: S.For) +: rest if loop.variable == name && loop.typeHint.isEmpty =>
      loop.copy(typeHint = Some(typeHint)) +: typedCounters(rest)
    case first +: rest => first +: typedCounters(rest)
    case _ => Seq.empty
  }

  private def body(statements: Seq[ParsedStatement]): ParseStep[BeSequence] = block(statements).map(BeSequence.optionalBody)

  private def defineVariable(name: String, dataType: BeDataType): ParseStep[BeDefineVariable] = ParseStep(_.defineVariable(name, dataType))

  private def defineParameter(parameter: ParsedParameter): ParseStep[BeDefineVariable] = defineVariable(parameter.name, dataType(parameter.typeHint))

  private def statement(parsed: ParsedStatement): ParseStep[BeExpression] = parsed match {
    case definition: S.ClassDef => buildClass(definition)
    case definition: S.FunctionDef => buildFunction(definition)
    case S.Declare(name, typeHint, initial) => for {
      variable <- defineVariable(name, dataType(typeHint))
      value <- ParseStep.traverse(initial.toList)(typedExpression(_, dataType(typeHint)))
    } yield variable.copy(initValue = value.headOption)
    // Assignments bind to module variables already; `global` makes sure the module variable exists.
    case S.Global(names) =>
      ParseStep.traverse(names)(name => ParseStep(_.moduleVariable(name, BeDataType.AnyType))).map(_ => BeExpression.pass)
    case S.Assign(name, Some(typeHint), value) => for {
      variable <- defineVariable(name, dataType(typeHint))
      built <- typedExpression(value, variable.variableType)
    } yield BeAssignVariable(variable, built)
    case S.Assign(name, None, value) => for {
      built <- expression(value)
      variable <- ParseStep(_.assignVariable(name, inferredType(built)))
    } yield BeAssignVariable(variable, built)
    case S.AssignMember(receiver, member, value) =>
      expression(E.Member(receiver, member)).flatMap {
        case BeMemberAccess(instance, field) => expression(value).map(BeAssignMember(instance, field, _))
        case _ => expression(value).map(unknownAssignment(s"${describe(receiver)}.$member", _))
      }
    case S.AssignIndex(receiver, index, value) => for {
      list <- expression(receiver)
      position <- expression(index)
      built <- expression(value)
    } yield listOperation(list, BeIntrinsic.ListSet, List(position, built), s"${describe(receiver)}[...] = ...")
    case S.If(condition, thenBody, elseBody) => for {
      test <- expression(condition)
      thenBranch <- body(thenBody)
      elseBranch <- body(elseBody)
    } yield BeIfElse(BeSequence.conditionalBody(List(test)), thenBranch, elseBranch)
    case S.While(condition, loopBody) => for {
      test <- expression(condition)
      repeated <- body(loopBody)
    } yield BeWhile(BeSequence.conditionalBody(List(test)), repeated)
    case S.Repeat(times, loopBody) => for {
      count <- expression(times)
      repeated <- body(loopBody)
    } yield BeRepeatNr(count, repeated)
    case S.For(variable, start, end, loopBody, up, typeHint) => for {
      first <- expression(start)
      last <- expression(end)
      // Without a declared type, Python's `range` counts with whole numbers, with the variable of its own scope.
      counter <- typeHint.fold(ParseStep(_.localVariable(variable, BeDataType.Int)))(declared => defineVariable(variable, dataType(declared)))
      repeated <- body(loopBody)
    } yield BeFor(counter, first, last, repeated, if up then BeFor.Direction.Up else BeFor.Direction.Down)
    case S.ForEach(variable, list, loopBody, typeHint) => expression(list).flatMap {
      // A loop over an unsupported value keeps the loop; only the value is unsupported.
      case items if items.staticInformationExpression.staticType.isInstanceOf[ListType] || items.isInstanceOf[BeExpressionUnsupported] => for {
        // The item variable is the loop's own, typed like the list's items unless declared.
        item <- defineVariable(variable, typeHint.fold(ListFunctionality.elementOf(items))(dataType))
        repeated <- body(loopBody)
      } yield BeForEach(item, items, repeated)
      case _ => ParseStep.pure(BeExpressionUnsupported(s"for $variable in ${describe(list)}", Some(language), "Only lists can be looped over item by item."))
    }
    case S.Return(value) => ParseStep.traverse(value.toList)(expression).map(values => BeReturn(values.headOption))
    case S.Evaluate(value) => expression(value)
    case S.Comment(text) => ParseStep.pure(BeSingleLineComment(LanguageMap.universalMap(text)))
    case S.Pass => ParseStep.pure(BeExpression.pass)
    case value: S.Unsupported if value.unparsable => located(BeExpressionUnparsable(value.source, value.reason, Some(language)), value.origin)
    case value: S.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason), value.origin)
  }

  /** Parameters and locals live in the function's own scope; its signature is known to its body for recursion. */
  private def buildFunction(definition: S.FunctionDef): ParseStep[BeDefineFunction] = for {
    _ <- ParseStep.update(_.pushScope)
    parameters <- ParseStep.traverse(definition.parameters)(defineParameter)
    signature = BeDefineFunction(parameters, result(definition.returnType), BeExpression.pass,
      BeDefineFunction.functionInfo(BeEntityName.fromUniversalNameInParts(definition.name)))
    _ <- ParseStep.update(_.declareFunction(definition.name, signature))
    built <- body(definition.body).map(code => signature.copy(body = code))
    _ <- ParseStep.update(_.popScope.registerFunction(definition.name, built)
      .withSources(sources => definition.origin.fold(sources)(sources.function(_, built))))
  } yield built

  /** A function's result; `None`/`void` and a missing hint both mean that it returns nothing. */
  private def result(returnType: Option[ParsedType]): Option[BeDefineVariable] =
    returnType.filterNot(_ == ParsedType.Unit).map(typeHint => BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), dataType(typeHint)))

  // Classes: signatures are bound before bodies; definitions never contain a receiver parameter.
  // Field values and method bodies are read in child contexts, so their names stay local to them.

  private def kind(definition: S.FunctionDef): BeDefineFunction.BeFunctionType = definition.kind match {
    case ParsedFunctionKind.StaticMethod => StaticMethod
    case ParsedFunctionKind.Constructor => Constructor
    case _ => Method
  }

  private def methodSignature(owner: BeDefineClass, method: S.FunctionDef): BeDefineFunction =
    BeDefineFunction(
      method.parameters.map(parameter => BeDefineVariable(BeEntityName.fromCodeString(parameter.name), dataType(parameter.typeHint))).toList,
      result(method.returnType),
      BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Option.when(kind(method) != Constructor)(BeEntityName.fromCodeString(method.name)), kind(method)),
      visibility = method.visibility)

  private def withParameters(context: ParseContext, parameters: Seq[ParsedParameter]): ParseContext =
    ParseStep.traverse(parameters)(defineParameter).run(context)._2

  /** The fields of a class, and the sources recorded while reading their initial values. */
  private def fields(definition: S.ClassDef, context: ParseContext): (List[BeDefineVariable], ParsedSources) = {
    val (read, sources) = definition.fields.filterNot(_.isStatic).foldLeft((Vector.empty[BeDefineVariable], context.sources)) { case ((done, sources), field) =>
      val fieldContext = withParameters(context.child().withSources(_ => sources), field.assigned.toSeq.flatMap(_._2))
      val source = field.initial.orElse(field.assigned.map(_._1))
      lazy val value = source.map(expression(_).run(fieldContext))
      val constructed = source.collect {
        case E.Call(Seq(name), _) => name
        case E.Construct(name, _) => name
      }.flatMap(context.lookupClass).map(owner => BeDataType.ClassType(owner.name))
      val fieldType = field.typeHint.map(dataType).orElse(constructed).orElse(value.map(run => inferredType(run._1))).getOrElse(BeDataType.AnyType)
      val initial = Option.when(field.initial.nonEmpty)(value).flatten
      (done :+ BeDefineVariable(BeEntityName.fromCodeString(field.name), fieldType, initial.map(_._1), field.visibility),
        initial.fold(sources)(_._2.sources))
    }
    (read.groupBy(_.name).values.map(_.head).toList.sortBy(_.name.universalInterpretation()), sources)
  }

  /** Static attributes in source order: each initializer runs once, in order, and may read the ones before it and call
    * the class's methods, which the class (registered with those) offers as `Owner.name`.
    */
  private def staticFields(definition: S.ClassDef, context: ParseContext, sources: ParsedSources): (List[BeDefineVariable], ParsedSources) = {
    val name = BeEntityName.fromCodeString(definition.name)
    val (read, after) = definition.fields.filter(_.isStatic).foldLeft((Vector.empty[BeDefineVariable], sources)) { case ((done, sources), field) =>
      val known = BeDefineClass(name, Nil, Nil, done.toList)
      val fieldContext = context.child().registerClass(definition.name,
        known.copy(methods = definition.methods.map(methodSignature(known, _)).toList)).withSources(_ => sources)
      val value = field.initial.map(expression(_).run(fieldContext))
      val fieldType = field.typeHint.map(dataType).orElse(value.map(run => inferredType(run._1))).getOrElse(BeDataType.AnyType)
      (done :+ BeDefineVariable(BeEntityName.fromCodeString(field.name), fieldType, value.map(_._1), field.visibility),
        value.fold(sources)(_._2.sources))
    }
    (read.toList, after)
  }

  private def classSignatures(definition: S.ClassDef, context: ParseContext): (BeDefineClass, ParsedSources) = {
    val (attributes, instanceSources) = fields(definition, context)
    val (statics, sources) = staticFields(definition, context, instanceSources)
    val owner = BeDefineClass(BeEntityName.fromCodeString(definition.name), attributes, Nil, statics, definition.visibility)
    (owner.copy(methods = definition.methods.map(methodSignature(owner, _)).toList), sources)
  }

  /** Method bodies are read in child contexts; the sources they record are passed on to the next method and back. */
  private def buildClass(definition: S.ClassDef): ParseStep[BeDefineClass] = ParseStep { context =>
    val (signatures, fieldSources) = classSignatures(definition, context)
    val owner = signatures.copy(methods = Nil)
    val classContext = context.child().registerClass(definition.name, signatures)
    val (methods, sources) = definition.methods.foldLeft((Vector.empty[BeDefineFunction], fieldSources)) { case ((done, sources), method) =>
      val methodContext = withParameters(classContext.child(Option.when(kind(method) != StaticMethod)(owner)).withSources(_ => sources), method.parameters)
      val (code, after) = body(method.body).run(methodContext)
      val built = methodSignature(owner, method).copy(body = code)
      (done :+ built, method.origin.fold(after.sources)(after.sources.function(_, built)))
    }
    val built = owner.copy(methods = methods.toList)
    (built, context.registerClass(definition.name, built).withSources(_ => sources))
  }

  // Expressions

  private def arguments(parsed: Seq[ParsedExpression]): ParseStep[List[BeExpression]] = ParseStep.traverse(parsed)(expression)

  /** `parsed` where a value of `expected` type is wanted: a new list takes its item type from there. */
  private def typedExpression(parsed: ParsedExpression, expected: BeDataType): ParseStep[BeExpression] = (parsed, expected) match {
    case (list: E.ListOf, ListType(element)) if list.element.isEmpty => expression(list.copy(element = Some(ParsedType.AnyValue))).map {
      case built: BeFunctionCall => ListFunctionality.of(built.arguments, element)
      case other => other
    }
    case (list: E.ListFilled, ListType(element)) if list.element.isEmpty => for {
      length <- expression(list.length)
      value <- expression(list.value)
    } yield ListFunctionality.filled(length, value, element)
    case _ => expression(parsed)
  }

  /** `intrinsic` on a value that is a list, or the unsupported `source` when it is not known to be one. */
  private def listOperation(list: BeExpression, intrinsic: BeIntrinsic, arguments: List[BeExpression], source: String): BeExpression =
    list.staticInformationExpression.staticType match {
      case _: ListType => ListFunctionality.call(intrinsic, list, arguments)
      case _ => BeExpressionUnsupported(source, Some(language), "Only values known to be lists can be indexed.")
    }

  /** The list method `name` of the source language with `arity` arguments: Java `get`, `set`, `add`, `size`, Python `append`. */
  private def listMethod(name: String, arity: Int): Option[BeIntrinsic] = (language.name, name, arity) match {
    case ("Java", "get", 1) => Some(BeIntrinsic.ListGet)
    case ("Java", "set", 2) => Some(BeIntrinsic.ListSet)
    case ("Java", "add", 1) | ("Python", "append", 1) => Some(BeIntrinsic.ListAppend)
    case ("Java", "size", 0) => Some(BeIntrinsic.ListLength)
    case ("Java", "contains", 1) => Some(BeIntrinsic.ListContains)
    case ("Java", "indexOf", 1) => Some(BeIntrinsic.ListIndexOf)
    case ("Java", "remove", 1) | ("Python", "pop", 1) => Some(BeIntrinsic.ListRemoveAt)
    case ("Java", "add", 2) | ("Python", "insert", 2) => Some(BeIntrinsic.ListInsert)
    case _ => None
  }

  private def expression(parsed: ParsedExpression): ParseStep[BeExpression] = parsed match {
    case E.ListOf(items, element) => arguments(items).map(built =>
      ListFunctionality.of(built, element.map(dataType).getOrElse(ListFunctionality.commonType(built))))
    case E.ListFilled(length, value, element) => for {
      size <- expression(length)
      item <- expression(value)
    } yield ListFunctionality.filled(size, item, element.map(dataType).getOrElse(ListFunctionality.commonType(List(item))))
    case E.Index(receiver, index, origin) => for {
      list <- expression(receiver)
      position <- expression(index)
      built <- (if TextFunctionality.isText(list) then TextFunctionality.call(BeIntrinsic.TextLetter, list, List(position))
          else listOperation(list, BeIntrinsic.ListGet, List(position), s"${describe(receiver)}[...]")) match {
        case unsupported: BeExpressionUnsupported => located(unsupported, origin)
        case call => ParseStep.pure(call)
      }
    } yield built
    // Java arrays count their items with `length`.
    case E.Member(receiver, "length") if language.name == "Java" => expression(receiver).flatMap {
      case list if list.staticInformationExpression.staticType.isInstanceOf[ListType] =>
        ParseStep.pure(ListFunctionality.call(BeIntrinsic.ListLength, list, Nil))
      case _ => memberAccess(receiver, "length")
    }
    case E.Literal(raw) => ParseStep.pure(BeUseValue(BeDataValueLiteral(raw), None))
    case E.NoneValue => ParseStep.pure(BeUseValue(BeDataValueUnit(), None))
    case E.Self => ParseStep.inspect(_.currentClass.map(owner => BeCurrentInstance(owner.name))
      .getOrElse(BeExpressionUnsupported(if language.name == "Java" then "this" else "self", Some(language))))
    case E.Name(name) =>
      ParseStep(_.assignVariable(name, BeDataType.AnyType)).map(variable => BeUseValue(BeUseValueReference(variable), Some(variable)))
    case E.Unary(operator, operand) => for {
      value <- expression(operand)
      function <- ParseStep(_.resolveOperator(operator, 1, List(value)))
    } yield BeFunctionCall.fromDefinition(function, Map(function.inputs.head -> value))
    case E.Binary("in", left, right) => for {
      part <- expression(left)
      text <- expression(right)
    } yield if TextFunctionality.isText(text) then TextFunctionality.call(BeIntrinsic.TextContains, text, List(part))
      else if text.staticInformationExpression.staticType.isInstanceOf[ListType] then ListFunctionality.call(BeIntrinsic.ListContains, text, List(part))
      else BeExpressionUnsupported(s"${describe(left)} in ${describe(right)}", Some(language), "Only texts and lists can be searched with 'in'.")
    case E.Binary(operator, left, right) => for {
      first <- expression(left)
      second <- expression(right)
      function <- ParseStep(_.resolveOperator(operator, 2, List(first, second)))
    } yield BeFunctionCall.fromDefinition(function, Map(function.inputs.head -> first, function.inputs(1) -> second))
    case E.Call(path, values) => arguments(values).flatMap(call(path, _))
    case E.MethodCall(receiver, name, values) => for {
      instance <- expression(receiver)
      bound <- arguments(values)
      call <- ParseStep.inspect(instanceCall(instance, name, name, bound, _))
    } yield call
    case E.Member(receiver, name) => memberAccess(receiver, name)
    case E.Construct(className, values) => for {
      owner <- ParseStep.inspect(_.lookupClass(className))
      bound <- arguments(values)
    } yield owner.fold[BeExpression](unsupportedCall(s"new $className", bound, s"The class '$className' is not defined."))(
      owner => bind(className, BeCallTarget.Constructor(constructor(owner)), bound))
    case value: E.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason), value.origin)
  }

  /** `receiver.name`: an object's attribute, or a static attribute when `receiver` names a class (and no variable). */
  private def memberAccess(receiver: ParsedExpression, name: String): ParseStep[BeExpression] = for {
      instance <- receiver match {
        case E.Name(owner) => ParseStep.inspect(context => Option.when(context.lookupVariable(owner).isEmpty)(context.lookupClass(owner)).flatten)
          .flatMap(_.fold(expression(receiver))(owner => ParseStep.pure(BeClassReference(owner.name))))
        case _ => expression(receiver)
      }
      access <- ParseStep.inspect(_.classForType(instance.staticInformationExpression.staticType).flatMap { owner =>
        val members = instance match {
          case _: BeClassReference => owner.staticAttributes
          case _ => owner.attributes
        }
        members.find(_.name.universalInterpretation() == BeEntityName.fromCodeString(name).universalInterpretation())
          .map(member => BeMemberAccess(instance, member))
      }.getOrElse(BeExpressionUnsupported(s"${describe(receiver)}.$name", Some(language))))
    } yield access

  /** An assignment to an attribute nothing defines (`Config.limit = 3`) keeps its source, like a read of one;
    * [[it.evadid.vm.conversion.dependencies.UnknownDependencies]] collects its target.
    */
  private def unknownAssignment(target: String, value: BeExpression): BeExpressionUnsupported = {
    val printed = value.structureInfo.toStringInLanguage(language, English).trim.stripSuffix(";")
    BeExpressionUnsupported(s"$target = $printed${if language.name == "Java" then ";" else ""}", Some(language),
      s"Cannot resolve the member assignment to '$target'.")
  }

  private def describe(parsed: ParsedExpression): String = parsed match {
    case E.Name(name) => name
    case E.Self => if language.name == "Java" then "this" else "self"
    case E.Member(receiver, name) => s"${describe(receiver)}.$name"
    case other => other.toString
  }

  /** The call of `target`, or its source as an unsupported part when the arguments do not match its parameters. */
  private def bind(name: String, target: BeCallTarget, arguments: List[BeExpression]): BeExpression =
    if arguments.size == target.definition.inputs.size then BeFunctionCall(target, target.definition.inputs.zip(arguments).toMap)
    else unsupportedCall(name, arguments, s"'$name' expects ${target.definition.inputs.size} arguments, received ${arguments.size}.")

  private def constructor(owner: BeDefineClass): BeDefineFunction =
    owner.methods.find(_.functionTypeInfo.funcType == Constructor).getOrElse(
      BeDefineFunction(Nil, None, BeExpression.pass, BeFunctionTypeInfo(Some(owner.copy(methods = Nil)), None, Constructor)))

  private def findMethod(owner: BeDefineClass, sourceName: String): Option[BeDefineFunction] =
    owner.methods.find(_.functionTypeInfo.displayName.universalInterpretation() == BeEntityName.fromCodeString(sourceName).universalInterpretation())

  private def missingMethod(owner: BeDefineClass, name: String, methodName: String, arguments: List[BeExpression]): BeExpression =
    unsupportedCall(name, arguments, s"The class '${owner.name.universalInterpretation()}' has no method '$methodName'.")

  private def call(path: Seq[String], arguments: List[BeExpression]): ParseStep[BeExpression] = ParseStep.context.flatMap { context =>
    val name = path.mkString(".")
    def isVariable(source: String) = context.lookupVariable(source).nonEmpty
    context.lookupClass(name).filter(_ => !isVariable(name)) match {
      case Some(owner) => ParseStep.pure(bind(name, BeCallTarget.Constructor(constructor(owner)), arguments))
      case None if path.size > 1 =>
        val receiverSource = path.init.mkString(".")
        val methodName = path.last
        context.lookupClass(receiverSource).filter(_ => !isVariable(receiverSource)) match {
          case Some(owner) =>
            ParseStep.pure(findMethod(owner, methodName).fold(missingMethod(owner, name, methodName, arguments))(method =>
              if method.functionTypeInfo.funcType == StaticMethod then bind(name, BeCallTarget.StaticMethod(method), arguments)
              else unsupportedCall(name, arguments, s"The instance method '$name' needs an object.")))
          case None if path.head == "self" || path.head == "this" ||
              context.lookupVariable(path.head).exists(variable => context.classForType(variable.variableType).nonEmpty ||
                variable.variableType.isInstanceOf[ListType] || variable.variableType == BeDataType.String) =>
            val receiverPath = path.init
            val receiver = receiverPath.tail.foldLeft[ParsedExpression](
              if receiverPath.head == "self" || receiverPath.head == "this" then E.Self else E.Name(receiverPath.head))(E.Member(_, _))
            expression(receiver).map(instanceCall(_, name, methodName, arguments, context))
          case None => moduleFunction(name, arguments)
        }
      case None => moduleFunction(name, arguments)
    }
  }

  private def instanceCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): BeExpression =
    instance.staticInformationExpression.staticType match {
      // Java's `remove` with an object removes that value, which lists do not share; with an `int` it removes at an index.
      case _: ListType => listMethod(methodName, arguments.size).filterNot(intrinsic => intrinsic == BeIntrinsic.ListRemoveAt &&
          language.name == "Java" && arguments.head.staticInformationExpression.staticType != BeDataType.Int && (arguments.head match {
            case BeUseValue(BeDataValueLiteral(raw), _) => !raw.trim.matches("[0-9]+")
            case _ => true
          })).fold[BeExpression](
        BeExpressionUnsupported(name, Some(language), s"Lists have no method '$methodName' with ${arguments.size} arguments."))(
        ListFunctionality.call(_, instance, arguments))
      case BeDataType.String => TextFunctionality.ofMethod(language.name, methodName, arguments.size).fold[BeExpression](
        unsupportedCall(name, arguments, s"Texts have no method '$methodName' with ${arguments.size} arguments."))(
        TextFunctionality.call(_, instance, arguments))
      case _ => objectCall(instance, name, methodName, arguments, context)
    }

  /** A method call on an object of a known class; a call on anything else (`text.length()` on a value of no class)
    * keeps its source as an unsupported part.
    */
  private def objectCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): BeExpression =
    context.classForType(instance.staticInformationExpression.staticType).fold(unsupportedCall(
      if name.contains('.') then name else {
        val receiver = instance.structureInfo.toStringInLanguage(language, English).trim.stripSuffix(";")
        s"${if instance.isInstanceOf[BeFunctionCall] && instance.asInstanceOf[BeFunctionCall].isOperator then s"($receiver)" else receiver}.$methodName"
      },
      arguments, s"Cannot resolve the receiver of '$name'.")) { owner =>
      findMethod(owner, methodName).fold(missingMethod(owner, name, methodName, arguments))(method =>
        if method.functionTypeInfo.funcType != Method then unsupportedCall(name, arguments, s"Static method '$name' must be called on its class.")
        else bind(name, BeCallTarget.InstanceMethod(instance, method), arguments))
    }

  /** A call this reader cannot bind, with its source as written: `name(arguments)`. */
  private def unsupportedCall(name: String, arguments: List[BeExpression], reason: String): BeExpressionUnsupported =
    BeExpressionUnsupported(s"$name(${arguments.map(_.structureInfo.toStringInLanguage(language, English).trim.stripSuffix(";")).mkString(", ")})",
      Some(language), reason)

  private def moduleFunction(name: String, arguments: List[BeExpression]): ParseStep[BeExpression] = arguments match {
    // Python counts a list's items with `len`, unless the program defines its own `len`.
    case List(list) if name == "len" && language.name == "Python" && list.staticInformationExpression.staticType.isInstanceOf[ListType] =>
      ParseStep.inspect(_.declaredCallableNames("len")).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(ListFunctionality.call(BeIntrinsic.ListLength, list, Nil)))
    case List(text) if name == "len" && language.name == "Python" && TextFunctionality.isText(text) =>
      ParseStep.inspect(_.declaredCallableNames("len")).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(TextFunctionality.call(BeIntrinsic.TextLength, text, Nil)))
    // Python's index of a value, -1 without one, is the function `index_of` the printed program defines.
    case List(list, value) if name == "index_of" && language.name == "Python" && list.staticInformationExpression.staticType.isInstanceOf[ListType] =>
      ParseStep.inspect(_.declaredCallableNames("index_of")).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(ListFunctionality.call(BeIntrinsic.ListIndexOf, list, List(value))))
    // Java prints a text's letter as `String.valueOf(t.charAt(i))`: it is that letter.
    case List(letter: BeFunctionCall) if name == "str" && language.name == "Java" && letter.funcDef.intrinsic.contains(BeIntrinsic.TextLetter) =>
      ParseStep.pure(letter)
    case _ => functionCall(name, arguments)
  }

  private def functionCall(name: String, arguments: List[BeExpression]): ParseStep[BeFunctionCall] = for {
    resolved <- ParseStep(_.resolveFunction(name, arguments.length))
    function <- ParseStep(_.ensureFunctionArity(name, resolved, arguments.length))
  } yield BeFunctionCall.fromDefinition(function, function.inputs.zip(arguments).toMap)

  private def inferredType(value: BeExpression): BeDataType = value.staticInformationExpression.staticType match {
    case BeDataType.Error => BeDataType.AnyType
    case other => other
  }

  def dataType(parsed: ParsedType): BeDataType = parsed match {
    case ParsedType.AnyValue => BeDataType.AnyType
    case ParsedType.Integer => BeDataType.Int
    case ParsedType.Numeric => BeDataType.Numeric
    case ParsedType.Boolean => BeDataType.Boolean
    case ParsedType.Text => BeDataType.String
    case ParsedType.Date => BeDataType.Date
    case ParsedType.Unit => BeDataType.Unit
    case ParsedType.Named(name) => BeDataType.ClassType(BeEntityName.fromCodeString(name))
    case ParsedType.Union(options) => BeUnionAllowedTypes(options.map(dataType).toSet)
    case ParsedType.ListOf(element) => ListType(dataType(element))
  }

  private def dataType(parsed: Option[ParsedType]): BeDataType = parsed.map(dataType).getOrElse(BeDataType.AnyType)
}


/** A building step: reads the [[ParseContext]] and returns its result with the context extended by what it learned.
  * Steps compose in source order with `for` comprehensions.
  */
private final case class ParseStep[+A](run: ParseContext => (A, ParseContext)) {
  def map[B](f: A => B): ParseStep[B] = ParseStep { context =>
    val (value, next) = run(context)
    (f(value), next)
  }

  def flatMap[B](f: A => ParseStep[B]): ParseStep[B] = ParseStep { context =>
    val (value, next) = run(context)
    f(value).run(next)
  }
}

private object ParseStep {
  def pure[A](value: A): ParseStep[A] = ParseStep(context => (value, context))

  val context: ParseStep[ParseContext] = ParseStep(context => (context, context))

  /** Reads the context without changing it. */
  def inspect[A](f: ParseContext => A): ParseStep[A] = ParseStep(context => (f(context), context))

  def update(f: ParseContext => ParseContext): ParseStep[Unit] = ParseStep(context => ((), f(context)))

  /** Runs `f` for each item in order, each step seeing what the previous ones learned. */
  def traverse[A, B](items: Seq[A])(f: A => ParseStep[B]): ParseStep[List[B]] = ParseStep { context =>
    val (reversed, last) = items.foldLeft((List.empty[B], context)) { case ((built, current), item) =>
      val (value, next) = f(item).run(current)
      (value :: built, next)
    }
    (reversed.reverse, last)
  }
}

object ParsedProgramBuilder {
  final case class Result(expression: BeSequence, context: ParseContext,
      sourceFunctions: Map[SourceSpan, BeDefineFunction], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan])
}
