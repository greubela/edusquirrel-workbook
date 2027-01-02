package it.evadid.vm.conversion.binding

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineVariable, BeFunctionSignature, BeIntrinsic, BeReference, BeVisibility}
import it.evadid.vm.conversion.ReadLanguageProfile
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeFunctionKind.{Method, StaticMethod}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.{BeClassReference, BeFunctionCall, BeMemberAccess, BeNewInstance, BeObjectCreation, BeSuperInstance, BeUseValue}
import it.evadid.vm.conversion.binding.SymbolTable.ParseContext
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, ErrorIntrinsics, SharedOperations, Resolved, TypedUse}
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.modules.ErrorFunctionality
import it.evadid.vm.conversion.neutral.NeutralExpression
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.types.BeDataType.{DictType, ListType, SetType}
import it.evadid.vm.naming.BeEntityName

/** How [[ParsedProgramBuilder]] binds calls and member reads to definitions. The receiver decides: a name that is a
  * class (and no variable) is the class itself; any other receiver's static type picks a text's or collection's
  * intrinsic ([[it.evadid.vm.conversion.intrinsics.TypedResolution]]) or its class's method; a call without receiver binds to a function a type
  * resolves, then to the program's functions, then to the libraries the program depends on
  * ([[SymbolTable.ParseContext.resolveFunction]]). The builder lends how it builds receivers (`expression`), writes
  * source back (`describe`, `written`) and widens whole numbers (`coerced`).
  */
private[binding] final class CallBinding(profile: ReadLanguageProfile,
    expression: NeutralExpression => ParseStep[BeExpression], describe: NeutralExpression => String, written: BeExpression => String,
    coerced: (BeExpression, BeDataType) => ParseStep[BeExpression]) {
  private val language: ProgrammingLanguage = profile.language

  /** `receiver.name`: an object's attribute, or a static attribute when `receiver` names a class (and no variable).
    * Editors' completion resolves receivers over the declarations as written instead
    * ([[it.evadid.vm.conversion.views.MemberCompletion]]): the code being written there does not bind.
    */
  def memberAccess(receiver: NeutralExpression, name: String): ParseStep[BeExpression] = for {
    instance <- receiver match {
      case E.Name(owner) => ParseStep.inspect(context => Option.when(context.lookupVariable(owner).isEmpty)(context.lookupClass(owner)).flatten)
        .flatMap(_.fold(expression(receiver))(owner => ParseStep.pure(BeClassReference(owner.reference))))
      case _ => expression(receiver)
    }
    access <- instance match {
      case unsupported: BeExpressionUnsupported => ParseStep.pure(memberOfUnsupported(unsupported, name))
      case _ => memberOf(instance, receiver, name)
    }
  } yield access

  /** A member of a value without a shared form is part of it. */
  private def memberOfUnsupported(value: BeExpressionUnsupported, member: String): BeExpressionUnsupported =
    value.copy(originalSource = s"${value.originalSource}.$member")

  /** Whether the source names the member `name` of `visibility` by `source`. */
  private def names(source: String, name: BeEntityName, visibility: BeVisibility): Boolean = {
    val plain = profile.sourceSyntax.plainMemberName(source)
    name.universalInterpretation() == BeEntityName.fromCodeString(plain).universalInterpretation() && profile.sourceSyntax.memberName(plain, visibility) == source
  }

  private def memberOf(instance: BeExpression, receiver: NeutralExpression, name: String): ParseStep[BeExpression] =
    ParseStep.inspect(context => context.classForType(instance.staticInformationExpression.staticType).flatMap { owner =>
      val members = instance match {
        case _: BeClassReference => context.hierarchy.staticAttributes(owner)
        // Python's `super()` has no attributes, which are the current object's.
        case _: BeSuperInstance => Nil
        case _ => context.hierarchy.attributes(owner)
      }
      (members ++ hidden(owner, context)(_.attributes.map(_.signature), member => Some(member.owner -> member.visibility)))
        .find(member => names(name, member.name, member.visibility)).map { member =>
          val access = BeMemberAccess(instance match {
            // An inherited static attribute is the superclass's one.
            case _: BeClassReference => BeClassReference(member.owner)
            case _ => instance
          }, member)
          if context.mayUse(member.visibility, member.owner) then access
          else BeExpressionUnsupported(written(access), Some(language), privateMember(member.name, member.visibility, member.owner))
        }
    }.getOrElse(BeExpressionUnsupported(s"${describe(receiver)}.$name", Some(language), UnsupportedReason.UnknownAttribute)))

  /** The members `of` `owner`'s lineage that the read code may not use, which a superclass does not hand on: found last,
    * they are the reason a name is refused.
    */
  private def hidden[M](owner: BeDefineClass, context: ParseContext)(of: BeDefineClass => Seq[M],
      declared: M => Option[(BeReference.OfClass, BeVisibility)]): Vector[M] =
    context.hierarchy.lineage(owner).flatMap(of).filter(declared(_).exists((holder, visibility) => !context.mayUse(visibility, holder)))

  /** `target` called with `arguments`, or the call `name(arguments)` as an unsupported part when the read code may not use it or
    * their number does not fit. */
  private def bind(name: String, target: BeFunctionSignature, arguments: List[BeExpression], receiver: Option[BeExpression] = None)
  : ParseStep[BeExpression] = {
    def refused(reason: UnsupportedReason): ParseStep[BeExpression] = ParseStep.pure(
      if receiver.exists(_.isInstanceOf[BeNewInstance]) then BeExpressionUnsupported(profile.sourceSyntax.construction(name, arguments.map(written)), Some(language), reason)
      else unbound(name, arguments, reason))

    ParseStep.inspect(context => target.owner.filterNot(context.mayUse(target.visibility, _)).map(privateMember(target.name, target.visibility, _))
      .orElse(withoutCode(target, receiver, context))).flatMap {
      case Some(reason) => refused(reason)
      case None if target.intrinsic.contains(BeIntrinsic.Error) => error(SharedOperations.asWritten(language, name), target, arguments, receiver)
      case None if arguments.size != target.inputs.size =>
        refused(UnsupportedReason.ArgumentCount(name, target.inputs.size, arguments.size))
      case None => passed(target, arguments).map(BeFunctionCall(target, _, receiver)).map(call => receiver match {
        case Some(_: BeNewInstance) => BeObjectCreation(call)
        case _ => call
      })
    }
  }

  /** Why `target`, called on `receiver`, would run code that does not exist: an object of an abstract class would have a method
    * without, and so has the superclass's part of an object (`super`).
    */
  private def withoutCode(target: BeFunctionSignature, receiver: Option[BeExpression], context: ParseContext): Option[UnsupportedReason] = {
    def open(owner: BeReference.OfClass) = context.classForType(BeDataType.ClassType(owner.name)).toSeq.flatMap(context.hierarchy.openMethods)

    receiver match {
      case Some(BeNewInstance(made)) =>
        open(made).headOption.map(method => UnsupportedReason.AbstractObject(made.name.spelling(), profile.sourceSyntax.memberName(method.name.spelling(), method.visibility)))
      case Some(BeSuperInstance(superclass)) =>
        open(superclass).find(_ == target).map(method => UnsupportedReason.SuperMethodAbstract(profile.sourceSyntax.memberName(method.name.spelling(), method.visibility)))
      case _ => None
    }
  }

  /** Why code outside `owner` may not use its member `name`, named as the source spells it. */
  private def privateMember(name: BeEntityName, visibility: BeVisibility, owner: BeReference.OfClass): UnsupportedReason.PrivateMember =
    UnsupportedReason.PrivateMember(profile.sourceSyntax.memberName(name.spelling(), visibility), owner.name.spelling())

  /** A new error, made by `constructor`, with a message or without. */
  private def error(name: String, constructor: BeFunctionSignature, arguments: List[BeExpression], receiver: Option[BeExpression]): ParseStep[BeExpression] =
    if arguments.size > constructor.inputs.size then
      ParseStep.pure(unbound(name, arguments, UnsupportedReason.ArgumentCount(name, constructor.inputs.size, arguments.size)))
    else {
      val (shown, otherwise) = ErrorIntrinsics.shown(language, arguments)
      val inputs = constructor.inputs.take(shown.size)
      reporting(otherwise).map(_ => BeObjectCreation(BeFunctionCall(constructor.copy(inputs = inputs), inputs.zip(shown).toMap, receiver)))
    }

  /** `arguments` as `definition`'s inputs: a program's own function's take its parameters' types ([[coerced]]). */
  private def passed(definition: BeFunctionSignature, arguments: List[BeExpression]): ParseStep[Map[BeDefineVariable, BeExpression]] =
    ParseStep.traverse(definition.inputs.zip(arguments))((parameter, argument) =>
      (if definition.intrinsic.nonEmpty then ParseStep.pure(argument) else coerced(argument, parameter.variableType)).map(parameter -> _)).map(_.toMap)

  /** A call the binder cannot bind, kept as written: `callee(arguments)`. */
  private def unbound(callee: String, arguments: Seq[BeExpression], reason: UnsupportedReason): BeExpressionUnsupported =
    BeExpressionUnsupported(s"$callee(${arguments.map(written).mkString(", ")})", Some(language), reason)

  private def noMethod(owner: BeDefineClass, sourceName: String): UnsupportedReason =
    UnsupportedReason.NoMethod(SharedOperations.asWritten(language, owner.name.spelling()), sourceName)

  /** The method `sourceName` of `owner`, its own or an inherited one: of its overloads, the one of `arity` parameters, else the first, which a call
    * with that many arguments cannot bind to ([[bind]]).
    */
  private def findMethod(owner: BeDefineClass, sourceName: String, arity: Int, context: ParseContext): Option[BeFunctionSignature] = {
    val overloads = (context.hierarchy.methods(owner) ++ hidden(owner, context)(_.methods.map(_.signature), method => method.owner.map(_ -> method.visibility)))
      .filter(method => names(sourceName, method.name, method.visibility))
    overloads.find(_.inputs.size == arity).orElse(overloads.headOption)
  }

  /** `path(arguments)`, a call written by name: a class's constructor (`Player(…)`), a class's static method
    * (`Main.forward(…)`), a method of an object a variable or the current object holds (`team.add(…)`), or else a
    * function ([[moduleFunction]]).
    */
  def call(path: Seq[String], arguments: List[BeExpression]): ParseStep[BeExpression] = ParseStep.context.flatMap { context =>
    val name = path.mkString(".")

    def isVariable(source: String) = context.lookupVariable(source).nonEmpty

    // A library's function by its full name, unless the program has a class or variable of the library's name; a class in
    // another style (`Turtle` beside `turtle.forward`) is none.
    def ofLibrary = path.size > 1 && !isVariable(path.head) && !context.definesClass(path.head) &&
      (SharedOperations.called(name).nonEmpty || SharedOperations.typedFunctions(language, name).nonEmpty)

    if ofLibrary then moduleFunction(name, arguments)
    else context.lookupClass(name).filter(_ => !isVariable(name)) match {
      case Some(owner) => bind(name, context.hierarchy.construction(owner), arguments, Some(BeNewInstance(owner.reference)))
      case None if path.size > 1 =>
        val receiverSource = path.init.mkString(".")
        val methodName = path.last
        context.lookupClass(receiverSource).filter(_ => !isVariable(receiverSource)) match {
          case Some(owner) => findMethod(owner, methodName, arguments.size, context) match {
            case None => ParseStep.pure(unbound(name, arguments, noMethod(owner, methodName)))
            case Some(method) if !method.kind.isInstanceOf[StaticMethod] =>
              ParseStep.pure(unbound(name, arguments, UnsupportedReason.InstanceMethodNeedsObject(name)))
            case Some(method) => bind(name, method, arguments)
          }
          case None if E.selfNames(path.head) ||
            context.lookupVariable(path.head).exists(variable =>
              variable.variableType == BeDataType.String || context.classForType(variable.variableType).nonEmpty || CallBinding.isCollection(variable.variableType)) =>
            val receiver = E.read(path.init)
            expression(receiver).flatMap(instanceCall(_, name, methodName, arguments, context, written = Some(receiver)))
          case None => moduleFunction(name, arguments)
        }
      case None if profile.variablesHideFunctions && isVariable(name) => ParseStep.pure(unbound(name, arguments, UnsupportedReason.CalledValue))
      case None => moduleFunction(name, arguments)
    }
  }

  private def unsupportedMethod(instance: BeExpression, method: String, arguments: Seq[BeExpression]): BeExpressionUnsupported = {
    BeExpressionUnsupported(s"${written(instance)}.$method(${arguments.map(written).mkString(", ")})", Some(language),
      UnsupportedReason.ReceiverType)
  }

  /** What a [[TypedResolution]] resolved a use to, bound; `unsupported` builds the part without a shared form. */
  private def applied(resolved: Resolved, unsupported: UnsupportedReason => BeExpression): ParseStep[BeExpression] = resolved match {
    case Resolved.Bound(value, otherwise) => reporting(otherwise).map(_ => value)
    case Resolved.Unsupported(reason) => ParseStep.pure(unsupported(reason))
    case Resolved.Rewritten(source, otherwise) => reporting(otherwise).flatMap(_ => expression(source))
  }

  private def reporting(otherwise: Option[PatternInfo]): ParseStep[Unit] =
    ParseStep.update(context => otherwise.fold(context)(pattern => context.withSources(_.applying(pattern))))

  /** `use` resolved by its operands' types ([[SharedOperations.resolve]]), bound; none when nothing resolves it. */
  def resolution(use: TypedUse, unsupported: UnsupportedReason => BeExpression): Option[ParseStep[BeExpression]] =
    SharedOperations.resolve(language, use).map(applied(_, unsupported))

  /** `instance.name(arguments)`. */
  def methodCall(instance: BeExpression, name: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.context.flatMap(instanceCall(instance, name, name, arguments, _, written = None))

  /** `new className(arguments)`, or its unsupported source when no class of that name is known. */
  def construct(className: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(context => context.lookupClass(className).map(owner => context.hierarchy.construction(owner) -> owner.reference)).flatMap(_.fold(ParseStep.pure[BeExpression](BeExpressionUnsupported(
      profile.sourceSyntax.construction(className, arguments.map(written)), Some(language),
      UnsupportedReason.UnknownClass(className))))((constructor, owner) => bind(className, constructor, arguments, Some(BeNewInstance(owner)))))

  /** The superclass's constructor called on the current object, or its unsupported source in a class without one. */
  def constructSuper(arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(context => context.instanceClass.flatMap(_.superclass).flatMap(superclass =>
      context.classForType(BeDataType.ClassType(superclass.name))).map(owner => context.hierarchy.construction(owner) -> owner.reference)).flatMap {
      case Some((constructor, superclass)) => bind("super", constructor, arguments, Some(BeSuperInstance(superclass)))
      case None => ParseStep.pure(unbound("super", arguments, UnsupportedReason.Construct("super")))
    }

  /** A method of the receiver's static type: text's, a list's, set's, dictionary's or error's operation ([[TypedUse.Method]],
    * `written` the receiver where it can be read twice), or a class's method.
    */
  private def instanceCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext,
      written: Option[NeutralExpression]): ParseStep[BeExpression] =
    instance match {
      case unsupported: BeExpressionUnsupported => ParseStep.pure(memberOfUnsupported(unsupported, s"$methodName(${arguments.map(this.written).mkString(", ")})"))
      case _ => instance.staticInformationExpression.staticType match {
        case dataType if dataType == BeDataType.String || CallBinding.isCollection(dataType) || ErrorFunctionality.kindOf(dataType).nonEmpty =>
          resolution(TypedUse.Method(instance, methodName, arguments, written), BeExpressionUnsupported(name, Some(language), _))
            .getOrElse(ParseStep.pure(noTypeMethod(instance, name, methodName, arguments)))
        case _ => objectCall(instance, name, methodName, arguments, context)
      }
    }

  /** A method text, a list, set, dictionary or error does not have. */
  private def noTypeMethod(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression]): BeExpression =
    instance.staticInformationExpression.staticType match {
      case _: SetType => BeExpressionUnsupported(name, Some(language), UnsupportedReason.SetMethod(methodName, arguments.size))
      case _: DictType => BeExpressionUnsupported(name, Some(language), UnsupportedReason.DictMethod(methodName, arguments.size))
      case _ => unsupportedMethod(instance, methodName, arguments)
    }

  private def objectCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): ParseStep[BeExpression] =
    context.classForType(instance.staticInformationExpression.staticType) match {
      case None => ParseStep.pure(unsupportedMethod(instance, methodName, arguments))
      case Some(owner) =>
        val callee = s"${written(instance)}.$methodName"
        findMethod(owner, methodName, arguments.size, context) match {
          case None => ParseStep.pure(unbound(callee, arguments, noMethod(owner, methodName)))
          case Some(method) if !method.kind.isInstanceOf[Method] =>
            ParseStep.pure(unbound(callee, arguments, UnsupportedReason.StaticMethodOnClass(name)))
          case Some(method) => bind(callee, method, arguments, Some(instance))
        }
    }

  /** A function a type resolves ([[TypedUse.Function]]: `len`, `index_of`), else a built-in conversion or the program's or a
    * library's function. A built-in's name is never the program's own ([[SourceNames.taken]], [[SharedOperations.reservedNames]]).
    */
  private def moduleFunction(name: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    resolution(TypedUse.Function(name, arguments), BeExpressionUnsupported(s"$name(...)", Some(language), _))
      .fold(builtinFunction(name, arguments))(builtinStep(name, arguments)(_))

  private def builtinFunction(name: String, arguments: List[BeExpression]): ParseStep[BeExpression] = arguments match {
    case List(value@BeUseValue(_: BeDataValueLiteral, _)) if name == "float" && value.staticInformationExpression.staticType == BeDataType.Int =>
      coerced(value, BeDataType.Numeric)
    case List(value) if name == "int" && value.staticInformationExpression.staticType == BeDataType.Int ||
      name == "float" && arguments.size == 1 && arguments.head.staticInformationExpression.staticType == BeDataType.Numeric ||
      name == "str" && language == Python && arguments.size == 1 && arguments.head.staticInformationExpression.staticType == BeDataType.String =>
      ParseStep.update(_.withSources(_.applying(ParsedProgramBuilder.sameTypeConversion))).map(_ => value)
    // Snap's `join` converts each item with `str`: a text's is left out, unreported, as `join` writes back alike.
    case List(value) if name == "str" && language == SnapLanguage && value.staticInformationExpression.staticType == BeDataType.String =>
      ParseStep.pure(value)
    case _ => functionCall(name, arguments)
  }

  /** The resolved `value` a call of `name` means, unless the program declares its own `name`. */
  private def builtinStep(name: String, arguments: List[BeExpression])(value: => ParseStep[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(_.declaredCallableNames(name)).flatMap(own => if own then functionCall(name, arguments) else value)

  private def functionCall(name: String, arguments: List[BeExpression]): ParseStep[BeFunctionCall] = for {
    resolved <- ParseStep(_.resolveFunction(name, arguments.length, language))
    function <- ParseStep(_.ensureFunctionArity(name, resolved, arguments.length))
    specialized = CoreLibrary.specialized(function, arguments)
    bound <- passed(specialized, arguments)
  } yield BeFunctionCall(specialized, bound)
}

private[binding] object CallBinding {
  /** Lists, sets and dictionaries: values whose methods are intrinsics found by the receiver's type. */
  def isCollection(dataType: BeDataType): Boolean = dataType match {
    case _: ListType | _: SetType | _: DictType => true
    case _ => false
  }
}
