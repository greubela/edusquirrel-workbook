package it.evadid.vm.conversion.parsed

import it.evadid.vm.pipeline.intrinsics.TextIntrinsics

import it.evadid.vm.pipeline.neutral.*
import it.evadid.vm.pipeline.intrinsics.{IntrinsicSpellings, ListIntrinsics}

import it.evadid.core.datastructures.language.AppLanguage.{English, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method, StaticMethod}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.BeReturn
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.pipeline.neutral.NeutralStatement as S
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.parsed.SymbolTable.{CurrentlyKnownStructures, ParseContext, ParsedSources}
import it.evadid.vm.parsing.source.{SourceIdentity, SourceSpan}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.types.BeDataType.{BeUnionAllowedTypes, DictType, ListType, SetType}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}

/** Second front-end step: binds a [[NeutralProgram]] to definitions and builds the shared tree.
  *
  * Classes are declared (signatures first) before any body is read, and each block reserves the
  * names of the functions and classes it declares, so calls bind to user definitions before falling
  * back to known names such as turtle commands or `print`; library calls bind only to the libraries `environment`
  * provides. Each step reads the immutable [[ParseContext]] and passes on what it learned ([[ParseStep]]), in
  * source order, including where definitions and placeholders came from ([[ParsedSources]]).
  */
final class ParsedProgramBuilder(language: ProgrammingLanguage, environment: ProgrammingEnvironment = ProgrammingEnvironment.all) {
  import ParsedProgramBuilder.Result

  def build(source: NeutralProgram): Result = {
    // The neutral program has passed the reading patterns (ControllerPipelines.neutralReading).
    val program = ParsedTypeInference.infer(source)
    val classes = program.statements.collect { case definition: S.ClassDef => definition }
    val named = classes.foldLeft(ParseContext.initial(CurrentlyKnownStructures.fromKnown(environment.knownStructures), environment,
      readsSnap = language == it.evadid.core.datastructures.language.AppLanguage.SnapLanguage)) { (context, definition) =>
      context.registerClass(definition.name, BeDefineClass(environment.entityName(definition.name), Nil, Nil))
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

  private def block(statements: Seq[NeutralStatement]): ParseStep[List[BeExpression]] = for {
    _ <- ParseStep.update(_.reserveCallableNames(statements.collect {
      case definition: S.FunctionDef => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet))
    built <- ParseStep.traverse(typedCounters(statements))(statement)
  } yield built.filter(keep)

  /** A declaration without a value right before a loop over that name is the loop counter's type (Python's
    * `d: float` before `for d in range(3)`), as Python cannot annotate the counter itself. Before a loop over a
    * collection it only declares the variable the loop sets (Java's `int x;` that keeps the last item): the items give
    * its type.
    */
  private def typedCounters(statements: Seq[NeutralStatement]): Seq[NeutralStatement] = statements match {
    case S.Declare(name, typeHint, None) +: (loop: S.For) +: rest if loop.variable == name && loop.typeHint.isEmpty =>
      loop.copy(typeHint = Some(typeHint)) +: typedCounters(rest)
    case S.Declare(name, _, None) +: (loop: S.ForEach) +: rest if loop.variable == name => loop +: typedCounters(rest)
    case first +: rest => first +: typedCounters(rest)
    case _ => Seq.empty
  }

  private def body(statements: Seq[NeutralStatement]): ParseStep[BeSequence] = block(statements).map(BeSequence.optionalBody)

  private def defineVariable(name: String, dataType: BeDataType): ParseStep[BeDefineVariable] = ParseStep(_.defineVariable(name, dataType))

  private def defineParameter(parameter: NeutralParameter): ParseStep[BeDefineVariable] = defineVariable(parameter.name, dataType(parameter.typeHint))

  private def statement(parsed: NeutralStatement): ParseStep[BeExpression] = parsed match {
    case definition: S.ClassDef => buildClass(definition)
    case definition: S.FunctionDef => buildFunction(definition)
    case S.Declare(name, typeHint, initial) => for {
      variable <- defineVariable(name, dataType(typeHint))
      value <- ParseStep.traverse(initial.toList)(typedExpression(_, dataType(typeHint)))
    } yield variable.copy(initValue = value.headOption)
    // Assignments bind to module variables already; `global` makes sure the module variable exists and is the one the
    // scope's loops count with.
    case S.Global(names) =>
      ParseStep.traverse(names)(name => ParseStep(_.globalVariable(name))).map(_ => BeExpression.pass)
    case S.Assign(name, Some(typeHint), value) => for {
      variable <- defineVariable(name, dataType(typeHint))
      built <- typedExpression(value, variable.variableType)
    } yield BeAssignVariable(variable, built)
    case S.Assign(name, None, value) => for {
      built <- expression(value)
      variable <- ParseStep(_.assignVariable(name, inferredType(built)))
    } yield if variable.variableType != BeDataType.AnyType && inferredType(built) != BeDataType.AnyType &&
        !(Set(BeDataType.Int, BeDataType.Numeric)(variable.variableType) && Set(BeDataType.Int, BeDataType.Numeric)(inferredType(built))) &&
        !variable.variableType.canTakeValuesFrom(inferredType(built)).possibleWithoutSyntaxErrors then
      BeAssignVariable(variable, BeExpressionUnsupported(written(built), Some(language), "Changing the variable type has no shared form."))
    else BeAssignVariable(variable, coerced(built, variable.variableType))
    case S.AssignMember(receiver, member, value) =>
      expression(E.Member(receiver, member)).flatMap {
        case BeMemberAccess(instance, field) => expression(value).map(BeAssignMember(instance, field, _))
        case _ => expression(value).map(unknownAssignment(s"${describe(receiver)}.$member", _))
      }
    case S.AssignIndex(receiver, index, value, fromEnd) => for {
      list <- expression(receiver)
      position <- indexOf(list, receiver, index, fromEnd)
      built <- expression(value)
    } yield list.staticInformationExpression.staticType match {
      // Python's `d[k] = v` puts an entry.
      case _: DictType => DictFunctionality.call(BeIntrinsic.DictPut, list, List(position, built))
      case _ => listOperation(list, BeIntrinsic.ListSet, List(position, built), s"${describe(receiver)}[...] = ...")
    }
    // Python's `del d[k]` removes the entry, read like `d.pop(k)` (a missing key is ignored).
    case S.DeleteIndex(receiver, index, origin) => for {
      dict <- expression(receiver)
      key <- expression(index)
      built <- dict.staticInformationExpression.staticType match {
        case _: DictType => ParseStep.pure(DictFunctionality.call(BeIntrinsic.DictRemove, dict, List(key)))
        case _ => located(BeExpressionUnsupported(s"del ${describe(receiver)}[...]", Some(language), "Only dictionary entries can be deleted."), origin)
      }
    } yield built
    case S.If(condition, thenBody, elseBody) => for {
      test <- expression(condition)
      thenBranch <- body(thenBody)
      elseBranch <- body(elseBody)
    } yield BeIfElse(BeSequence.conditionalBody(List(test)), thenBranch, elseBranch)
    case S.While(condition, loopBody, _) => for {
      test <- expression(condition)
      repeated <- body(loopBody)
    } yield BeWhile(BeSequence.conditionalBody(List(test)), repeated)
    case S.Repeat(times, loopBody) => for {
      count <- expression(times)
      repeated <- body(loopBody)
    } yield BeRepeatNr(count, repeated)
    case S.For(variable, start, end, loopBody, direction, typeHint) => for {
      first <- expression(start)
      last <- expression(end)
      // The variable of the loop's own scope; a new one has the declared type, else Python's `range` counts with whole numbers.
      counter <- ParseStep(_.localVariable(variable, typeHint.fold(BeDataType.Int)(dataType)))
      repeated <- body(loopBody)
    } yield BeFor(counter, first, last, repeated, direction match {
      case NeutralCountDirection.Up => BeFor.Direction.Up
      case NeutralCountDirection.Down => BeFor.Direction.Down
      case NeutralCountDirection.Either => BeFor.Direction.Either
    })
    case S.ForEach(variable, collection, loopBody, origin) => expression(collection).flatMap { items =>
      BeForEach.itemType(items.staticInformationExpression.staticType) match {
        // The variable of the loop's own scope, else a new one of the items' type.
        case Some(itemType) => for {
          item <- ParseStep(_.localVariable(variable, itemType))
          repeated <- body(loopBody)
        } yield BeForEach(item, items, repeated)
        // Snap's `for each` iterates lists only, as its list blocks make lists whatever type is known for the value.
        case None if language == it.evadid.core.datastructures.language.AppLanguage.SnapLanguage => for {
          item <- ParseStep(_.localVariable(variable, BeDataType.AnyType))
          repeated <- body(loopBody)
        } yield BeForEach(item, items, repeated)
        case None => located(BeExpressionUnsupported(
          if language == it.evadid.core.datastructures.language.AppLanguage.Java then s"for (... $variable : ${describe(collection)})"
          else s"for $variable in ${describe(collection)}:", Some(language), "Only lists, sets and dictionaries can be iterated."), origin)
      }
    }
    case S.Return(value) => ParseStep.traverse(value.toList)(expression).map(values => BeReturn(values.headOption))
    case S.Evaluate(value) => expression(value)
    case S.Comment(text) => ParseStep.pure(BeSingleLineComment(LanguageMap.universalMap(text)))
    case S.Pass => ParseStep.pure(BeExpression.pass)
    case value: S.Unsupported if value.unparsable => located(BeExpressionUnparsable(value.source, value.reason, Some(language)), value.origin)
    case value: S.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason, value.definition.map(definition => it.evadid.vm.code.errors.BeSourceDefinition(environment.entityName(definition.identifierGiven),
      if definition.typeToDefine == it.evadid.vm.pipeline.ast.StructureType.Class then it.evadid.vm.code.errors.BeSourceDefinitionKind.Class
      else it.evadid.vm.code.errors.BeSourceDefinitionKind.Function))), value.origin)
  }

  /** Parameters and locals live in the function's own scope; its signature is known to its body for recursion. */
  private def buildFunction(definition: S.FunctionDef): ParseStep[BeDefineFunction] = for {
    _ <- ParseStep.update(_.pushScope)
    parameters <- ParseStep.traverse(definition.parameters)(defineParameter)
    signature = BeDefineFunction(parameters, result(definition.returnType), BeExpression.pass,
      BeDefineFunction.functionInfo(environment.entityName(definition.name)))
    _ <- ParseStep.update(_.declareFunction(definition.name, signature))
    built <- body(definition.body).map(code => signature.copy(body = code))
    _ <- ParseStep.update(_.popScope.registerFunction(definition.name, built)
      .withSources(sources => definition.origin.fold(sources)(sources.function(_, built))))
  } yield built

  /** A function's result; `None`/`void` and a missing hint both mean that it returns nothing. */
  private def result(returnType: Option[NeutralType]): Option[BeDefineVariable] =
    returnType.filterNot(_ == NeutralType.Unit).map(typeHint => BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), dataType(typeHint)))

  // Classes: signatures are bound before bodies; definitions never contain a receiver parameter.
  // Field values and method bodies are read in child contexts, so their names stay local to them.

  private def kind(definition: S.FunctionDef): BeDefineFunction.BeFunctionType = definition.kind match {
    case NeutralFunctionKind.StaticMethod => StaticMethod
    case NeutralFunctionKind.Constructor => Constructor
    case _ => Method
  }

  private def methodSignature(owner: BeDefineClass, method: S.FunctionDef): BeDefineFunction =
    BeDefineFunction(
      method.parameters.map(parameter => BeDefineVariable(environment.entityName(parameter.name), dataType(parameter.typeHint))).toList,
      result(method.returnType),
      BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Option.when(kind(method) != Constructor)(environment.entityName(method.name)), kind(method)))

  private def withParameters(context: ParseContext, parameters: Seq[NeutralParameter]): ParseContext =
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
      (done :+ BeDefineVariable(environment.entityName(field.name), fieldType, initial.map(_._1)), initial.fold(sources)(_._2.sources))
    }
    (read.groupBy(_.name).values.map(_.head).toList.sortBy(_.name.universalInterpretation()), sources)
  }

  /** Static attributes in source order: each initializer runs once, in order, and may read the ones before it and call
    * the class's methods, which the class (registered with those) offers as `Owner.name`.
    */
  private def staticFields(definition: S.ClassDef, context: ParseContext, sources: ParsedSources): (List[BeDefineVariable], ParsedSources) = {
    val name = environment.entityName(definition.name)
    val (read, after) = definition.fields.filter(_.isStatic).foldLeft((Vector.empty[BeDefineVariable], sources)) { case ((done, sources), field) =>
      val known = BeDefineClass(name, Nil, Nil, done.toList)
      val fieldContext = context.child().registerClass(definition.name,
        known.copy(methods = definition.methods.map(methodSignature(known, _)).toList)).withSources(_ => sources)
      val value = field.initial.map(expression(_).run(fieldContext))
      val fieldType = field.typeHint.map(dataType).orElse(value.map(run => inferredType(run._1))).getOrElse(BeDataType.AnyType)
      (done :+ BeDefineVariable(environment.entityName(field.name), fieldType, value.map(_._1)), value.fold(sources)(_._2.sources))
    }
    (read.toList, after)
  }

  private def classSignatures(definition: S.ClassDef, context: ParseContext): (BeDefineClass, ParsedSources) = {
    val (attributes, instanceSources) = fields(definition, context)
    val (statics, sources) = staticFields(definition, context, instanceSources)
    val owner = BeDefineClass(environment.entityName(definition.name), attributes, Nil, statics)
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

  private def arguments(parsed: Seq[NeutralExpression]): ParseStep[List[BeExpression]] = ParseStep.traverse(parsed)(expression)

  /** `parsed` where a value of `expected` type is wanted: a new list takes its item type from there. */
  private def typedExpression(parsed: NeutralExpression, expected: BeDataType): ParseStep[BeExpression] = (parsed, expected) match {
    case (list: E.ListOf, ListType(element)) if list.element.isEmpty => expression(list.copy(element = Some(NeutralType.AnyValue))).map {
      case built: BeFunctionCall => ListFunctionality.of(built.arguments, element)
      case other => other
    }
    case (list: E.ListFilled, ListType(element)) if list.element.isEmpty => for {
      length <- expression(list.length)
      value <- expression(list.value)
    } yield ListFunctionality.filled(length, value, element)
    case (set: E.SetOf, SetType(element)) if set.element.isEmpty => arguments(set.items).map(SetFunctionality.of(_, element))
    case (dict: E.DictOf, DictType(key, value)) if dict.types.isEmpty => entries(dict.entries).map(DictFunctionality.of(_, key, value))
    case _ => expression(parsed).map(coerced(_, expected))
  }

  /** A numeric slot keeps its decimal type even when its value is a whole number. */
  private def coerced(value: BeExpression, expected: BeDataType): BeExpression =
    if expected == BeDataType.Numeric && value.staticInformationExpression.staticType == BeDataType.Int then value match {
      case BeUseValue(BeDataValueLiteral(raw), _) => BeUseValue(BeDataValueLiteral(raw + ".0"), None)
      case _ =>
        val function = it.evadid.vm.pipeline.intrinsics.CoreLibrary.builtinFunctionsByName("float")
        BeFunctionCall.fromDefinition(function, Map(function.inputs.head -> coerced(value, function.inputs.head.variableType)))
    } else value

  private def entries(parsed: Seq[(NeutralExpression, NeutralExpression)]): ParseStep[List[(BeExpression, BeExpression)]] =
    ParseStep.traverse(parsed)((key, value) => for {
      builtKey <- expression(key)
      builtValue <- expression(value)
    } yield (builtKey, builtValue))

  /** `intrinsic` on a value that is a list, or the unsupported `source` when it is not known to be one. */
  private def listOperation(list: BeExpression, intrinsic: BeIntrinsic, arguments: List[BeExpression], source: String): BeExpression =
    list.staticInformationExpression.staticType match {
      case _: ListType => ListFunctionality.call(intrinsic, list, arguments)
      case _ => BeExpressionUnsupported(source, Some(language), "Only values known to be lists can be indexed.")
    }

  private def listMethod(name: String, arity: Int): Option[BeIntrinsic] = IntrinsicSpellings.listMethod(language, name, arity)

  /** Lists, sets and dictionaries: values whose methods are intrinsics found by the receiver's type. */
  private def isCollection(dataType: BeDataType): Boolean = dataType match {
    case _: ListType | _: SetType | _: DictType => true
    case _ => false
  }

  /** The position or key `index` of `receiver` (built as `collection`): with `fromEnd` (Python), a negative whole-number
    * literal index of a list counts from its end, `xs[-1]` is `xs[len(xs) - 1]`, unless the receiver would have to be
    * computed twice; a dictionary's key stays as it is.
    */
  private def indexOf(collection: BeExpression, receiver: NeutralExpression, index: NeutralExpression, fromEnd: Boolean): ParseStep[BeExpression] = {
    def repeatable(value: NeutralExpression): Boolean = value match {
      case _: E.Name | E.Self => true
      case E.Member(inner, _) => repeatable(inner)
      case _ => false
    }
    (collection.staticInformationExpression.staticType, E.wholeNumber(index)) match {
      case (_: ListType | BeDataType.String, Some(position)) if fromEnd && position < 0 && repeatable(receiver) =>
        expression(E.Binary(NeutralOperator.Minus, E.Call(Seq("len"), Seq(receiver)), E.Literal((-position).toString)))
      case _ => expression(index)
    }
  }

  /** Operators that also take lists, sets and dictionaries as they did before collections were typed: comparing them and
    * logic.
    */
  private val collectionOperators: Set[NeutralOperator] = Set(NeutralOperator.Equal, NeutralOperator.NotEqual, NeutralOperator.Is,
    NeutralOperator.IsNot, NeutralOperator.And, NeutralOperator.Or)

  /** Whether `item` is in `collection` (an item of a list or set, a key of a dictionary), or the unsupported `source`. */
  private def contains(collection: BeExpression, item: BeExpression, source: String): BeExpression =
    collection.staticInformationExpression.staticType match {
      case BeDataType.String => TextIntrinsics.call(BeIntrinsic.TextContains, collection, List(item))
      case _: ListType => ListFunctionality.call(BeIntrinsic.ListContains, collection, List(item))
      case _: SetType => SetFunctionality.call(BeIntrinsic.SetContains, collection, List(item))
      case _: DictType => DictFunctionality.call(BeIntrinsic.DictContainsKey, collection, List(item))
      case _ => BeExpressionUnsupported(source, Some(language), "Only values known to be lists, sets or dictionaries can contain items.")
    }

  /** A new collection of `source`'s items or entries: a list or set of a list's or set's items (a dictionary's keys),
    * a dictionary of a dictionary's entries.
    */
  private def copied(operation: NeutralCollectionOperation, source: BeExpression, receiver: NeutralExpression): BeExpression = {
    def unsupported(kind: String) = BeExpressionUnsupported(s"${operation.toString.stripPrefix("To").toLowerCase}(${written(source)})", Some(language),
      s"Only $kind can be copied into a new ${operation.toString.stripPrefix("To").toLowerCase}.")
    (operation, source.staticInformationExpression.staticType) match {
      case (NeutralCollectionOperation.ToList, _: DictType) => DictFunctionality.call(BeIntrinsic.DictKeys, source, Nil)
      case (NeutralCollectionOperation.ToList, _: ListType | _: SetType) => ListFunctionality.from(source)
      case (NeutralCollectionOperation.ToSet, _: DictType) => SetFunctionality.from(DictFunctionality.call(BeIntrinsic.DictKeys, source, Nil))
      case (NeutralCollectionOperation.ToSet, _: ListType | _: SetType) => SetFunctionality.from(source)
      case (NeutralCollectionOperation.ToDict, _: DictType) => DictFunctionality.from(source)
      case (NeutralCollectionOperation.ToDict, _) => unsupported("dictionaries")
      case _ => unsupported("lists, sets and dictionaries")
    }
  }

  private def expression(parsed: NeutralExpression): ParseStep[BeExpression] = parsed match {
    case E.SetOf(items, element) => arguments(items).map(built =>
      SetFunctionality.of(built, element.map(dataType).getOrElse(ListFunctionality.commonType(built))))
    case E.DictOf(pairs, types) => entries(pairs).map(built => types match {
      case Some((key, value)) => DictFunctionality.of(built, dataType(key), dataType(value))
      case None => DictFunctionality.of(built, ListFunctionality.commonType(built.map(_._1)), ListFunctionality.commonType(built.map(_._2)))
    })
    case E.CollectionOperation(NeutralCollectionOperation.Contains, receiver, Seq(value)) => for {
      collection <- expression(receiver)
      item <- expression(value)
    } yield contains(collection, item, s"... in ${describe(receiver)}")
    case E.CollectionOperation(operation @ (NeutralCollectionOperation.ToList | NeutralCollectionOperation.ToSet |
        NeutralCollectionOperation.ToDict), receiver, Seq()) => expression(receiver).map(copied(operation, _, receiver))
    case E.CollectionOperation(operation, _, values) =>
      ParseStep.pure(BeExpressionUnsupported(s"$operation", Some(language), s"$operation takes other values, not ${values.size}."))
    case E.ListOf(items, element) => arguments(items).map(built =>
      ListFunctionality.of(built, element.map(dataType).getOrElse(ListFunctionality.commonType(built))))
    case E.ListFilled(length, value, element) => for {
      size <- expression(length)
      item <- expression(value)
    } yield ListFunctionality.filled(size, item, element.map(dataType).getOrElse(ListFunctionality.commonType(List(item))))
    case E.Index(receiver, index, origin, fromEnd) => for {
      list <- expression(receiver)
      position <- indexOf(list, receiver, index, fromEnd)
      built <- (list.staticInformationExpression.staticType match {
        // Python's `d[k]` reads a key's value.
        case BeDataType.String => TextIntrinsics.call(BeIntrinsic.TextLetter, list, List(position))
        case _: DictType => DictFunctionality.call(BeIntrinsic.DictGet, list, List(position))
        case _ => listOperation(list, BeIntrinsic.ListGet, List(position), s"${describe(receiver)}[...]")
      }) match {
        case unsupported: BeExpressionUnsupported => located(unsupported, origin)
        case call => ParseStep.pure(call)
      }
    } yield built
    // Java arrays count their items with `length`.
    case E.Member(receiver, name) if ListIntrinsics.lengthAttribute(language).contains(name) => expression(receiver).flatMap {
      case list if list.staticInformationExpression.staticType.isInstanceOf[ListType] =>
        ParseStep.pure(ListFunctionality.call(BeIntrinsic.ListLength, list, Nil))
      case _ => memberAccess(receiver, name)
    }
    case E.Literal(raw) => ParseStep.pure(BeUseValue(BeDataValueLiteral(raw), None))
    case E.NoneValue => ParseStep.pure(BeUseValue(BeDataValueUnit(), None))
    case E.Self => ParseStep.inspect(_.currentClass.map(owner => BeCurrentInstance(owner.name))
      .getOrElse(BeExpressionUnsupported(if language.name == "Java" then "this" else "self", Some(language))))
    case E.Name(name) =>
      ParseStep(_.assignVariable(name, BeDataType.AnyType)).map(variable => BeUseValue(BeUseValueReference(variable), Some(variable)))
    case E.Unary(operator, operand) => for {
      value <- expression(operand)
      function <- ParseStep(_.resolveOperator(operator.symbol, 1, List(value)))
    } yield BeFunctionCall.fromDefinition(function, Map(function.inputs.head -> coerced(value, function.inputs.head.variableType)))
    // Computing with collections (Python's set algebra `a | b`, list concatenation `xs + ys`) has no shared form.
    case E.Binary(operator, left, right) if !collectionOperators(operator) => for {
      first <- expression(left)
      second <- expression(right)
      // Joining a collection's text to text (Java's `"items: " + xs`) stays the text `+`.
      joinsText = operator == NeutralOperator.Plus && Seq(first, second).exists(_.staticInformationExpression.staticType == BeDataType.String)
      built <- if !joinsText && Seq(first, second).exists(value => isCollection(value.staticInformationExpression.staticType)) then
          ParseStep.pure(BeExpressionUnsupported(s"${written(first)} ${operator.symbol} ${written(second)}", Some(language),
            s"The operator ${operator.symbol} does not compute with lists, sets or dictionaries."))
        else ParseStep(_.resolveOperator(operator.symbol, 2, List(first, second)))
          .map(function => BeFunctionCall.fromDefinition(function, function.inputs.zip(List(first, second)).map((parameter, argument) =>
            parameter -> (if operator == NeutralOperator.Power then coerced(argument, parameter.variableType) else argument)).toMap))
    } yield built
    case E.Binary(operator, left, right) => for {
      first <- expression(left)
      second <- expression(right)
      function <- ParseStep(_.resolveOperator(operator.symbol, 2, List(first, second)))
    } yield BeFunctionCall.fromDefinition(function, function.inputs.zip(List(first, second)).map((parameter, argument) =>
            parameter -> (if operator == NeutralOperator.Power then coerced(argument, parameter.variableType) else argument)).toMap)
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
    } yield owner.fold[BeExpression](BeExpressionUnsupported(
      s"${if language.name == "Java" then "new " else ""}$className(${bound.map(written).mkString(", ")})", Some(language),
      s"The class '$className' has no shared definition."))(known => bind(className, BeCallTarget.Constructor(constructor(known)), bound))
    case E.ListOperation(operation, receiver, values) => for {
      list <- expression(receiver)
      bound <- arguments(values)
    } yield ListFunctionality.call(operation match {
      case NeutralListOperation.Get => BeIntrinsic.ListGet
      case NeutralListOperation.Set => BeIntrinsic.ListSet
      case NeutralListOperation.Append => BeIntrinsic.ListAppend
      case NeutralListOperation.Length => BeIntrinsic.ListLength
      case NeutralListOperation.IndexOf => BeIntrinsic.ListIndexOf
      case NeutralListOperation.RemoveAt => BeIntrinsic.ListRemoveAt
      case NeutralListOperation.Insert => BeIntrinsic.ListInsert
    }, list, bound)
    case value: E.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason), value.origin)
  }

  /** `receiver.name`: an object's attribute, or a static attribute when `receiver` names a class (and no variable). */
  private def memberAccess(receiver: NeutralExpression, name: String): ParseStep[BeExpression] = for {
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
        members.find(_.name.universalInterpretation() == environment.entityName(name).universalInterpretation())
          .map(member => BeMemberAccess(instance, member))
      }.getOrElse(BeExpressionUnsupported(s"${describe(receiver)}.$name", Some(language))))
    } yield access

  /** An assignment to an attribute nothing defines (`Config.limit = 3`) keeps its source, like a read of one;
    * [[it.evadid.vm.conversion.dependencies.UnknownDependencies]] collects its target.
    */
  private def unknownAssignment(target: String, value: BeExpression): BeExpressionUnsupported = {
    val printed = (if language == it.evadid.core.datastructures.language.AppLanguage.Java then it.evadid.vm.pipeline.javacode.BeToJava.fragment(value, English)
      else it.evadid.vm.pipeline.pythoncode.BeToPython.fragment(value, English)).trim.stripSuffix(";")
    BeExpressionUnsupported(s"$target = $printed${if language.name == "Java" then ";" else ""}", Some(language),
      s"Cannot resolve the member assignment to '$target'.")
  }

  private def describe(parsed: NeutralExpression): String = parsed match {
    case E.Name(name) => name
    case E.Literal(raw) => raw
    case E.Self => if language.name == "Java" then "this" else "self"
    case E.Member(receiver, name) => s"${describe(receiver)}.$name"
    case other => other.toString
  }

  private def bind(name: String, target: BeCallTarget, arguments: List[BeExpression]): BeFunctionCall = {
    require(arguments.size == target.definition.inputs.size,
      s"Call '$name' expects ${target.definition.inputs.size} arguments, received ${arguments.size}.")
    BeFunctionCall(target, target.definition.inputs.zip(arguments).map((parameter, argument) => parameter ->
      (if target.definition.intrinsic.nonEmpty then argument else coerced(argument, parameter.variableType))).toMap)
  }

  private def constructor(owner: BeDefineClass): BeDefineFunction =
    owner.methods.find(_.functionTypeInfo.funcType == Constructor).getOrElse(
      BeDefineFunction(Nil, None, BeExpression.pass, BeFunctionTypeInfo(Some(owner.copy(methods = Nil)), None, Constructor)))

  private def findMethod(owner: BeDefineClass, sourceName: String): BeDefineFunction =
    owner.methods.find(_.functionTypeInfo.displayName.universalInterpretation() == environment.entityName(sourceName).universalInterpretation())
      .getOrElse(throw IllegalArgumentException(s"Class '${owner.name.universalInterpretation()}' has no method '$sourceName'."))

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
            val method = findMethod(owner, methodName)
            require(method.functionTypeInfo.funcType == StaticMethod, s"Instance method '$name' needs an object.")
            ParseStep.pure(bind(name, BeCallTarget.StaticMethod(method), arguments))
          case None if path.head == "self" || path.head == "this" ||
              context.lookupVariable(path.head).exists(variable =>
                variable.variableType == BeDataType.String || context.classForType(variable.variableType).nonEmpty || isCollection(variable.variableType)) =>
            val receiverPath = path.init
            val receiver = receiverPath.tail.foldLeft[NeutralExpression](
              if receiverPath.head == "self" || receiverPath.head == "this" then E.Self else E.Name(receiverPath.head))(E.Member(_, _))
            expression(receiver).map(instanceCall(_, name, methodName, arguments, context))
          case None => moduleFunction(name, arguments)
        }
      case None => moduleFunction(name, arguments)
    }
  }

  private def written(value: BeExpression): String =
    if language.name == "Java" then it.evadid.vm.pipeline.javacode.BeToJava.fragment(value, English).trim.stripSuffix(";")
    else it.evadid.vm.pipeline.pythoncode.BeToPython.fragment(value, English)

  private def unsupportedMethod(instance: BeExpression, method: String, arguments: Seq[BeExpression]): BeExpressionUnsupported = {
    def written(value: BeExpression) = if language.name == "Java" then it.evadid.vm.pipeline.javacode.BeToJava.fragment(value, English)
      else it.evadid.vm.pipeline.pythoncode.BeToPython.fragment(value, English)
    BeExpressionUnsupported(s"${written(instance)}.$method(${arguments.map(written).mkString(", ")})", Some(language),
      s"This method has no shared form for the receiver's type.")
  }

  private def instanceCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): BeExpression =
    instance.staticInformationExpression.staticType match {
      case BeDataType.String if language.name == "Java" && methodName == "repeat" && arguments.size == 1 =>
        val definition = it.evadid.vm.pipeline.intrinsics.CoreLibrary.operatorDefinitionsWithSymbols.collectFirst {
          case ("*", function) if function.inputs.head.variableType == BeDataType.String => function
        }.get
        val count = arguments.head match {
          case maximum: BeFunctionCall if maximum.funcDef.intrinsic.contains(BeIntrinsic.Maximum) && maximum.arguments.headOption.exists {
            case BeUseValue(BeDataValueLiteral("0"), _) => true
            case _ => false
          } => maximum.arguments(1)
          case other => other
        }
        BeFunctionCall.fromDefinition(definition, definition.inputs.zip(List(instance, count)).toMap)
      case BeDataType.String => TextIntrinsics.methods.get((language, methodName, arguments.size)).fold[BeExpression](
        unsupportedMethod(instance, methodName, arguments))(TextIntrinsics.call(_, instance, arguments))
      case _: ListType => listMethod(methodName, arguments.size).fold[BeExpression](
        unsupportedMethod(instance, methodName, arguments))(
        ListFunctionality.call(_, instance, arguments))
      case _: SetType => IntrinsicSpellings.setMethod(language, methodName, arguments.size).fold[BeExpression](
        BeExpressionUnsupported(name, Some(language), s"Sets have no method '$methodName' with ${arguments.size} arguments."))(
        SetFunctionality.call(_, instance, arguments))
      case _: DictType => IntrinsicSpellings.dictMethod(language, methodName, arguments.size).fold[BeExpression](
        BeExpressionUnsupported(name, Some(language), s"Dictionaries have no method '$methodName' with ${arguments.size} arguments."))(
        DictFunctionality.call(_, instance, arguments))
      case _ => objectCall(instance, name, methodName, arguments, context)
    }

  private def objectCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): BeExpression =
    context.classForType(instance.staticInformationExpression.staticType) match {
      case None => unsupportedMethod(instance, methodName, arguments)
      case Some(owner) =>
        val method = findMethod(owner, methodName)
        require(method.functionTypeInfo.funcType == Method, s"Static method '$name' must be called on its class.")
        bind(name, BeCallTarget.InstanceMethod(instance, method), arguments)
    }

  private def moduleFunction(name: String, arguments: List[BeExpression]): ParseStep[BeExpression] = arguments match {
    case List(value @ BeUseValue(_: BeDataValueLiteral, _)) if name == "float" && value.staticInformationExpression.staticType == BeDataType.Int =>
      ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(coerced(value, BeDataType.Numeric)))
    case List(value) if name == "int" && value.staticInformationExpression.staticType == BeDataType.Int ||
        name == "float" && arguments.size == 1 && arguments.head.staticInformationExpression.staticType == BeDataType.Numeric =>
      ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(value))
    case List(list, item) if name == "index_of" && language.name == "Python" =>
      ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(listOperation(list, BeIntrinsic.ListIndexOf, List(item), "index_of(...)")))
    case List(text) if name == "len" && language.name == "Python" && text.staticInformationExpression.staticType == BeDataType.String =>
      ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(TextIntrinsics.call(BeIntrinsic.TextLength, text, Nil)))
    // Python counts a list's items with `len`, unless the program defines its own `len`.
    case List(collection) if ListIntrinsics.lengthFunction(language).contains(name) && isCollection(collection.staticInformationExpression.staticType) =>
      ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own =>
        if own then functionCall(name, arguments) else ParseStep.pure(collection.staticInformationExpression.staticType match {
          case _: SetType => SetFunctionality.call(BeIntrinsic.SetSize, collection, Nil)
          case _: DictType => DictFunctionality.call(BeIntrinsic.DictSize, collection, Nil)
          case _ => ListFunctionality.call(BeIntrinsic.ListLength, collection, Nil)
        }))
    case _ => functionCall(name, arguments)
  }

  private def functionCall(name: String, arguments: List[BeExpression]): ParseStep[BeFunctionCall] = for {
    resolved <- ParseStep(_.resolveFunction(name, arguments.length))
    function <- ParseStep(_.ensureFunctionArity(name, resolved, arguments.length))
  } yield {
    val specialized = it.evadid.vm.pipeline.intrinsics.CoreLibrary.specialized(function, arguments)
    BeFunctionCall.fromDefinition(specialized, specialized.inputs.zip(arguments).map((parameter, argument) =>
      parameter -> (if specialized.intrinsic.nonEmpty then argument else coerced(argument, parameter.variableType))).toMap)
  }

  private def inferredType(value: BeExpression): BeDataType = value.staticInformationExpression.staticType match {
    case BeDataType.Error => BeDataType.AnyType
    case other => other
  }

  def dataType(parsed: NeutralType): BeDataType = parsed match {
    case NeutralType.AnyValue => BeDataType.AnyType
    case NeutralType.Integer => BeDataType.Int
    case NeutralType.Numeric => BeDataType.Numeric
    case NeutralType.Boolean => BeDataType.Boolean
    case NeutralType.Text => BeDataType.String
    case NeutralType.Date => BeDataType.Date
    case NeutralType.Unit => BeDataType.Unit
    case NeutralType.Named(name) => BeDataType.ClassType(environment.entityName(name))
    case NeutralType.Union(options) => BeUnionAllowedTypes(options.map(dataType).toSet)
    case NeutralType.ListOf(element) => ListType(dataType(element))
    case NeutralType.SetOf(element) => SetType(dataType(element))
    case NeutralType.DictOf(key, value) => DictType(dataType(key), dataType(value))
  }

  private def dataType(parsed: Option[NeutralType]): BeDataType = parsed.map(dataType).getOrElse(BeDataType.AnyType)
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
