package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.intrinsics.TextIntrinsics
import it.evadid.vm.conversion.UnsupportedReason

import it.evadid.vm.conversion.neutral.*
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, ListIntrinsics}
import it.evadid.vm.conversion.javacode.BeToJava
import it.evadid.vm.conversion.pythoncode.BeToPython

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency}
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method, StaticMethod}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, BeSourceDefinition, BeSourceDefinitionKind}
import it.evadid.vm.conversion.layer.StructureType
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.binding.SymbolTable.{CurrentlyKnownStructures, ParseContext, ParsedSources}
import it.evadid.vm.conversion.layer.{AppliedPattern, BehaviorDifference, PatternInfo, PipelineDiagnostic, PipelineLocation, Messages, SourceIdentity, SourceSpan}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.types.BeDataType.{DictType, ListType, SetType}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}

/** Second front-end step: binds a [[NeutralProgram]] to definitions and builds the shared tree.
  *
  * Classes are declared (signatures first) before any body is read, and each block reserves the
  * names of the functions and classes it declares, so calls bind to user definitions before falling
  * back to known names such as turtle commands or `print`; library calls bind only to the libraries the program
  * depends on. Each step reads the immutable [[ParseContext]] and passes on what it learned ([[ParseStep]]), in
  * source order, including where definitions and placeholders came from ([[ParsedSources]]).
  */
private[conversion] final class ParsedProgramBuilder(language: ProgrammingLanguage) {

  import TypeEvidence.dataType

  import ParsedProgramBuilder.Result

  /** `source`, a program depending on `dependencies`, bound by this language's builder ([[ParsedProgramBuilder.bindParts]]
    * of one part).
    */
  def build(source: NeutralProgram, dependencies: Set[BeDependency]): Result =
    ParsedProgramBuilder.bindParts(Seq(this -> source), dependencies, readsSnap = language == SnapLanguage)

  /** A part's bound top-level `statements` in the order and form this language runs them: Java's methods before the
    * fields calling them ([[JavaToExpression.arranged]]), Python without an empty entry function
    * ([[PythonToExpression.arranged]]). Every part of this language is arranged so, alone or with parts of others.
    */
  private def arranged(statements: List[BeExpression]): List[BeExpression] = language match {
    case Java => JavaToExpression.arranged(statements)
    case Python => PythonToExpression.arranged(statements)
    case _ => statements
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
    }.toSet, ParsedProgramBuilder.overloaded(statements)))
    built <- ParseStep.traverse(typedCounters(statements))(statement)
  } yield SetAlgebraStatements.placed(SetAlgebraStatements.joined(built.filter(keep)), language, written)

  /** A declaration without a value right before a loop over that name is the loop counter's type (Python's
    * `d: float` before `for d in range(3)`), as Python cannot annotate the counter itself. Before a loop over a
    * collection it only declares the variable the loop sets (Java's `int x;` that keeps the last item): the items give
    * its type.
    */
  private def typedCounters(statements: Seq[NeutralStatement]): Seq[NeutralStatement] = statements match {
    case S.Declare(name, typeHint, None, _) +: (loop: S.For) +: rest if loop.variable == name && loop.typeHint.isEmpty =>
      loop.copy(typeHint = typeHint) +: typedCounters(rest)
    case S.Declare(name, _, None, _) +: (loop: S.ForEach) +: rest if loop.variable == name => loop +: typedCounters(rest)
    case first +: rest => first +: typedCounters(rest)
    case _ => Seq.empty
  }

  private def body(statements: Seq[NeutralStatement]): ParseStep[BeSequence] = block(statements).map(BeSequence.optionalBody)

  private def defineVariable(name: String, dataType: BeDataType): ParseStep[BeDefineVariable] = ParseStep(_.defineVariable(name, dataType))

  private def defineParameter(parameter: NeutralParameter): ParseStep[BeDefineVariable] = defineVariable(parameter.name, declaredType(parameter.typeHint))

  /** `parsed` built, recorded as coming from the source statement it was read from: definitions record their own. */
  private def statement(parsed: NeutralStatement): ParseStep[BeExpression] = parsed match {
    case _: S.ClassDef | _: S.FunctionDef => statementValue(parsed)
    case _ => statementValue(parsed).flatMap(built => S.originOf(parsed).fold(ParseStep.pure(built))(span =>
      ParseStep(context => (built, context.withSources(_.statement(built, span))))))
  }

  private def statementValue(parsed: NeutralStatement): ParseStep[BeExpression] = parsed match {
    case definition: S.ClassDef => buildClass(definition)
    case definition: S.FunctionDef => buildFunction(definition)
    case S.Declare(name, Some(typeHint), initial, _) => for {
      variable <- defineVariable(name, dataType(typeHint))
      value <- ParseStep.traverse(initial.toList)(value => typedExpression(startingValue(value, variable.variableType), variable.variableType))
    } yield variable.copy(initValue = value.headOption)
    // A declaration the inference left untyped: the variable has the type of its value.
    case S.Declare(name, None, initial, _) => for {
      value <- ParseStep.traverse(initial.toList)(expression)
      variable <- defineVariable(name, value.headOption.fold(BeDataType.AnyType)(inferredType))
      _ <- applyingAny(forms.variableTyped(name, variable.variableType))
    } yield variable.copy(initValue = value.headOption)
    // Assignments bind to module variables already; `global` makes sure the module variable exists and is the one the
    // scope's loops count with.
    case S.Global(names) =>
      ParseStep.traverse(names)(name => ParseStep(_.globalVariable(name))).map(_ => BeExpression.pass)
    case S.Assign(name, Some(typeHint), value, _) => for {
      variable <- defineVariable(name, dataType(typeHint))
      built <- typedExpression(startingValue(value, variable.variableType), variable.variableType)
    } yield BeAssignVariable(variable, built)
    // Python's `a op= b` changes a set in place; other values are assigned `a op b`.
    case S.Assign(name, None, E.CollectionOperation(NeutralCollectionOperation.Update(operator), target, Seq(change)), _) => for {
      first <- expression(target)
      second <- expression(change)
      built <- (first.staticInformationExpression.staticType, second.staticInformationExpression.staticType) match {
        case (_: SetType, _: SetType) => ParseStep.pure((operator match {
          case NeutralOperator.BitOr => SetFunctionality.bound(BeIntrinsic.SetAddAll, first, List(second))
          case NeutralOperator.BitAnd => SetFunctionality.bound(BeIntrinsic.SetRetainAll, first, List(second))
          case NeutralOperator.Minus => SetFunctionality.bound(BeIntrinsic.SetRemoveAll, first, List(second))
          case _ => Left(SetFunctionality.symmetricDifferenceReason)
        }).fold(BeExpressionUnsupported(s"$name ${operator.symbol}= ${written(second)}", Some(language), _), identity))
        case _ => binary(operator, first, second).flatMap(assigned(name, _))
      }
    } yield built
    case S.Assign(name, None, value, _) => expression(value).flatMap(assigned(name, _))
    case S.AssignMember(receiver, member, value, _) =>
      expression(E.Member(receiver, member)).flatMap {
        case BeMemberAccess(instance, field) => expression(value).map(BeAssignMember(instance, field, _))
        case _ => expression(value).map(unknownAssignment(s"${describe(receiver)}.$member", _))
      }
    case S.AssignIndex(receiver, index, value, fromEnd, _) => for {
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
    case S.If(condition, thenBody, elseBody, _) => for {
      test <- expression(condition)
      thenBranch <- body(thenBody)
      elseBranch <- body(elseBody)
    } yield BeIfElse(BeSequence.conditionalBody(List(test)), thenBranch, elseBranch)
    case S.While(condition, loopBody, _) => for {
      test <- expression(condition)
      repeated <- body(loopBody)
    } yield BeWhile(BeSequence.conditionalBody(List(test)), repeated)
    case S.Repeat(times, loopBody, _, head) => for {
      count <- expression(times)
      repeated <- body(loopBody)
      loop = BeRepeatNr(count, repeated)
      _ <- headReported(head, loop)
    } yield loop
    case S.For(variable, start, end, loopBody, direction, typeHint, _, head) => for {
      first <- expression(start)
      last <- expression(end)
      // The variable of the loop's own scope; a new one has the declared type, else Python's `range` counts with whole numbers.
      counter <- ParseStep(_.localVariable(variable, typeHint.fold(BeDataType.Int)(dataType)))
      repeated <- body(loopBody)
      loop = BeFor(counter, first, last, repeated, direction match {
        case NeutralCountDirection.Up => BeFor.Direction.Up
        case NeutralCountDirection.Down => BeFor.Direction.Down
        case NeutralCountDirection.Either => BeFor.Direction.Either
      })
      _ <- headReported(head, loop)
    } yield loop
    case S.ForEach(variable, collection, loopBody, origin) => expression(collection).flatMap { items =>
      BeForEach.itemType(items.staticInformationExpression.staticType) match {
        // The variable of the loop's own scope, else a new one of the items' type.
        case Some(itemType) => for {
          item <- ParseStep(_.localVariable(variable, itemType))
          repeated <- body(loopBody)
        } yield BeForEach(item, items, repeated)
        // Snap's `for each` iterates lists only, as its list blocks make lists whatever type is known for the value; a loop
        // over a value without a shared form keeps its body, only the value is unsupported.
        case None if language == SnapLanguage || items.isInstanceOf[BeExpressionUnsupported] => for {
          item <- ParseStep(_.localVariable(variable, BeDataType.AnyType))
          repeated <- body(loopBody)
        } yield BeForEach(item, items, repeated)
        case None => located(BeExpressionUnsupported(
          if language == Java then s"for (... $variable : ${describe(collection)})"
          else s"for $variable in ${describe(collection)}:", Some(language), "Only lists, sets and dictionaries can be iterated."), origin)
      }
    }
    case S.Return(value, _) => for {
      values <- ParseStep.traverse(value.toList)(expression)
      result <- ParseStep.inspect(_.result)
      _ <- ParseStep.traverse(values)(returned => result.fold(ParseStep.pure(()))(castReported(returned, _)))
    } yield BeReturn(values.headOption)
    case S.Evaluate(value, _) => expression(value)
    case S.Comment(text) => ParseStep.pure(BeSingleLineComment(LanguageMap.universalMap(text)))
    case S.Pass => ParseStep.pure(BeExpression.pass)
    case value: S.Unsupported if value.unparsable => located(BeExpressionUnparsable(value.source, value.reason, Some(language)), value.origin)
    case value: S.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason, value.definition.map(definition =>
      BeSourceDefinition(BeEntityName.fromCodeString(definition.identifierGiven),
        if definition.typeToDefine == StructureType.Class then BeSourceDefinitionKind.Class else BeSourceDefinitionKind.Function))), value.origin)
  }

  /** `value` with [[E.TypeDefault]] resolved to the default of `dataType`, the type of the variable it starts. */
  private def startingValue(value: NeutralExpression, dataType: BeDataType): NeutralExpression = value match {
    case E.TypeDefault => E.Literal(TypeEvidence.defaultLiteral(dataType))
    case other => other
  }

  /** `built` assigned to the variable `name`, which keeps its type. */
  private def assigned(name: String, built: BeExpression): ParseStep[BeExpression] = for {
    fresh <- ParseStep.inspect(_.lookupVariable(name).isEmpty)
    variable <- ParseStep(_.assignVariable(name, inferredType(built)))
    // A new variable the source gives no type is written with the one it has ([[WrittenForms.variableTyped]]).
    _ <- if fresh then applyingAny(forms.variableTyped(name, variable.variableType)) else ParseStep.pure(())
    assignment <- assignedTo(variable, built)
  } yield assignment

  private def assignedTo(variable: BeDefineVariable, built: BeExpression): ParseStep[BeExpression] = {
    if variable.variableType != BeDataType.AnyType && inferredType(built) != BeDataType.AnyType &&
      !(Set(BeDataType.Int, BeDataType.Numeric)(variable.variableType) && Set(BeDataType.Int, BeDataType.Numeric)(inferredType(built))) &&
      !variable.variableType.canTakeValuesFrom(inferredType(built)).possibleWithoutSyntaxErrors then
      ParseStep.pure(BeAssignVariable(variable, BeExpressionUnsupported(written(built), Some(language), UnsupportedReason.VariableTypeChanged.english)))
    else takenAs(built, variable.variableType).map(BeAssignVariable(variable, _))
  }

  /** Parameters and locals live in the function's own scope; its signature is known to its body for recursion. */
  private def buildFunction(definition: S.FunctionDef): ParseStep[BeDefineFunction] = for {
    outer <- ParseStep.inspect(_.result)
    _ <- ParseStep.update(_.pushScope.copy(result = result(definition.returnType).map(_.variableType)))
    parameters <- ParseStep.traverse(definition.parameters)(defineParameter)
    signature = BeDefineFunction(parameters, result(definition.returnType), BeExpression.pass,
      BeDefineFunction.functionInfo(BeEntityName.fromCodeString(definition.name)))
    _ <- ParseStep.update(_.declareFunction(definition.name, signature))
    built <- body(definition.body).map(code => signature.copy(body = code))
    _ <- ParseStep.update(_.popScope.copy(result = outer).registerFunction(definition.name, built)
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
      method.parameters.map(parameter => BeDefineVariable(BeEntityName.fromCodeString(parameter.name), declaredType(parameter.typeHint))).toList,
      result(method.returnType),
      BeExpression.pass,
      BeFunctionTypeInfo(Some(owner), Option.when(kind(method) != Constructor)(BeEntityName.fromCodeString(method.name)), kind(method)),
      visibility = method.visibility)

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
      val reported = typeReported(definition.name, field, fieldType, done.exists(_.name.universalInterpretation() ==
        BeEntityName.fromCodeString(field.name).universalInterpretation()), sources)
      (done :+ BeDefineVariable(BeEntityName.fromCodeString(field.name), fieldType, initial.map(_._1), field.visibility),
        initial.fold(reported)((built, after) => fieldSource(field, built, after.sources)))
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
      val reported = typeReported(definition.name, field, fieldType, seen = false, sources)
      (done :+ BeDefineVariable(BeEntityName.fromCodeString(field.name), fieldType, value.map(_._1), field.visibility),
        value.fold(reported)((built, after) => fieldSource(field, built, after.sources)))
    }
    (read.toList, after)
  }

  /** `sources` with the attribute `field` of the class `owner`, `seen` first or not, reported as declared with its type
    * `fieldType` where its source leaves the type out ([[WrittenForms.attributeTyped]]).
    */
  private def typeReported(owner: String, field: S.Field, fieldType: BeDataType, seen: Boolean, sources: ParsedSources): ParsedSources =
    if seen || field.typeHint.nonEmpty then sources
    else field.origin.zip(forms.attributeTyped(owner, field.name, fieldType, field.isStatic)).fold(sources)((span, pattern) => sources.appliedAt(pattern, span))

  /** `sources` with the initial value `built` of `field` recorded as coming from the field's declaration. */
  private def fieldSource(field: S.Field, built: BeExpression, sources: ParsedSources): ParsedSources =
    field.origin.fold(sources)(sources.statement(built, _))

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
      val methodContext = withParameters(classContext.child(Option.when(kind(method) != StaticMethod)(owner)).withSources(_ => sources)
        .copy(result = result(method.returnType).map(_.variableType)), method.parameters)
      val (code, after) = body(method.body).run(methodContext)
      val built = methodSignature(owner, method).copy(body = code)
      (done :+ built, method.origin.fold(after.sources)(after.sources.function(_, built)))
    }
    val built = owner.copy(methods = methods.toList)
    val reported = definition.origin.zip(ParsedProgramBuilder.classNameWritten(definition.name)).fold(sources)((span, pattern) => sources.appliedAt(pattern, span))
    (built, context.registerClass(definition.name, built).withSources(_ => reported))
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
    case _ => expression(parsed).flatMap(takenAs(_, expected))
  }

  /** Calls and member reads, bound to their definitions. */
  private val calls = CallBinding(language, expression, describe, written, coerced, listOperation(_, _, _, _))

  /** How the language names the current object. */
  private val selfKeyword: String = if language == Java then "this" else "self"

  /** `pattern` applied to the statement being built, which locates it ([[ParsedSources.applying]]). */
  private def applying(pattern: PatternInfo): ParseStep[Unit] = ParseStep.update(_.withSources(_.applying(pattern)))

  /** The forms the language's writer writes otherwise, which binding reports. */
  private val forms = WrittenForms.of(language)

  /** `sources` with what [[ParsedTypeInference]] typed in the top-level statement `read` (as `typed`) reported as written
    * with the types the source leaves out: functions' parameters and results ([[WrittenForms.signatureTyped]]) and
    * variables at their first assignment ([[WrittenForms.variableTyped]]).
    */
  private[binding] def typesReported(read: NeutralStatement, typed: NeutralStatement, sources: ParsedSources): ParsedSources = {
    def reported(sources: ParsedSources, function: (S.FunctionDef, S.FunctionDef)): ParsedSources = function match {
      case (source, inferred) =>
        val parameters = source.parameters.zip(inferred.parameters).collect {
          case (NeutralParameter(name, None), NeutralParameter(_, hint)) => name -> declaredType(hint)
        }
        val result = Option.when(source.returnType.isEmpty)(inferred.returnType).flatten.filterNot(_ == NeutralType.Unit).map(dataType)
        source.origin.zip(forms.signatureTyped(source.name, parameters, result)).fold(sources)((span, pattern) => sources.appliedAt(pattern, span))
    }

    def bodies(statement: NeutralStatement): Seq[Seq[NeutralStatement]] = statement match {
      case definition: S.FunctionDef => Seq(definition.body)
      case definition: S.ClassDef => definition.methods.map(_.body)
      case branch: S.If => Seq(branch.thenBody, branch.elseBody)
      case loop: S.While => Seq(loop.body)
      case loop: S.Repeat => Seq(loop.body)
      case loop: S.For => Seq(loop.body)
      case loop: S.ForEach => Seq(loop.body)
      case _ => Nil
    }

    // Inference only adds types, so the source's and the typed statements correspond one to one.
    def variables(sources: ParsedSources, statement: (NeutralStatement, NeutralStatement)): ParsedSources = statement match {
      case (S.Assign(name, None, _, Some(span)), S.Assign(_, Some(hint), _, _)) =>
        forms.variableTyped(name, dataType(hint)).fold(sources)(sources.appliedAt(_, span))
      case (S.Declare(name, None, _, Some(span)), S.Declare(_, Some(hint), _, _)) =>
        forms.variableTyped(name, dataType(hint)).fold(sources)(sources.appliedAt(_, span))
      case (source, inferred) => bodies(source).zip(bodies(inferred)).flatMap(_.zip(_)).foldLeft(sources)(variables)
    }

    val signatures = (read, typed) match {
      case (source: S.FunctionDef, inferred: S.FunctionDef) => reported(sources, source -> inferred)
      case (source: S.ClassDef, inferred: S.ClassDef) => source.methods.zip(inferred.methods).foldLeft(sources)(reported)
      case _ => sources
    }
    variables(signatures, read -> typed)
  }

  /** `pattern`, if any, applied to the statement being built ([[applying]]). */
  private def applyingAny(pattern: Option[PatternInfo]): ParseStep[Unit] = pattern.fold(ParseStep.pure(()))(applying)

  /** Reports `value`, taken as a `wanted` value (a variable's value, a function's result), as written otherwise
    * ([[WrittenForms.taken]]).
    */
  private def castReported(value: BeExpression, wanted: BeDataType): ParseStep[Unit] = applyingAny(forms.taken(value, wanted))

  /** `value` where a `wanted` value is taken: its left-out cast reported ([[castReported]]) and [[coerced]]. */
  private def takenAs(value: BeExpression, wanted: BeDataType): ParseStep[BeExpression] =
    castReported(value, wanted).flatMap(_ => coerced(value, wanted))

  /** Reports a counting loop, read with `head`, as written otherwise ([[WrittenForms.loop]]). */
  private def headReported(head: Option[NeutralCountingHead], loop: BeExpression): ParseStep[Unit] =
    applyingAny(head.flatMap(forms.loop(_, loop)))

  /** A numeric slot keeps its decimal type even when its value is a whole number: a whole-number literal becomes a
    * decimal literal (`3` → `3.0`, recorded for [[ParsedProgramBuilder.decimalLiteral]]), another whole number is
    * converted (`float(n)`).
    */
  private def coerced(value: BeExpression, expected: BeDataType): ParseStep[BeExpression] =
    if expected == BeDataType.Numeric && value.staticInformationExpression.staticType == BeDataType.Int then value match {
      case BeUseValue(BeDataValueLiteral(raw), _) =>
        applying(ParsedProgramBuilder.decimalLiteral).map(_ => BeUseValue(BeDataValueLiteral(raw + ".0"), None))
      case _ =>
        val function = CoreLibrary.builtinFunctionsByName("float")
        ParseStep.pure(BeFunctionCall.fromDefinition(function, Map(function.inputs.head -> value)))
    } else ParseStep.pure(value)

  /** A call of the operator `function` with `values`: a power's operands are decimals ([[coerced]]). */
  private def operatorCall(function: BeDefineFunction, operator: NeutralOperator, values: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.traverse(function.inputs.zip(values))((parameter, argument) =>
        (if operator == NeutralOperator.Power then coerced(argument, parameter.variableType) else ParseStep.pure(argument)).map(parameter -> _))
      .map(arguments => BeFunctionCall.fromDefinition(function, arguments.toMap))

  private def entries(parsed: Seq[(NeutralExpression, NeutralExpression)]): ParseStep[List[(BeExpression, BeExpression)]] =
    ParseStep.traverse(parsed)((key, value) => for {
      builtKey <- expression(key)
      builtValue <- expression(value)
    } yield (builtKey, builtValue))

  /** `intrinsic` on a value that is a list, or the unsupported `source` when it is not known to be one. */
  private def listOperation(list: BeExpression, intrinsic: BeIntrinsic, arguments: List[BeExpression], source: String,
      reason: String = "Only values known to be lists can be indexed."): BeExpression =
    list.staticInformationExpression.staticType match {
      case _: ListType => ListFunctionality.call(intrinsic, list, arguments)
      case _ => BeExpressionUnsupported(source, Some(language), reason)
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
    case E.CollectionOperation(operation@(NeutralCollectionOperation.ToList | NeutralCollectionOperation.ToSet |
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
      case _ => calls.memberAccess(receiver, name)
    }
    case E.Literal(raw) => ParseStep.pure(BeUseValue(BeDataValueLiteral(raw), None))
    case E.NoneValue => ParseStep.pure(BeUseValue(BeDataValueUnit(), None))
    // The start of a variable whose type is not known: Snap's `0`.
    case E.TypeDefault => expression(E.Literal(TypeEvidence.defaultLiteral(BeDataType.AnyType)))
    case E.Self => ParseStep.inspect(_.currentClass.map(owner => BeCurrentInstance(owner.name))
      .getOrElse(BeExpressionUnsupported(selfKeyword, Some(language))))
    case E.Name(name) =>
      ParseStep(_.assignVariable(name, BeDataType.AnyType)).map(variable => BeUseValue(BeUseValueReference(variable), Some(variable)))
    case E.Unary(operator, operand) => for {
      value <- expression(operand)
      function <- ParseStep(_.resolveOperator(operator.symbol, 1, List(value)))
      argument <- coerced(value, function.inputs.head.variableType)
    } yield BeFunctionCall.fromDefinition(function, Map(function.inputs.head -> argument))
    // Operators on values; on collections only Python's set algebra ([[binary]]).
    case E.Binary(operator, left, right) if !collectionOperators(operator) => for {
      first <- expression(left)
      second <- expression(right)
      operands <- wholeDivision(operator, first, second)
      built <- binary(operator, operands._1, operands._2)
    } yield built
    case E.Binary(operator, left, right) => for {
      first <- expression(left)
      second <- expression(right)
      function <- ParseStep(_.resolveOperator(operator.symbol, 2, List(first, second)))
      call <- operatorCall(function, operator, List(first, second))
    } yield call
    case E.Call(path, values) => arguments(values).flatMap(calls.call(path, _))
    case E.MethodCall(receiver, name, values) => for {
      instance <- expression(receiver)
      bound <- arguments(values)
      call <- calls.methodCall(instance, name, bound)
    } yield call
    case E.Member(receiver, name) => calls.memberAccess(receiver, name)
    case E.Construct(className, values) => arguments(values).flatMap(calls.construct(className, _))
    case E.ListOperation(NeutralListOperation.Slice, receiver, Seq(start, end), written) => for {
      list <- expression(receiver)
      from <- indexOf(list, receiver, start, fromEnd = language == Python)
      to <- indexOf(list, receiver, end, fromEnd = language == Python)
      built <- listOperation(list, BeIntrinsic.ListSlice, List(from, to), written.fold(s"${describe(receiver)}[...:...]")(_._1),
        "Only values known to be lists have parts (slices).") match {
        case unsupported: BeExpressionUnsupported => located(unsupported, written.map(_._2))
        case call => ParseStep.pure(call)
      }
    } yield built
    case E.ListOperation(operation, receiver, values, _) => for {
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
      case NeutralListOperation.Slice => BeIntrinsic.ListSlice
    }, list, bound)
    case E.Differing(value, difference) => ParseStep.update(_.withSources(_.differing(difference))).flatMap(_ => expression(value))
    case value: E.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason), value.origin)
  }

  /** The operands a division divides, where the source spells them otherwise for the language's sake, reporting a
    * division written otherwise ([[WrittenForms.division]]); other operands as they are.
    */
  private def wholeDivision(operator: NeutralOperator, first: BeExpression, second: BeExpression): ParseStep[(BeExpression, BeExpression)] =
    (if operator == NeutralOperator.Divide then forms.division(first, second) else None) match {
      case Some((dividend, divisor, otherwise)) => applyingAny(otherwise).map(_ => dividend -> divisor)
      case None => ParseStep.pure(first -> second)
    }

  /** `operator` of two values that are no collections or of two sets (Python's set algebra, decided by their types:
    * values of unknown type compute as before). Other collections (list concatenation `xs + ys`) have no shared form.
    */
  private def binary(operator: NeutralOperator, first: BeExpression, second: BeExpression): ParseStep[BeExpression] = {
    def unsupported(reason: String) = BeExpressionUnsupported(s"${written(first)} ${operator.symbol} ${written(second)}", Some(language), reason)

    // Joining a collection's text to text (Java's `"items: " + xs`) stays the text `+`.
    val joinsText = operator == NeutralOperator.Plus && Seq(first, second).exists(_.staticInformationExpression.staticType == BeDataType.String)
    val sets = language == Python && Seq(first, second).forall(_.staticInformationExpression.staticType.isInstanceOf[SetType])
    if sets && (setOperators.contains(operator) || operator == NeutralOperator.LessEqual || operator == NeutralOperator.BitXor) then
      ParseStep.pure((operator match {
        case NeutralOperator.LessEqual => SetFunctionality.contained(first, second)
        case NeutralOperator.BitXor => Left(SetFunctionality.symmetricDifferenceReason)
        case other => SetFunctionality.bound(setOperators(other), first, List(second))
      }).fold(unsupported, identity))
    else if !joinsText && Seq(first, second).exists(value => CallBinding.isCollection(value.staticInformationExpression.staticType)) then
      ParseStep.pure(unsupported(s"The operator ${operator.symbol} does not compute with lists, sets or dictionaries."))
    else ParseStep(_.resolveOperator(operator.symbol, 2, List(first, second))).flatMap(operatorCall(_, operator, List(first, second)))
  }

  /** Python's operators on two sets, besides `<=` (the other set's `containsAll`) and `^` (no shared form). */
  private val setOperators: Map[NeutralOperator, BeIntrinsic] = Map(NeutralOperator.BitOr -> BeIntrinsic.SetUnion,
    NeutralOperator.BitAnd -> BeIntrinsic.SetIntersection, NeutralOperator.Minus -> BeIntrinsic.SetDifference,
    NeutralOperator.GreaterEqual -> BeIntrinsic.SetContainsAll)

  /** An assignment to an attribute nothing defines (`Config.limit = 3`) keeps its source, like a read of one;
    * [[it.evadid.vm.conversion.dependencies.UnknownDependencies]] collects its target.
    */
  private def unknownAssignment(target: String, value: BeExpression): BeExpressionUnsupported = {
    BeExpressionUnsupported(s"$target = ${written(value)}${if language == Java then ";" else ""}", Some(language),
      s"Cannot resolve the member assignment to '$target'.")
  }

  private def describe(parsed: NeutralExpression): String = parsed match {
    case E.Name(name) => name
    case E.Literal(raw) => raw
    case E.Self => selfKeyword
    case E.Member(receiver, name) => s"${describe(receiver)}.$name"
    case E.Unsupported(source, _, _) => source
    case other => other.toString
  }

  /** A built value as the source language writes it, for the source an unsupported form keeps. */
  private def written(value: BeExpression): String =
    (if language == Java then BeToJava.fragment(value, English) else BeToPython.fragment(value, English)).trim.stripSuffix(";")

  private def inferredType(value: BeExpression): BeDataType = value.staticInformationExpression.staticType match {
    case BeDataType.Error => BeDataType.AnyType
    case other => other
  }

  private def declaredType(parsed: Option[NeutralType]): BeDataType = parsed.map(dataType).getOrElse(BeDataType.AnyType)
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

private[conversion] object ParsedProgramBuilder {
  /** The names `statements` define functions of with different numbers of parameters: overloads, which the shared tree
    * tells apart by their number of parameters.
    */
  private def overloaded(statements: Seq[NeutralStatement]): Set[String] =
    statements.collect { case definition: S.FunctionDef => definition }.groupBy(_.name).collect {
      case (name, definitions) if definitions.map(_.parameters.size).distinct.size > 1 => name
    }.toSet

  /** A bound program with where its parts came from, the libraries it calls without depending on them and the functions
    * it calls that nothing defines.
    */
  final case class Result(expression: BeSequence, context: ParseContext,
      sourceFunctions: Map[SourceSpan, BeDefineFunction], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
      missingLibraries: Set[BeDependency], undefinedFunctions: Vector[String]) {
    /** The program the statements start, with what binding recorded. */
    def bound: Bound = Bound(BeStartProgram(expression), sourceOrigins, sourceFunctions, missingLibraries, undefinedFunctions,
      context.sources.applied.map((pattern, span) => pattern -> Some(span)) ++ context.sources.pending.map(_ -> None),
      context.sources.differences.map((difference, span) => difference -> Some(span)) ++ context.sources.pendingDifferences.map(_ -> None))
  }

  /** What binding gives the pipeline: the program, where its bound parts come from, which function each source function
    * became, the libraries it calls without depending on them and the functions it calls that nothing defines.
    */
  final case class Bound(program: BeStartProgram, sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
      sourceFunctions: Map[SourceSpan, BeDefineFunction], missingLibraries: Set[BeDependency], undefinedFunctions: Vector[String],
      applied: Vector[(PatternInfo, Option[SourceSpan])], differences: Vector[(BehaviorDifference, Option[SourceSpan])]) {
    /** The reports of the patterns binding applied ([[patterns]]), at the statements they changed (unlocated where it knows none). */
    def patternReports: Vector[PipelineDiagnostic] = applied.map((pattern, span) =>
      span.fold(AppliedPattern.unlocated(pattern, pattern.description))(at => AppliedPattern.diagnostic(pattern, PipelineLocation(None, at))))

    /** The reports of the behavior differences binding found, at their statements (unlocated where it knows none). */
    def differenceReports: Vector[PipelineDiagnostic] = differences.map((difference, span) =>
      BehaviorDifference.diagnostic(difference, span.map(PipelineLocation(None, _))))
  }

  /** The patterns binding a part in `language` reports: everywhere [[decimalLiteral]] and [[sameTypeConversion]], and
    * the forms the language's writer writes otherwise ([[WrittenForms]]).
    */
  def patterns(language: ProgrammingLanguage): Vector[PatternInfo] = Vector(decimalLiteral, sameTypeConversion, classNameCapitalized) ++
    WrittenForms.of(language).patterns

  /** Relevant: written back, a class `math` reads `class Math`, its uses too. Java and Python write a class's name in
    * upper camel case ([[BeDataType.ClassType]]); binding reports a class written otherwise ([[classNameWritten]]).
    */
  val classNameCapitalized: PatternInfo = PatternInfo("class-name-capitalized", relevant = true)

  /** [[classNameCapitalized]] with the class's names, if the writers write the class `name` with other capitals
    * (`math` as `Math`); a name a language keeps apart (`Math_`, [[it.evadid.vm.naming.SourceNames]]) is written as it is.
    */
  def classNameWritten(name: String): Option[PatternInfo] = {
    val written = BeDataType.ClassType(BeEntityName.fromCodeString(name)).capitalized
    val keptApart = Seq(Java, Python).exists(language => SourceNames.identifier(written, language) == name)
    Option.when(written != name && !keptApart)(classNameCapitalized.copy(description = Messages("ClassNameWritten", Messages.code(name), Messages.code(written))))
  }

  /** Relevant: written back, `(double) d` of a decimal reads `d`, Python's `int(n)` of a whole number `n` and `str(s)`
    * of a text `s` (as an f-string's field `{s}` reads, [[it.evadid.vm.conversion.pythoncode.NormalizePython]]). Binding
    * leaves out a conversion of a value to the type it has, as it changes nothing.
    */
  val sameTypeConversion: PatternInfo = PatternInfo("conversion-to-own-type-left-out", relevant = true)

  /** Relevant: written back, `double x = 3` reads `double x = 3.0` and Python's `x: float = 3` reads `x: float = 3.0`.
    * Binding replaces a whole-number literal where a decimal is expected (a decimal variable's value, a decimal
    * parameter's argument, a power's operand) by the decimal literal, as the value is a decimal from then on.
    */
  val decimalLiteral: PatternInfo = PatternInfo("whole-literal-to-decimal-literal", relevant = true)

  /** The parts of a program, each with the builder of its language, bound as one program in one context: types are
    * inferred over all parts, every part's classes are known to all parts, and each part's statements are bound in
    * order by its builder, so a language's own semantics (unsupported parts' spelling, its method names) stay its own.
    * The neutral parts have passed the reading patterns ([[it.evadid.vm.conversion.Pipelines.neutralReading]]).
    */
  def bindParts(parts: Seq[(ParsedProgramBuilder, NeutralProgram)], dependencies: Set[BeDependency], readsSnap: Boolean): Result = {
    val inferred = ParsedTypeInference.infer(NeutralProgram(parts.flatMap(_._2.statements))).statements
    val bounds = parts.map(_._2.statements.size).scanLeft(0)(_ + _)
    val bound = parts.map(_._1).zip(bounds.zip(bounds.tail).map((from, to) => inferred.slice(from, to)))
    val classes = bound.flatMap((builder, statements) => statements.collect { case definition: S.ClassDef => builder -> definition })
    val named = classes.foldLeft(ParseContext.initial(CurrentlyKnownStructures.fromKnown(SymbolTable.knownStructures(dependencies)), dependencies, readsSnap = readsSnap)) {
      case (context, (_, definition)) => context.registerClass(definition.name, BeDefineClass(BeEntityName.fromCodeString(definition.name), Nil, Nil))
    }
    val declared = classes.foldLeft(named) { case (context, (builder, definition)) =>
      context.registerClass(definition.name, builder.classSignatures(definition, context)._1)
    }
    // Each part calls the functions and classes of the parts after it too.
    val reserved = if bound.size < 2 then declared else declared.reserveCallableNames(inferred.collect {
      case definition: S.FunctionDef => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet, overloaded(inferred))
    // Signatures and variables the source leaves untyped and inference typed, as their writers write them.
    val sources = parts.flatMap(_._2.statements).zip(inferred).zip(bounds.zip(bounds.tail).zip(parts.map(_._1))
        .flatMap { case ((from, to), builder) => Seq.fill(to - from)(builder) })
      .foldLeft(reserved.sources) { case (sources, ((read, typed), builder)) => builder.typesReported(read, typed, sources) }
    val (blocks, context) = ParseStep.traverse(bound.toList)((builder, statements) =>
      builder.block(statements).map(block => block -> builder.arranged(block))).run(reserved.withSources(_ => sources))
    // A definition a language's arrangement leaves out (Python's empty entry function) is no source function.
    val left = blocks.flatMap((block, kept) => if block.size == kept.size then Nil else block.filterNot(statement => kept.exists(_ eq statement)))
    Result(BeSequence.optionalBody(blocks.flatMap(_._2)), context, context.sources.functions.filterNot((_, definition) => left.exists(_ eq definition)),
      context.sources.origins, context.sources.missingLibraries, context.sources.undefinedFunctions)
  }
}
