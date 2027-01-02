package it.evadid.vm.conversion.binding

import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic, UnsupportedReason}
import it.evadid.vm.conversion.intrinsics.TextIntrinsics

import it.evadid.vm.conversion.neutral.*
import it.evadid.vm.conversion.{ReadLanguageProfile, SourceSyntax}
import it.evadid.vm.conversion.snapcode.SnapProfile
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, EmptyCheck, ListIntrinsics, SharedOperations, TypedUse}

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeErrorHandler, BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeNamedFunction, BeDefineVariable, BeDependency,
  BeFunctionKind, BeFunctionSignature, BeIntrinsic, BeReference
}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, BeSourceDefinition, BeSourceDefinitionKind}
import it.evadid.vm.conversion.layer.StructureType
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeSuperInstance, BeUseValue}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.binding.SymbolTable.{CurrentlyKnownStructures, ParseContext, ParsedSources}
import it.evadid.vm.conversion.layer.{AppliedPattern, BehaviorDifference, PatternInfo, Messages, SourceIdentity}
import it.evadid.vm.naming.{BeEntityName, ErrorKind, ErrorNames, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.types.BeDataType.{DictType, ListType, SetType}
import it.evadid.vm.modules.{DictFunctionality, ErrorFunctionality, ListFunctionality, SetFunctionality}

/** Second front-end step: binds a [[NeutralProgram]] to definitions and builds the shared tree.
  *
  * Classes are declared (signatures first) before any body is read, and each block reserves the
  * names of the functions and classes it declares, so calls bind to user definitions before falling
  * back to known names such as turtle commands or `print`; library calls bind only to the libraries the program
  * depends on. Each step reads the immutable [[ParseContext]] and passes on what it learned ([[ParseStep]]), in
  * source order, including where definitions and placeholders came from ([[ParsedSources]]).
  */
private[conversion] final class ParsedProgramBuilder(profile: ReadLanguageProfile) {
  private val language: ProgrammingLanguage = profile.language
  private val syntax: SourceSyntax = profile.sourceSyntax


  import TypeEvidence.dataType

  import ParsedProgramBuilder.Result

  /** `source`, a program depending on `dependencies`, bound by this language's builder ([[ParsedProgramBuilder.bindParts]]
    * of one part).
    */
  def build(source: NeutralProgram, dependencies: Set[BeDependency]): Result =
    ParsedProgramBuilder.bindParts(Seq(this -> source), dependencies, readsSnap = profile == SnapProfile)

  /** A part's bound top-level `statements` in the order and form this language runs them: Java's methods before the
    * fields calling them ([[JavaToExpression.arranged]]), Python without an empty entry function
    * ([[PythonToExpression.arranged]]). Every part of this language is arranged so, alone or with parts of others.
    */
  private def arranged(statements: List[BeExpression]): List[BeExpression] = profile.arranged(statements)

  /** `value`, recorded as coming from `origin` in the source. */
  private def located(value: BeExpression, origin: Option[CodeLocation]): ParseStep[BeExpression] =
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

  /** `parsed` built, recorded as coming from the source statement it was read from. */
  private def statement(parsed: NeutralStatement): ParseStep[BeExpression] = parsed match {
    case _: S.ClassDef | _: S.FunctionDef => statementValue(parsed).flatMap(located(_, S.originOf(parsed)))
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
      built <- calls.resolution(TypedUse.Update(operator, first, second),
          BeExpressionUnsupported(s"$name ${operator.symbol}= ${written(second)}", Some(language), _))
        .getOrElse(binary(operator, first, second).flatMap(assigned(name, _)))
    } yield built
    case S.Assign(name, None, value, _) => expression(value).flatMap(assigned(name, _))
    case S.AssignMember(receiver, member, value, _) =>
      val target = s"${describe(receiver)}.$member"

      def ownedBy(owner: BeReference.OfClass) = receiver match {
        case E.Name(name) => owner == BeReference.OfClass(BeEntityName.fromCodeString(name))
        case _ => false
      }

      expression(E.Member(receiver, member)).flatMap {
        // Python gives the subclass an attribute of its own instead of changing the inherited static one.
        case BeMemberAccess(BeClassReference(owner), _) if language == Python && !ownedBy(owner) =>
          expression(value).map(unknownAssignment(target, _, UnsupportedReason.UnknownMember(target)))
        case BeMemberAccess(instance, field) => expression(value).map(BeAssignMember(instance, field, _))
        case BeExpressionUnsupported(access, _, reason: UnsupportedReason.PrivateMember, _) => expression(value).map(unknownAssignment(access, _, reason))
        case _ => expression(value).map(unknownAssignment(target, _, UnsupportedReason.UnknownMember(target)))
      }
    case S.AssignIndex(receiver, index, value, fromEnd, _) => for {
      list <- expression(receiver)
      position <- indexOf(list, receiver, index, fromEnd)
      item <- expression(value)
      built <- positionReported(list.staticInformationExpression.staticType match {
        // Python's `d[k] = v` puts an entry.
        case _: DictType => DictFunctionality.call(BeIntrinsic.DictPut, list, List(position, item))
        case _ => listOperation(list, BeIntrinsic.ListSet, List(position, item), s"${describe(receiver)}[...] = ...")
      })
    } yield built
    // Python's `del d[k]` removes the entry, read like `d.pop(k)` (a missing key is ignored).
    case S.DeleteIndex(receiver, index, origin) => for {
      dict <- expression(receiver)
      key <- expression(index)
      built <- dict.staticInformationExpression.staticType match {
        case _: DictType => ParseStep.pure(DictFunctionality.call(BeIntrinsic.DictRemove, dict, List(key)))
        case _ => located(BeExpressionUnsupported(s"del ${describe(receiver)}[...]", Some(language), UnsupportedReason.DeleteDictEntries), origin)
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
    case S.ForEach(variable, collection, loopBody, origin) => expression(collection).flatMap { iterated =>
      // A loop over a text is one over the list of its characters, in every language.
      val items = if iterated.staticInformationExpression.staticType == BeDataType.String then TextIntrinsics.characters(iterated) else iterated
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
          syntax.forEachHead(variable, describe(collection)), Some(language), UnsupportedReason.IterateCollections), origin)
      }
    }
    case S.Return(value, _) => for {
      values <- ParseStep.traverse(value.toList)(expression)
      result <- ParseStep.inspect(_.result)
      _ <- ParseStep.traverse(values)(returned => result.fold(ParseStep.pure(()))(castReported(returned, _)))
    } yield BeReturn(values.headOption)
    case S.Evaluate(value, _) => expression(value)
    case S.Throw(error, origin) => expression(error).flatMap {
      case thrown if thrown.isInstanceOf[BeExpressionUnsupported] || ErrorFunctionality.kindOf(thrown).nonEmpty => ParseStep.pure(BeThrow(thrown))
      case other => located(BeExpressionUnsupported(written(other), Some(language), UnsupportedReason.ThrownValue), origin).map(BeThrow(_))
    }
    case S.Try(tried, handlers, origin) => for {
      attempted <- body(tried)
      handled <- ParseStep.traverse(handlers)(handler)
      statement <- handled.collectFirst { case Left(unsupported) => located(unsupported, origin) }.getOrElse {
        val built = handled.collect { case Right(handler) => handler }
        ErrorKind.covered(built.flatMap(handler => ErrorKind.named(handler.caught.name))).fold(ParseStep.pure[BeExpression](BeTry(attempted, built))) { (covered, earlier) =>
          def name(kind: ErrorKind) = ErrorNames.nameIn(kind, language).mkString

          val reason = if covered == earlier then UnsupportedReason.RepeatedHandler(name(covered)) else UnsupportedReason.CoveredHandler(name(covered), name(earlier))
          located(BeExpressionUnsupported(syntax.handlerHead(name(covered)), Some(language), reason), origin)
        }
      }
    } yield statement
    case S.Comment(text, _) => ParseStep.pure(BeSingleLineComment(LanguageMap.universalMap(text)))
    case S.Pass => ParseStep.pure(BeExpression.pass)
    case value: S.Unsupported if value.unparsable => located(BeExpressionUnparsable(value.source, value.reason, Some(language)), value.origin)
    case value: S.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason, value.definition.map(definition =>
      BeSourceDefinition(BeEntityName.fromCodeString(definition.identifierGiven),
        if definition.typeToDefine == StructureType.Class then BeSourceDefinitionKind.Class else BeSourceDefinitionKind.Function))), value.origin)
  }

  /** `handler` built, or why the whole statement has no shared form: it catches no shared error, or its variable is another one. */
  private def handler(parsed: S.Handler): ParseStep[Either[BeExpressionUnsupported, BeErrorHandler]] = {
    def unsupported(reason: UnsupportedReason) =
      ParseStep.pure(Left(BeExpressionUnsupported(syntax.handlerHead(SharedOperations.asWritten(language, parsed.caught)), Some(language), reason)))

    ErrorKind.named(BeEntityName.fromCodeString(parsed.caught)).fold(unsupported(UnsupportedReason.UnknownClass(parsed.caught))) { kind =>
      parsed.variable match {
        case None => body(parsed.body).map(built => Right(BeErrorHandler(ErrorFunctionality.reference(kind), None, built)))
        case Some(name) => ParseStep.inspect(_.handledVariable(name, BeDataType.ClassType(kind.className))).flatMap {
          case None => unsupported(UnsupportedReason.HandlerVariableTaken(name))
          case Some((variable, known)) => for {
            _ <- ParseStep.update(_ => known)
            built <- body(parsed.body)
            _ <- ParseStep.update(_.withoutHandled(name))
          } yield Right(BeErrorHandler(ErrorFunctionality.reference(kind), Some(variable), built))
        }
      }
    }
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

  private def assignedTo(variable: BeDefineVariable, built: BeExpression): ParseStep[BeExpression] = ParseStep.inspect(_.hierarchy).flatMap { hierarchy =>
    if variable.variableType != BeDataType.AnyType && inferredType(built) != BeDataType.AnyType &&
      !(Set(BeDataType.Int, BeDataType.Numeric)(variable.variableType) && Set(BeDataType.Int, BeDataType.Numeric)(inferredType(built))) &&
      !hierarchy.fits(inferredType(built), variable.variableType) then
      ParseStep.pure(BeAssignVariable(variable, BeExpressionUnsupported(written(built), Some(language), UnsupportedReason.VariableTypeChanged)))
    else takenAs(built, variable.variableType).map(BeAssignVariable(variable, _))
  }

  /** Parameters and locals live in the function's own scope; its signature is known to its body for recursion. */
  private def buildFunction(definition: S.FunctionDef): ParseStep[BeNamedFunction] = for {
    outer <- ParseStep.inspect(_.result)
    _ <- ParseStep.update(_.pushScope.copy(result = result(definition.returnType).map(_.variableType)))
    parameters <- ParseStep.traverse(definition.parameters)(defineParameter)
    signature = BeFunctionSignature.function(BeEntityName.fromCodeString(definition.name), parameters, result(definition.returnType))
    _ <- ParseStep.update(_.declareFunction(definition.name, signature))
    built <- body(definition.body).map(signature.defined)
    _ <- ParseStep.update(_.popScope.copy(result = outer).registerFunction(definition.name, signature)
      .withSources(sources => definition.origin.fold(sources)(sources.function(_, built))))
  } yield built

  /** A function's result; `None`/`void` and a missing hint both mean that it returns nothing. */
  private def result(returnType: Option[NeutralType]): Option[BeDefineVariable] =
    returnType.filterNot(_ == NeutralType.Unit).map(typeHint => BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), dataType(typeHint)))

  // Classes: signatures are bound before bodies; definitions never contain a receiver parameter.
  // Field values and method bodies are read in child contexts, so their names stay local to them.

  /** The name of the class member `written` in the source. */
  private def memberName(written: String): BeEntityName = BeEntityName.fromCodeString(syntax.plainMemberName(written))

  private def methodSignature(owner: BeReference.OfClass, method: S.FunctionDef): BeFunctionSignature = {
    val name = memberName(method.name)
    BeFunctionSignature(
      method.kind match {
        case NeutralFunctionKind.StaticMethod => BeFunctionKind.StaticMethod(owner, name)
        case NeutralFunctionKind.Constructor => BeFunctionKind.Constructor(owner)
        case _ => BeFunctionKind.Method(owner, name)
      },
      method.parameters.map(parameter => BeDefineVariable(BeEntityName.fromCodeString(parameter.name), declaredType(parameter.typeHint))).toList,
      result(method.returnType),
      visibility = method.visibility)
  }

  /** `method` before its code is read. */
  private def declaredMethod(owner: BeReference.OfClass, method: S.FunctionDef): BeNamedFunction = {
    val signature = methodSignature(owner, method)
    if method.isAbstract then signature.withoutBody else signature.defined()
  }

  private def withParameters(context: ParseContext, parameters: Seq[NeutralParameter]): ParseContext =
    ParseStep.traverse(parameters)(defineParameter).run(context)._2

  /** The fields of a class, and the sources recorded while reading their initial values. */
  private def fields(definition: S.ClassDef, context: ParseContext): (List[BeDefineAttribute], ParsedSources) = {
    val owner = BeReference.OfClass(BeEntityName.fromCodeString(definition.name))
    val (read, sources) = definition.fields.filterNot(_.isStatic).foldLeft((Vector.empty[BeDefineAttribute], context.sources)) { case ((done, sources), field) =>
      val fieldContext = withParameters(context.child(Some(BeDefineClass(owner.name))).withSources(_ => sources), field.assigned.toSeq.flatMap(_._2))
      val source = field.initial.orElse(field.assigned.map(_._1))
      lazy val value = source.map(expression(_).run(fieldContext))
      val constructed = source.collect {
        case E.Call(Seq(name), _) => name
        case E.Construct(name, _) => name
      }.flatMap(context.lookupClass).map(owner => BeDataType.ClassType(owner.name))
      val fieldType = field.typeHint.map(dataType).orElse(constructed).orElse(value.flatMap(run => startingType(run._1))).getOrElse(BeDataType.AnyType)
      val initial = Option.when(field.initial.nonEmpty)(value).flatten
      val reported = typeReported(definition.name, field, fieldType, done.exists(_.signature.name.universalInterpretation() ==
        memberName(field.name).universalInterpretation()), sources)
      (done :+ BeDefineAttribute(BeAttributeSignature(owner, memberName(field.name), fieldType, field.visibility), initial.map(_._1)),
        initial.fold(reported)((built, after) => fieldSource(field, built, after.sources)))
    }
    (read.distinctBy(_.signature.reference).toList.sortBy(_.signature.name.universalInterpretation()), sources)
  }

  /** The type an attribute that starts as `value` takes from it; none from `None`. */
  private def startingType(value: BeExpression): Option[BeDataType] = Some(inferredType(value)).filter(_ != BeDataType.Unit)

  /** Static attributes in source order: each initializer runs once, in order, and may read the ones before it and call
    * the class's methods, which the class (registered with those) offers as `Owner.name`.
    */
  private def staticFields(definition: S.ClassDef, context: ParseContext, sources: ParsedSources): (List[BeDefineAttribute], ParsedSources) = {
    val owner = {
      val named = BeDefineClass(BeEntityName.fromCodeString(definition.name), superclass(definition))
      named.withFunctions(definition.methods.map(declaredMethod(named.reference, _)))
    }
    val (read, after) = definition.fields.filter(_.isStatic).foldLeft((Vector.empty[BeDefineAttribute], sources)) { case ((done, sources), field) =>
      val fieldContext = context.child(Some(owner)).registerClass(definition.name, owner.copy(staticAttributes = done.toList)).withSources(_ => sources)
      val value = field.initial.map(expression(_).run(fieldContext))
      val fieldType = field.typeHint.map(dataType).orElse(value.flatMap(run => startingType(run._1))).getOrElse(BeDataType.AnyType)
      val reported = typeReported(definition.name, field, fieldType, seen = false, sources)
      (done :+ BeDefineAttribute(BeAttributeSignature(owner.reference, memberName(field.name), fieldType, field.visibility), value.map(_._1)),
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

  private def superclass(definition: S.ClassDef): Option[BeReference.OfClass] =
    definition.superclass.map(name => BeReference.OfClass(BeEntityName.fromCodeString(name)))

  private def classSignatures(definition: S.ClassDef, context: ParseContext): (BeDefineClass, ParsedSources) = {
    val (attributes, instanceSources) = fields(definition, context)
    val (statics, sources) = staticFields(definition, context, instanceSources)
    val owner = BeDefineClass(BeEntityName.fromCodeString(definition.name), superclass(definition), attributes, staticAttributes = statics,
      visibility = definition.visibility)
    (owner.withFunctions(definition.methods.map(declaredMethod(owner.reference, _))), sources)
  }

  /** Method bodies are read in child contexts; the sources they record are passed on to the next method and back. */
  private def buildClass(definition: S.ClassDef): ParseStep[BeDefineClass] = ParseStep { context =>
    val (signatures, fieldSources) = classSignatures(definition, context)
    val classContext = context.child().registerClass(definition.name, signatures)
    val (methods, sources) = definition.methods.foldLeft((Vector.empty[BeNamedFunction], fieldSources)) { case ((done, sources), method) =>
      val signature = methodSignature(signatures.reference, method)
      val methodContext = withParameters(classContext.child(Some(signatures), hasInstance = !signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]).withSources(_ => sources)
        .copy(result = result(method.returnType).map(_.variableType)), method.parameters)
      val (built, after) = if method.isAbstract then signature.withoutBody -> methodContext
      else {
        val (code, after) = body(method.body).run(methodContext)
        signature.defined(code) -> after
      }
      val recorded = method.origin.fold(after.sources)(after.sources.function(_, built))
      val marked = Option.when(!method.marksOverriding && context.hierarchy.overrides(signatures, signature))(
        forms.overriding(definition.name, method.name)).flatten
      (done :+ built, method.origin.zip(marked).fold(recorded)((span, pattern) => recorded.appliedAt(pattern, span)))
    }
    val built = signatures.withFunctions(methods)
    val notAbstract = Option.when(definition.abstraction == S.Abstraction.Declared && context.hierarchy.openMethods(built).isEmpty)(
      forms.abstractWithoutMethods(definition.name)).flatten
    val reported = definition.origin.toSeq.flatMap(span => (ParsedProgramBuilder.classNameWritten(language, definition.name) ++ notAbstract).map(_ -> span))
      .foldLeft(sources) { case (sources, (pattern, span)) => sources.appliedAt(pattern, span) }
    (built, context.registerClass(definition.name, built).withSources(_ => reported))
  }

  // Expressions

  private def arguments(parsed: Seq[NeutralExpression]): ParseStep[List[BeExpression]] = ParseStep.traverse(parsed)(expression)

  /** A table of `element`s, or of what its value is. Every language computes the number of rows once. */
  private def table(made: E.ListTable, element: Option[BeDataType]): ParseStep[BeExpression] =
    arguments(Seq(made.rows, made.columns, made.value)).map { parts =>
      if parts.tail.forall(ListFunctionality.recomputable) then
        ListFunctionality.table(parts.head, parts(1), parts(2), element.getOrElse(ListFunctionality.commonType(parts.drop(2))))
      else BeExpressionUnsupported(parts.map(written).mkString("[", "][", "]"), Some(language), UnsupportedReason.TableParts)
    }

  /** `parsed` where a value of `expected` type is wanted: a new list takes its item type from there, and so do lists in it. */
  private def typedExpression(parsed: NeutralExpression, expected: BeDataType): ParseStep[BeExpression] = (parsed, expected) match {
    case (list: E.ListOf, ListType(element)) if list.element.isEmpty =>
      ParseStep.traverse(list.items)(typedExpression(_, element)).map(ListFunctionality.of(_, element))
    case (list: E.ListFilled, ListType(element)) if list.element.isEmpty => for {
      length <- expression(list.length)
      value <- expression(list.value)
    } yield ListFunctionality.filled(length, value, element)
    case (made: E.ListTable, ListType(ListType(element))) if made.element.isEmpty => table(made, Some(element))
    case (set: E.SetOf, SetType(element)) if set.element.isEmpty => arguments(set.items).map(SetFunctionality.of(_, element))
    case (dict: E.DictOf, DictType(key, value)) if dict.types.isEmpty => entries(dict.entries).map(DictFunctionality.of(_, key, value))
    case _ => expression(parsed).flatMap(takenAs(_, expected))
  }

  /** Calls and member reads, bound to their definitions. */
  private val calls = CallBinding(profile, expression, describe, written, coerced)

  /** `pattern` applied to the statement being built, which locates it ([[ParsedSources.applying]]). */
  private def applying(pattern: PatternInfo): ParseStep[Unit] = ParseStep.update(_.withSources(_.applying(pattern)))

  /** The forms the language's writer writes otherwise, which binding reports. */
  private val forms = profile.writtenForms

  /** `sources` with the constructor of the class `supported`, if [[Inheritance.read]] `completed` it, reported as written so. */
  private[binding] def superCallReported(supported: NeutralStatement, completed: Map[String, Inheritance.CompletedConstructor], sources: ParsedSources): ParsedSources =
    supported match {
      case owner: S.ClassDef => completed.get(owner.name).flatMap(added => forms.superConstructorCalled(added.runs).map(_ -> added.constructor))
        .fold(sources)((pattern, location) => sources.appliedAt(pattern, location))
      case _ => sources
    }

  /** `sources` with what [[ParsedTypeInference]] typed in the top-level statement `read` (as `typed`) reported as written
    * with the types the source leaves out: functions' parameters and results ([[WrittenForms.signatureTyped]]),
    * variables at their first assignment ([[WrittenForms.variableTyped]]) and attributes ([[WrittenForms.attributeTyped]]).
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
      case attempt: S.Try => attempt.body +: attempt.handlers.map(_.body)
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
    val attributes = (read, typed) match {
      case (source: S.ClassDef, inferred: S.ClassDef) => source.fields.zip(inferred.fields).distinctBy(_._1.name).foldLeft(signatures) {
        case (sources, (S.Field(name, None, _, _, isStatic, _, Some(span)), S.Field(_, Some(hint), _, _, _, _, _))) =>
          forms.attributeTyped(source.name, name, dataType(hint), isStatic).fold(sources)(sources.appliedAt(_, span))
        case (sources, _) => sources
      }
      case _ => signatures
    }
    variables(attributes, read -> typed)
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
        ParseStep.pure(BeFunctionCall(CoreLibrary.builtinFunctionsByName("float"), List(value)))
    } else ParseStep.pure(value)

  /** A call of the operator `function` with `values`: a power's operands are decimals ([[coerced]]). */
  private def operatorCall(function: BeFunctionSignature, operator: NeutralOperator, values: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.traverse(function.inputs.zip(values))((parameter, argument) =>
        (if operator == NeutralOperator.Power then coerced(argument, parameter.variableType) else ParseStep.pure(argument)).map(parameter -> _))
      .map(arguments => BeFunctionCall(function, arguments.toMap))

  /** The item type of a new collection of `items`: the one they share, objects of several classes their nearest common one. */
  private def commonType(items: Seq[BeExpression]): ParseStep[BeDataType] = ListFunctionality.commonType(items) match {
    case BeDataType.AnyType => ParseStep.inspect(_.hierarchy.commonClass(items.map(_.staticInformationExpression.staticType)).getOrElse(BeDataType.AnyType))
    case shared => ParseStep.pure(shared)
  }

  private def entries(parsed: Seq[(NeutralExpression, NeutralExpression)]): ParseStep[List[(BeExpression, BeExpression)]] =
    ParseStep.traverse(parsed)((key, value) => for {
      builtKey <- expression(key)
      builtValue <- expression(value)
    } yield (builtKey, builtValue))

  /** `intrinsic` on a value that is a list, or the unsupported `source` when it is not known to be one. */
  private def listOperation(list: BeExpression, intrinsic: BeIntrinsic, arguments: List[BeExpression], source: String,
      reason: UnsupportedReason = UnsupportedReason.IndexLists): BeExpression =
    list.staticInformationExpression.staticType match {
      case _: ListType => ListFunctionality.call(intrinsic, list, arguments)
      case _ => BeExpressionUnsupported(source, Some(language), reason)
    }

  /** The position or key `index` of `receiver` (built as `collection`): with `fromEnd` (Python), a negative whole-number
    * literal index of a list counts from its end, `xs[-1]` is `xs[len(xs) - 1]`, which it reports, unless the receiver would
    * have to be computed twice. Other positions stay as written and count from the end in the shared tree too; the writers of other
    * languages report them ([[it.evadid.vm.conversion.writing.PositionsFromEnd]]). A dictionary's key stays as it is.
    */
  private def indexOf(collection: BeExpression, receiver: NeutralExpression, index: NeutralExpression, fromEnd: Boolean): ParseStep[BeExpression] =
    (collection.staticInformationExpression.staticType, E.wholeNumber(index)) match {
      case (_: ListType | BeDataType.String, Some(position)) if fromEnd && position < 0 && repeatable(receiver) =>
        applying(ListIntrinsics.writtenWithLength(position)).flatMap(_ => expression(ListIntrinsics.beforeEnd(receiver, -position)))
      case _ => expression(index)
    }

  private def repeatable(value: NeutralExpression): Boolean = value match {
    case _: E.Name | E.Self => true
    case E.Member(inner, _) => repeatable(inner)
    case _ => false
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
      case _ => BeExpressionUnsupported(source, Some(language), UnsupportedReason.ContainsCollections)
    }

  /** A new collection of `source`'s items or entries: a list or set of a list's or set's items (a dictionary's keys), a
    * list of a text's characters, a dictionary of a dictionary's entries.
    */
  private def copied(operation: NeutralCollectionOperation, source: BeExpression, receiver: NeutralExpression): BeExpression = {
    val target = operation.toString.stripPrefix("To").toLowerCase

    def unsupported(reason: UnsupportedReason) = BeExpressionUnsupported(s"$target(${written(source)})", Some(language), reason)

    (operation, source.staticInformationExpression.staticType) match {
      case (NeutralCollectionOperation.ToList, _: DictType) => DictFunctionality.call(BeIntrinsic.DictKeys, source, Nil)
      case (NeutralCollectionOperation.ToList, _: ListType | _: SetType) => ListFunctionality.from(source)
      case (NeutralCollectionOperation.ToList, BeDataType.String) => TextIntrinsics.characters(source)
      case (NeutralCollectionOperation.ToSet, _: DictType) => SetFunctionality.from(DictFunctionality.call(BeIntrinsic.DictKeys, source, Nil))
      case (NeutralCollectionOperation.ToSet, _: ListType | _: SetType) => SetFunctionality.from(source)
      case (NeutralCollectionOperation.ToDict, _: DictType) => DictFunctionality.from(source)
      case (NeutralCollectionOperation.ToDict, _) => unsupported(UnsupportedReason.CopiedDict)
      case _ => unsupported(UnsupportedReason.CopiedCollection(target))
    }
  }

  private def expression(parsed: NeutralExpression): ParseStep[BeExpression] = built(parsed).flatMap(positionReported)

  /** `value`, a negative position it takes reported where the language means another ([[ReadLanguageProfile.positionFromEnd]]). */
  private def positionReported(value: BeExpression): ParseStep[BeExpression] = value match {
    case call: BeFunctionCall if call.positionFromEnd => profile.positionFromEnd.fold(ParseStep.pure(value))(differing(_).map(_ => value))
    case _ => ParseStep.pure(value)
  }

  /** `difference` found in the statement being built, which locates it ([[ParsedSources.differing]]). */
  private def differing(difference: BehaviorDifference): ParseStep[Unit] = ParseStep.update(_.withSources(_.differing(difference)))

  private def built(parsed: NeutralExpression): ParseStep[BeExpression] = parsed match {
    case E.SetOf(items, element) => arguments(items).flatMap(built =>
      commonType(built).map(common => SetFunctionality.of(built, element.map(dataType).getOrElse(common))))
    case E.DictOf(pairs, Some((key, value))) => entries(pairs).map(DictFunctionality.of(_, dataType(key), dataType(value)))
    case E.DictOf(pairs, None) => for {
      built <- entries(pairs)
      key <- commonType(built.map(_._1))
      value <- commonType(built.map(_._2))
    } yield DictFunctionality.of(built, key, value)
    case E.CollectionOperation(NeutralCollectionOperation.Contains, receiver, Seq(value)) => for {
      collection <- expression(receiver)
      item <- expression(value)
    } yield contains(collection, item, s"... in ${describe(receiver)}")
    case E.CollectionOperation(operation@(NeutralCollectionOperation.ToList | NeutralCollectionOperation.ToSet |
                                          NeutralCollectionOperation.ToDict), receiver, Seq()) => expression(receiver).map(copied(operation, _, receiver))
    case E.CollectionOperation(operation, _, values) =>
      ParseStep.pure(BeExpressionUnsupported(s"$operation", Some(language), UnsupportedReason.OperationValues(operation.toString, values.size)))
    case E.ListOf(items, Some(element)) => typedExpression(E.ListOf(items), ListType(dataType(element)))
    case E.ListOf(items, None) => arguments(items).flatMap(built => commonType(built).map(ListFunctionality.of(built, _)))
    case E.ListFilled(length, value, element) => for {
      size <- expression(length)
      item <- expression(value)
    } yield ListFunctionality.filled(size, item, element.map(dataType).getOrElse(ListFunctionality.commonType(List(item))))
    case made: E.ListTable => table(made, made.element.map(dataType))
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
    case E.Literal(raw) => ParseStep.pure(BeUseValue(BeDataValueLiteral(raw), None))
    case E.NoneValue => ParseStep.pure(BeUseValue(BeDataValueUnit(), None))
    // The start of a variable whose type is not known: Snap's `0`.
    case E.TypeDefault => expression(E.Literal(TypeEvidence.defaultLiteral(BeDataType.AnyType)))
    case E.Self => ParseStep.inspect(_.instanceClass.map(owner => BeCurrentInstance(owner.reference))
      .getOrElse(BeExpressionUnsupported(syntax.selfKeyword, Some(language), UnsupportedReason.SelfOutsideClass)))
    case E.Super => ParseStep.inspect(_.instanceClass.flatMap(_.superclass).map(BeSuperInstance(_))
      .getOrElse(BeExpressionUnsupported("super", Some(language), UnsupportedReason.Construct("super"))))
    case E.Name(name) =>
      ParseStep(_.assignVariable(name, BeDataType.AnyType)).map(variable => BeUseValue(BeUseValueReference(variable), Some(variable)))
    case E.Unary(NeutralOperator.Not, call: (E.Call | E.MethodCall)) => expression(call).flatMap(value =>
      EmptyCheck.negated(value).fold(unary(NeutralOperator.Not, value))(ParseStep.pure))
    case E.Unary(operator, operand) => expression(operand).flatMap(unary(operator, _))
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
    // Java arrays count their items with `length`.
    case E.Member(receiver, name) if SharedOperations.isAttribute(language, name) => expression(receiver).flatMap(value =>
      SharedOperations.attributesOf(language, value.staticInformationExpression.staticType).collectFirst { case (`name`, length) => length }
        .fold(calls.memberAccess(receiver, name))(length => ParseStep.pure(BeFunctionCall.on(value, length, Nil))))
    case E.Member(receiver, name) => calls.memberAccess(receiver, name)
    case E.Construct(className, values) => arguments(values).flatMap(calls.construct(className, _))
    case E.ConstructSuper(values) => arguments(values).flatMap(calls.constructSuper)
    case E.ListOperation(NeutralListOperation.Slice, receiver, Seq(start, end), written, fromEnd) => for {
      list <- expression(receiver)
      from <- indexOf(list, receiver, start, fromEnd)
      to <- indexOf(list, receiver, end, fromEnd)
      source = written.fold(s"${describe(receiver)}[...:...]")(_._1)
      built <- (list.staticInformationExpression.staticType match {
        case _: ListType | BeDataType.String if fromEnd && Seq(from, to).exists(BeUseValue.startsNegative) => BeExpressionUnsupported(source, Some(language), UnsupportedReason.SliceFromEnd)
        case BeDataType.String => TextIntrinsics.call(BeIntrinsic.TextSlice, list, List(from, to))
        case _ => listOperation(list, BeIntrinsic.ListSlice, List(from, to), source,
          UnsupportedReason.SliceLists)
      }) match {
        case unsupported: BeExpressionUnsupported => located(unsupported, written.map(_._2))
        case call => ParseStep.pure(call)
      }
    } yield built
    case E.ListOperation(operation, receiver, values, _, _) => for {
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
    case E.Differing(value, difference) => differing(difference).flatMap(_ => expression(value))
    case value: E.Unsupported => located(BeExpressionUnsupported(value.source, Some(language), value.reason), value.origin)
  }

  /** `operator` of one value. */
  private def unary(operator: NeutralOperator, value: BeExpression): ParseStep[BeExpression] = for {
    function <- ParseStep(_.resolveOperator(operator.symbol, 1, List(value)))
    argument <- coerced(value, function.inputs.head.variableType)
  } yield BeFunctionCall(function, List(argument))

  /** The operands a division divides, where the source spells them otherwise for the language's sake, reporting a
    * division written otherwise ([[WrittenForms.division]]); other operands as they are.
    */
  private def wholeDivision(operator: NeutralOperator, first: BeExpression, second: BeExpression): ParseStep[(BeExpression, BeExpression)] =
    (if operator == NeutralOperator.Divide then forms.division(first, second) else None) match {
      case Some((dividend, divisor, otherwise)) => applyingAny(otherwise).map(_ => dividend -> divisor)
      case None => ParseStep.pure(first -> second)
    }

  /** `operator` of two values that are no collections, or as their types resolve it ([[TypedUse.Operator]]: set
    * algebra; values of unknown type keep the operator's ordinary meaning). Other collections (list concatenation `xs + ys`) have no shared form.
    */
  private def binary(operator: NeutralOperator, first: BeExpression, second: BeExpression): ParseStep[BeExpression] = {
    def unsupported(reason: UnsupportedReason) = BeExpressionUnsupported(s"${written(first)} ${operator.symbol} ${written(second)}", Some(language), reason)

    // Joining a collection's text to text (Java's `"items: " + xs`) stays the text `+`.
    val joinsText = operator == NeutralOperator.Plus && Seq(first, second).exists(_.staticInformationExpression.staticType == BeDataType.String)
    calls.resolution(TypedUse.Operator(operator, first, second), unsupported).getOrElse(
      if !joinsText && Seq(first, second).exists(value => CallBinding.isCollection(value.staticInformationExpression.staticType)) then
        ParseStep.pure(unsupported(UnsupportedReason.CollectionOperator(operator.symbol)))
      else ParseStep(_.resolveOperator(operator.symbol, 2, List(first, second))).flatMap(operatorCall(_, operator, List(first, second))))
  }

  /** An assignment to an attribute nothing defines (`Config.limit = 3`) or that is private there keeps its source, like a read of one;
    * [[it.evadid.vm.conversion.dependencies.UnknownDependencies]] collects its target.
    */
  private def unknownAssignment(target: String, value: BeExpression, reason: UnsupportedReason): BeExpressionUnsupported =
    BeExpressionUnsupported(s"$target = ${written(value)}${syntax.statementEnd}", Some(language), reason)

  private def describe(parsed: NeutralExpression): String = parsed match {
    case E.Name(name) => name
    case E.Literal(raw) => raw
    case E.Self => syntax.selfKeyword
    case E.Super => "super"
    case E.Member(receiver, name) => s"${describe(receiver)}.$name"
    case E.Unsupported(source, _, _) => source
    case other => other.toString
  }

  /** A built value as the source language writes it, for the source an unsupported form keeps. */
  private def written(value: BeExpression): String =
    syntax.fragment(value, English).trim.stripSuffix(syntax.statementEnd)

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
      sourceFunctions: Map[CodeLocation, BeNamedFunction], sourceOrigins: Map[SourceIdentity[BeExpression], CodeLocation],
      missingLibraries: Set[BeDependency], undefinedFunctions: Vector[String]) {
    /** The program the statements start, with what binding recorded. */
    def bound: Bound = Bound(BeStartProgram(expression), sourceOrigins, sourceFunctions, missingLibraries, undefinedFunctions,
      context.sources.applied.map((pattern, span) => pattern -> Some(span)) ++ context.sources.pending.map(_ -> None),
      context.sources.differences.map((difference, span) => difference -> Some(span)) ++ context.sources.pendingDifferences.map(_ -> None))
  }

  /** What binding gives the pipeline: the program, where its bound parts come from, which function each source function
    * became, the libraries it calls without depending on them and the functions it calls that nothing defines.
    */
  final case class Bound(program: BeStartProgram, sourceOrigins: Map[SourceIdentity[BeExpression], CodeLocation],
      sourceFunctions: Map[CodeLocation, BeNamedFunction], missingLibraries: Set[BeDependency], undefinedFunctions: Vector[String],
      applied: Vector[(PatternInfo, Option[CodeLocation])], differences: Vector[(BehaviorDifference, Option[CodeLocation])]) {
    /** The reports of the patterns binding applied ([[patterns]]), at the statements they changed (unlocated where it knows none). */
    def patternReports: Vector[Diagnostic] = applied.map((pattern, span) =>
      span.fold(AppliedPattern.unlocated(pattern, pattern.description))(at => AppliedPattern.diagnostic(pattern, at)))

    /** The reports of the behavior differences binding found, at their statements (unlocated where it knows none). */
    def differenceReports: Vector[Diagnostic] = differences.map((difference, span) =>
      BehaviorDifference.diagnostic(difference, span))
  }

  /** The patterns binding a part of a read language reports: everywhere [[decimalLiteral]], [[sameTypeConversion]] and
    * what inheriting adds ([[Inheritance]]),
    * and the forms the language's writer writes otherwise ([[ReadLanguageProfile.writtenForms]]); none of its own for a
    * language binding does not read.
    */
  def patterns(profile: Option[ReadLanguageProfile]): Vector[PatternInfo] = Vector(decimalLiteral, sameTypeConversion, classNameCapitalized) ++
    profile.toVector.flatMap(_.writtenForms.patterns)

  /** Relevant: written back, a class `math` reads `class Math`, its uses too. Java and Python write a class's name in
    * upper camel case ([[BeDataType.ClassType]]); binding reports a class written otherwise ([[classNameWritten]]).
    */
  val classNameCapitalized: PatternInfo = PatternInfo("class-name-capitalized", relevant = true)

  /** [[classNameCapitalized]] with the class's names, if the writers write the class `name`, read from `language`,
    * with other capitals (`math` as `Math`); a name a language keeps apart (`Math_`, [[it.evadid.vm.naming.SourceNames]])
    * is written as it is. The message names the class as the program wrote it ([[SharedOperations.asWritten]]).
    */
  def classNameWritten(language: ProgrammingLanguage, name: String): Option[PatternInfo] = {
    val written = BeDataType.ClassType(BeEntityName.fromCodeString(name)).capitalized
    val keptApart = Seq(Java, Python).exists(target => SourceNames.identifier(written, target) == name)
    Option.when(written != name && !keptApart)(classNameCapitalized.copy(description =
      Messages("ClassNameWritten", Messages.code(SharedOperations.asWritten(language, name)), Messages.code(written))))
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
    val read = Inheritance.read(parts.flatMap(_._2.statements))
    val inferred = Inheritance.typesChecked(ParsedTypeInference.infer(NeutralProgram(read.statements)).statements)
    val bounds = parts.map(_._2.statements.size).scanLeft(0)(_ + _)
    val bound = parts.map(_._1).zip(bounds.zip(bounds.tail).map((from, to) => inferred.slice(from, to)))
    val classes = bound.flatMap((builder, statements) => statements.collect { case definition: S.ClassDef => builder -> definition })
    val named = classes.foldLeft(ParseContext.initial(CurrentlyKnownStructures.fromKnown(SymbolTable.knownStructures(dependencies)), dependencies, readsSnap = readsSnap)) {
      case (context, (builder, definition)) => context.registerClass(definition.name, BeDefineClass(BeEntityName.fromCodeString(definition.name), builder.superclass(definition)))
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
    val sources = read.statements.zip(inferred).zip(bounds.zip(bounds.tail).zip(parts.map(_._1))
        .flatMap { case ((from, to), builder) => Seq.fill(to - from)(builder) })
      .foldLeft(reserved.sources) { case (sources, ((source, typed), builder)) =>
        builder.superCallReported(typed, read.completed, builder.typesReported(source, typed, sources))
      }
    val (blocks, context) = ParseStep.traverse(bound.toList)((builder, statements) =>
      builder.block(statements).map(block => block -> builder.arranged(block))).run(reserved.withSources(_ => sources))
    // A definition a language's arrangement leaves out (Python's empty entry function) is no source function.
    val left = blocks.flatMap((block, kept) => if block.size == kept.size then Nil else block.filterNot(statement => kept.exists(_ eq statement)))
    Result(BeSequence.optionalBody(blocks.flatMap(_._2)), context, context.sources.functions.filterNot((_, definition) => left.exists(_ eq definition)),
      context.sources.origins, context.sources.missingLibraries, context.sources.undefinedFunctions)
  }
}
