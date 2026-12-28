package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.SourceSyntax
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method, StaticMethod}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.{BeCallTarget, BeClassReference, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.binding.SymbolTable.ParseContext
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, DictIntrinsics, IntrinsicTheme, ListIntrinsics, SetIntrinsics, TextIntrinsics}
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.types.BeDataType.{DictType, ListType, SetType}
import it.evadid.vm.naming.BeEntityName

/** How [[ParsedProgramBuilder]] binds calls and member reads to definitions. The receiver decides: a name that is a
  * class (and no variable) is the class itself; any other receiver's static type picks a text's or collection's
  * intrinsic or its class's method; a call without receiver binds to the program's functions, then to the libraries
  * the program depends on ([[SymbolTable.ParseContext.resolveFunction]]). The builder lends how it builds receivers
  * (`expression`), writes source back (`describe`, `written`), widens whole numbers (`coerced`) and operates on lists
  * (`listOperation`).
  */
private[binding] final class CallBinding(language: ProgrammingLanguage, syntax: SourceSyntax,
    expression: NeutralExpression => ParseStep[BeExpression], describe: NeutralExpression => String, written: BeExpression => String,
    coerced: (BeExpression, BeDataType) => ParseStep[BeExpression],
    listOperation: (BeExpression, BeIntrinsic, List[BeExpression], String) => BeExpression) {
  /** `receiver.name`: an object's attribute, or a static attribute when `receiver` names a class (and no variable).
    * Editors' completion resolves receivers over the declarations as written instead
    * ([[it.evadid.vm.conversion.views.MemberCompletion]]): the code being written there does not bind.
    */
  def memberAccess(receiver: NeutralExpression, name: String): ParseStep[BeExpression] = for {
    instance <- receiver match {
      case E.Name(owner) => ParseStep.inspect(context => Option.when(context.lookupVariable(owner).isEmpty)(context.lookupClass(owner)).flatten)
        .flatMap(_.fold(expression(receiver))(owner => ParseStep.pure(BeClassReference(owner.name))))
      case _ => expression(receiver)
    }
    access <- instance match {
      // A member of a value without a shared form is part of it.
      case unsupported: BeExpressionUnsupported => ParseStep.pure(unsupported.copy(originalSource = s"${unsupported.originalSource}.$name"))
      case _ => memberOf(instance, receiver, name)
    }
  } yield access

  private def memberOf(instance: BeExpression, receiver: NeutralExpression, name: String): ParseStep[BeExpression] =
    ParseStep.inspect(_.classForType(instance.staticInformationExpression.staticType).flatMap { owner =>
      val members = instance match {
        case _: BeClassReference => owner.staticAttributes
        case _ => owner.attributes
      }
      members.find(_.name.universalInterpretation() == BeEntityName.fromCodeString(name).universalInterpretation())
        .map(member => BeMemberAccess(instance, member))
    }.getOrElse(BeExpressionUnsupported(s"${describe(receiver)}.$name", Some(language), UnsupportedReason.UnknownAttribute)))

  /** `target` called with `arguments`, or the call `name(arguments)` as an unsupported part when their number does not fit. */
  private def bind(name: String, target: BeCallTarget, arguments: List[BeExpression]): ParseStep[BeExpression] =
    if arguments.size != target.definition.inputs.size then
      ParseStep.pure(unbound(name, arguments, UnsupportedReason.ArgumentCount(name, target.definition.inputs.size, arguments.size)))
    else passed(target.definition, arguments).map(BeFunctionCall(target, _))

  /** `arguments` as `definition`'s inputs: a program's own function's take its parameters' types ([[coerced]]). */
  private def passed(definition: BeDefineFunction, arguments: List[BeExpression]): ParseStep[Map[BeDefineVariable, BeExpression]] =
    ParseStep.traverse(definition.inputs.zip(arguments))((parameter, argument) =>
      (if definition.intrinsic.nonEmpty then ParseStep.pure(argument) else coerced(argument, parameter.variableType)).map(parameter -> _)).map(_.toMap)

  /** A call the binder cannot bind, kept as written: `callee(arguments)`. */
  private def unbound(callee: String, arguments: Seq[BeExpression], reason: UnsupportedReason): BeExpressionUnsupported =
    BeExpressionUnsupported(s"$callee(${arguments.map(written).mkString(", ")})", Some(language), reason)

  private def noMethod(owner: BeDefineClass, sourceName: String): UnsupportedReason =
    UnsupportedReason.NoMethod(owner.name.spelling(), sourceName)

  private def constructor(owner: BeDefineClass): BeDefineFunction =
    owner.methods.find(_.functionTypeInfo.funcType == Constructor).getOrElse(
      BeDefineFunction(Nil, None, BeExpression.pass, BeFunctionTypeInfo(Some(owner.copy(methods = Nil)), None, Constructor)))

  /** The method `sourceName` of `owner`: of its overloads, the one of `arity` parameters, else the first, which a call
    * with that many arguments cannot bind to ([[bind]]).
    */
  private def findMethod(owner: BeDefineClass, sourceName: String, arity: Int): Option[BeDefineFunction] = {
    val overloads = owner.methods.filter(_.universalName ==
      BeEntityName.fromCodeString(sourceName).universalInterpretation())
    overloads.find(_.inputs.size == arity).orElse(overloads.headOption)
  }

  /** `path(arguments)`, a call written by name: a class's constructor (`Player(…)`), a class's static method
    * (`Main.forward(…)`), a method of an object a variable or the current object holds (`team.add(…)`), or else a
    * function ([[moduleFunction]]).
    */
  def call(path: Seq[String], arguments: List[BeExpression]): ParseStep[BeExpression] = ParseStep.context.flatMap { context =>
    val name = path.mkString(".")

    def isVariable(source: String) = context.lookupVariable(source).nonEmpty

    context.lookupClass(name).filter(_ => !isVariable(name)) match {
      case Some(owner) => bind(name, BeCallTarget.Constructor(constructor(owner)), arguments)
      case None if path.size > 1 =>
        val receiverSource = path.init.mkString(".")
        val methodName = path.last
        context.lookupClass(receiverSource).filter(_ => !isVariable(receiverSource)) match {
          case Some(owner) => findMethod(owner, methodName, arguments.size) match {
            case None => ParseStep.pure(unbound(name, arguments, noMethod(owner, methodName)))
            case Some(method) if method.functionTypeInfo.funcType != StaticMethod =>
              ParseStep.pure(unbound(name, arguments, UnsupportedReason.InstanceMethodNeedsObject(name)))
            case Some(method) => bind(name, BeCallTarget.StaticMethod(method), arguments)
          }
          case None if isSelf(path.head) ||
            context.lookupVariable(path.head).exists(variable =>
              variable.variableType == BeDataType.String || context.classForType(variable.variableType).nonEmpty || CallBinding.isCollection(variable.variableType)) =>
            val receiverPath = path.init
            val receiver = receiverPath.tail.foldLeft[NeutralExpression](
              if isSelf(receiverPath.head) then E.Self else E.Name(receiverPath.head))(E.Member(_, _))
            expression(receiver).flatMap(instance => pythonRemoval(instance, receiver, methodName, arguments)
              .getOrElse(instanceCall(instance, name, methodName, arguments, context)))
          case None => moduleFunction(name, arguments)
        }
      case None => moduleFunction(name, arguments)
    }
  }

  private def unsupportedMethod(instance: BeExpression, method: String, arguments: Seq[BeExpression]): BeExpressionUnsupported = {
    BeExpressionUnsupported(s"${written(instance)}.$method(${arguments.map(written).mkString(", ")})", Some(language),
      UnsupportedReason.ReceiverType)
  }

  /** Python's `xs.remove(v)` and `xs.pop()` on a list ([[ListFunctionality.Removal]]), whose receiver is written as a
    * name and so can be read twice.
    */
  private def pythonRemoval(instance: BeExpression, receiver: NeutralExpression, methodName: String,
      arguments: List[BeExpression]): Option[ParseStep[BeExpression]] =
    Option.when(language == Python && instance.staticInformationExpression.staticType.isInstanceOf[ListType])((methodName, arguments) match {
      case ("remove", List(value)) => Some(ParseStep.pure(ListFunctionality.call(BeIntrinsic.ListIndexOf, instance, List(value))))
      case ("pop", Nil) => Some(expression(E.Binary(NeutralOperator.Minus, E.Call(Seq("len"), Seq(receiver)), E.Literal("1"))))
      case _ => None
    }).flatten.map(_.map(position => ListFunctionality.call(BeIntrinsic.ListRemoveAt, instance, List(position))))

  /** `instance.name(arguments)`. */
  def methodCall(instance: BeExpression, name: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.context.flatMap(instanceCall(instance, name, name, arguments, _))

  /** `new className(arguments)`, or its unsupported source when no class of that name is known. */
  def construct(className: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(_.lookupClass(className)).flatMap(_.fold(ParseStep.pure[BeExpression](BeExpressionUnsupported(
      syntax.construction(className, arguments.map(written)), Some(language),
      UnsupportedReason.UnknownClass(className))))(known => bind(className, BeCallTarget.Constructor(constructor(known)), arguments)))

  /** A method of the receiver's static type: text's, a list's, set's or dictionary's operation, or a class's method. */
  private def instanceCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): ParseStep[BeExpression] =
    instance.staticInformationExpression.staticType match {
      case BeDataType.String | _: ListType | _: SetType | _: DictType => ParseStep.pure(typeCall(instance, name, methodName, arguments))
      case _ => objectCall(instance, name, methodName, arguments, context)
    }

  /** A method of text, a list, set or dictionary. */
  private def typeCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression]): BeExpression =
    instance.staticInformationExpression.staticType match {
      case BeDataType.String if language == Java && methodName == "repeat" && arguments.size == 1 =>
        val definition = CoreLibrary.operatorDefinitionsWithSymbols.collectFirst {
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
      case BeDataType.String => TextIntrinsics.method(language, methodName, arguments.size).fold[BeExpression](
        unsupportedMethod(instance, methodName, arguments))(TextIntrinsics.call(_, instance, arguments))
      case _: ListType => collectionCall(ListIntrinsics, ListFunctionality.call, instance, methodName, arguments,
        unsupportedMethod(instance, methodName, arguments))
      case _: SetType =>
        val bound = SetIntrinsics.method(language, methodName, arguments.size).map(SetFunctionality.bound(_, instance, arguments)).orElse(
          Option.when(language == Python && methodName == "issubset" && arguments.size == 1)(SetFunctionality.contained(instance, arguments.head)))
        bound.fold[BeExpression](BeExpressionUnsupported(name, Some(language),
          if methodName.startsWith("symmetric_difference") then UnsupportedReason.SymmetricDifference
          else UnsupportedReason.SetMethod(methodName, arguments.size)))(
          _.fold(BeExpressionUnsupported(name, Some(language), _), identity))
      case _: DictType => collectionCall(DictIntrinsics, DictFunctionality.call, instance, methodName, arguments,
        BeExpressionUnsupported(name, Some(language), UnsupportedReason.DictMethod(methodName, arguments.size)))
      case _ => unsupportedMethod(instance, methodName, arguments)
    }

  /** The method of a list, set or dictionary that `theme` reads by name and number of arguments, built by `build`. */
  private def collectionCall(theme: IntrinsicTheme, build: (BeIntrinsic, BeExpression, List[BeExpression]) => BeFunctionCall,
      instance: BeExpression, methodName: String, arguments: List[BeExpression], unsupported: => BeExpression): BeExpression =
    theme.method(language, methodName, arguments.size).fold(unsupported)(build(_, instance, arguments))

  private def objectCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): ParseStep[BeExpression] =
    context.classForType(instance.staticInformationExpression.staticType) match {
      case None => ParseStep.pure(unsupportedMethod(instance, methodName, arguments))
      case Some(owner) =>
        val callee = s"${written(instance)}.$methodName"
        findMethod(owner, methodName, arguments.size) match {
          case None => ParseStep.pure(unbound(callee, arguments, noMethod(owner, methodName)))
          case Some(method) if method.functionTypeInfo.funcType != Method =>
            ParseStep.pure(unbound(callee, arguments, UnsupportedReason.StaticMethodOnClass(name)))
          case Some(method) => bind(callee, BeCallTarget.InstanceMethod(instance, method), arguments)
        }
    }

  private def moduleFunction(name: String, arguments: List[BeExpression]): ParseStep[BeExpression] = arguments match {
    case List(value@BeUseValue(_: BeDataValueLiteral, _)) if name == "float" && value.staticInformationExpression.staticType == BeDataType.Int =>
      builtinStep(name, arguments)(coerced(value, BeDataType.Numeric))
    case List(value) if name == "int" && value.staticInformationExpression.staticType == BeDataType.Int ||
      name == "float" && arguments.size == 1 && arguments.head.staticInformationExpression.staticType == BeDataType.Numeric ||
      name == "str" && language == Python && arguments.size == 1 && arguments.head.staticInformationExpression.staticType == BeDataType.String =>
      builtinStep(name, arguments)(ParseStep.update(_.withSources(_.applying(ParsedProgramBuilder.sameTypeConversion))).map(_ => value))
    // Snap's `join` converts each item with `str`: a text's is left out, unreported, as `join` writes back alike.
    case List(value) if name == "str" && language == SnapLanguage && value.staticInformationExpression.staticType == BeDataType.String =>
      builtinStep(name, arguments)(ParseStep.pure(value))
    case List(list, item) if name == "index_of" && language == Python =>
      builtin(name, arguments)(listOperation(list, BeIntrinsic.ListIndexOf, List(item), "index_of(...)"))
    case List(text) if name == "len" && language == Python && text.staticInformationExpression.staticType == BeDataType.String =>
      builtin(name, arguments)(TextIntrinsics.call(BeIntrinsic.TextLength, text, Nil))
    // Python counts a list's items with `len`, unless the program defines its own `len`.
    case List(collection) if ListIntrinsics.lengthFunction(language).contains(name) && CallBinding.isCollection(collection.staticInformationExpression.staticType) =>
      builtin(name, arguments)(collection.staticInformationExpression.staticType match {
        case _: SetType => SetFunctionality.call(BeIntrinsic.SetSize, collection, Nil)
        case _: DictType => DictFunctionality.call(BeIntrinsic.DictSize, collection, Nil)
        case _ => ListFunctionality.call(BeIntrinsic.ListLength, collection, Nil)
      })
    case _ => functionCall(name, arguments)
  }

  /** The built-in `value` a call of `name` means, unless the program declares its own `name`. */
  private def builtin(name: String, arguments: List[BeExpression])(value: => BeExpression): ParseStep[BeExpression] =
    builtinStep(name, arguments)(ParseStep.pure(value))

  private def builtinStep(name: String, arguments: List[BeExpression])(value: => ParseStep[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own => if own then functionCall(name, arguments) else value)

  private def functionCall(name: String, arguments: List[BeExpression]): ParseStep[BeFunctionCall] = for {
    resolved <- ParseStep(_.resolveFunction(name, arguments.length))
    function <- ParseStep(_.ensureFunctionArity(name, resolved, arguments.length))
    specialized = CoreLibrary.specialized(function, arguments)
    bound <- passed(specialized, arguments)
  } yield BeFunctionCall.fromDefinition(specialized, bound)

  private def isSelf(source: String): Boolean = source == "self" || source == "this"
}

private[binding] object CallBinding {
  /** Lists, sets and dictionaries: values whose methods are intrinsics found by the receiver's type. */
  def isCollection(dataType: BeDataType): Boolean = dataType match {
    case _: ListType | _: SetType | _: DictType => true
    case _ => false
  }
}
