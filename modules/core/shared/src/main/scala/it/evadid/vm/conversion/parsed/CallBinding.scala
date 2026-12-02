package it.evadid.vm.conversion.parsed

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeIntrinsic}
import it.evadid.vm.code.defining.BeDefineFunction.{BeFunctionTypeInfo, Constructor, Method, StaticMethod}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.{BeCallTarget, BeClassReference, BeFunctionCall, BeMemberAccess}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.parsed.SymbolTable.ParseContext
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.pipeline.intrinsics.{DictIntrinsics, IntrinsicTheme, ListIntrinsics, SetIntrinsics}
import it.evadid.vm.pipeline.neutral.NeutralExpression
import it.evadid.vm.pipeline.neutral.NeutralExpression as E
import it.evadid.vm.types.BeDataType
import it.evadid.vm.types.BeDataType.{DictType, ListType, SetType}

/** How [[ParsedProgramBuilder]] binds calls and member reads to definitions. The receiver decides: a name that is a
  * class (and no variable) is the class itself; any other receiver's static type picks a collection's intrinsic or its
  * class's method; a call without receiver binds to the program's functions, then to the libraries `environment`
  * provides ([[SymbolTable.ParseContext.resolveFunction]]). `expression` builds receivers, `describe` writes them
  * back for unsupported source.
  */
private[parsed] final class CallBinding(language: ProgrammingLanguage, environment: ProgrammingEnvironment,
    expression: NeutralExpression => ParseStep[BeExpression], describe: NeutralExpression => String) {
  /** `receiver.name`: an object's attribute, or a static attribute when `receiver` names a class (and no variable). */
  def memberAccess(receiver: NeutralExpression, name: String): ParseStep[BeExpression] = for {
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

  private def bind(name: String, target: BeCallTarget, arguments: List[BeExpression]): BeFunctionCall = {
    require(arguments.size == target.definition.inputs.size,
      s"Call '$name' expects ${target.definition.inputs.size} arguments, received ${arguments.size}.")
    BeFunctionCall(target, target.definition.inputs.zip(arguments).toMap)
  }

  private def constructor(owner: BeDefineClass): BeDefineFunction =
    owner.methods.find(_.functionTypeInfo.funcType == Constructor).getOrElse(
      BeDefineFunction(Nil, None, BeExpression.pass, BeFunctionTypeInfo(Some(owner.copy(methods = Nil)), None, Constructor)))

  private def findMethod(owner: BeDefineClass, sourceName: String): BeDefineFunction =
    owner.methods.find(_.functionTypeInfo.displayName.universalInterpretation() == environment.entityName(sourceName).universalInterpretation())
      .getOrElse(throw IllegalArgumentException(s"Class '${owner.name.universalInterpretation()}' has no method '$sourceName'."))

  /** `path(arguments)`, a call written by name: a class's constructor (`Player(…)`), a class's static method
    * (`Main.forward(…)`), a method of an object a variable or the current object holds (`team.add(…)`), or else a
    * function ([[moduleFunction]]).
    */
  def call(path: Seq[String], arguments: List[BeExpression]): ParseStep[BeExpression] = ParseStep.context.flatMap { context =>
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
          case None if isSelf(path.head) ||
              context.lookupVariable(path.head).exists(variable =>
                context.classForType(variable.variableType).nonEmpty || CallBinding.isCollection(variable.variableType)) =>
            val receiverPath = path.init
            val receiver = receiverPath.tail.foldLeft[NeutralExpression](
              if isSelf(receiverPath.head) then E.Self else E.Name(receiverPath.head))(E.Member(_, _))
            expression(receiver).map(instanceCall(_, name, methodName, arguments, context))
          case None => moduleFunction(name, arguments)
        }
      case None => moduleFunction(name, arguments)
    }
  }

  /** `instance.name(arguments)`. */
  def methodCall(instance: BeExpression, name: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(instanceCall(instance, name, name, arguments, _))

  /** `new className(arguments)`. */
  def construct(className: String, arguments: List[BeExpression]): ParseStep[BeExpression] =
    ParseStep.inspect(_.lookupClass(className).getOrElse(throw IllegalArgumentException(s"Cannot convert construction of unknown class '$className'.")))
      .map(owner => bind(className, BeCallTarget.Constructor(constructor(owner)), arguments))

  /** A method of the receiver's static type: a list's, set's or dictionary's operation, or a class's method. */
  private def instanceCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): BeExpression =
    instance.staticInformationExpression.staticType match {
      case _: ListType => collectionCall(ListIntrinsics, "Lists", ListFunctionality.call, instance, name, methodName, arguments)
      case _: SetType => collectionCall(SetIntrinsics, "Sets", SetFunctionality.call, instance, name, methodName, arguments)
      case _: DictType => collectionCall(DictIntrinsics, "Dictionaries", DictFunctionality.call, instance, name, methodName, arguments)
      case _ => objectCall(instance, name, methodName, arguments, context)
    }

  /** The method of a list, set or dictionary that `theme` reads by name and number of arguments, built by `build`. */
  private def collectionCall(theme: IntrinsicTheme, kind: String, build: (BeIntrinsic, BeExpression, List[BeExpression]) => BeFunctionCall,
      instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression]): BeExpression =
    theme.method(language, methodName, arguments.size).fold[BeExpression](
      BeExpressionUnsupported(name, Some(language), s"$kind have no method '$methodName' with ${arguments.size} arguments."))(
      build(_, instance, arguments))

  private def objectCall(instance: BeExpression, name: String, methodName: String, arguments: List[BeExpression], context: ParseContext): BeFunctionCall = {
    val owner = context.classForType(instance.staticInformationExpression.staticType)
      .getOrElse(throw IllegalArgumentException(s"Cannot resolve the receiver of '$name'."))
    val method = findMethod(owner, methodName)
    require(method.functionTypeInfo.funcType == Method, s"Static method '$name' must be called on its class.")
    bind(name, BeCallTarget.InstanceMethod(instance, method), arguments)
  }

  private def moduleFunction(name: String, arguments: List[BeExpression]): ParseStep[BeExpression] = arguments match {
    // Python counts a list's items with `len`, unless the program defines its own `len`.
    case List(collection) if ListIntrinsics.lengthFunction(language).contains(name) && CallBinding.isCollection(collection.staticInformationExpression.staticType) =>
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
  } yield BeFunctionCall.fromDefinition(function, function.inputs.zip(arguments).toMap)

  private def isSelf(source: String): Boolean = source == "self" || source == "this"
}

private[parsed] object CallBinding {
  /** Lists, sets and dictionaries: values whose methods are intrinsics found by the receiver's type. */
  def isCollection(dataType: BeDataType): Boolean = dataType match {
    case _: ListType | _: SetType | _: DictType => true
    case _ => false
  }
}
