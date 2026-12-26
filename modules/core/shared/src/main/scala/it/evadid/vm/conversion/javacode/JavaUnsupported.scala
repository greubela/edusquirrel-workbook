package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.diagnostics.UnsupportedReason as Reason

/** Module 3: which valid Java has no shared form, and why. The syntax tree holds the program as written; the adjusting
  * step ([[AdjustJavaUnsupported]]) asks here for each declaration, statement and expression and keeps those with a
  * reason as unsupported parts. The constructs that never have a shared form (their nodes exist up to Normalized) always
  * have a reason here, and so do overloads with as many parameters ([[overloads]]). Types are [[JavaTypeLowering.unsupported]]'s.
  */
private[conversion] object JavaUnsupported {
  private val sharedModifiers = Set(JavaModifier.Public, JavaModifier.Private, JavaModifier.Protected, JavaModifier.Static,
    JavaModifier.Final, JavaModifier.Abstract)

  private def unsupportedType(javaType: JavaType): Option[Reason] = JavaTypeLowering.unsupported(javaType)

  /** Annotations, and modifiers without a shared meaning (`synchronized`, `default`, `sealed`, …). */
  private def modifiers[P](modifiers: Vector[JavaModifier], annotations: Vector[JavaAnnotation[P]]): Option[Reason] =
    Option.when(annotations.nonEmpty)(Reason.Annotations)
      .orElse(modifiers.find(!sharedModifiers(_)).map(modifier => Reason.Modifier(modifier.spelling)))

  /** Why a declaration has no shared form: a type declaration, method, field or local. */
  def declaration[P](statement: JavaStatement[P]): Option[Reason] = statement match {
    case definition: JavaClassDef[P] => typeDeclaration(definition)
    case method: JavaMethodDef[P] => this.method(method)
    case variable: JavaVariableDeclaration[P] => this.variable(variable)
    case _: JavaVariableDeclarations[?] => Some(Reason.SeveralVariables)
    case _ => None
  }

  private def typeDeclaration[P](definition: JavaClassDef[P]): Option[Reason] = (definition.kind match {
    case JavaTypeKind.Class => None
    case JavaTypeKind.Interface => Some(Reason.Interfaces)
    case JavaTypeKind.Enum => Some(Reason.Enums)
    case JavaTypeKind.Record => Some(Reason.Records)
    case JavaTypeKind.AnnotationType => Some(Reason.AnnotationTypes)
  }).orElse(Option.when(definition.typeParameters.nonEmpty)(Reason.GenericClasses))
    .orElse(Option.when(definition.permits.nonEmpty)(Reason.SealedClasses))
    .orElse((definition.extendsTypes ++ definition.implementsTypes).flatMap(supertype).headOption)
    .orElse(modifiers(definition.modifiers, definition.annotations))

  /** A supertype of a class: generic ones have no shared form. */
  private def supertype(javaType: JavaType): Option[Reason] = javaType match {
    case _: JavaType.ListOf | _: JavaType.SetOf | _: JavaType.MapOf => Some(genericType(javaType))
    case other => unsupportedType(other)
  }

  private[javacode] def genericType(javaType: JavaType): Reason = Reason.GenericType(javaType.spelling)

  private def method[P](method: JavaMethodDef[P]): Option[Reason] =
    Option.when(method.typeParameters.nonEmpty)(Reason.GenericMethods)
      .orElse(Option.when(method.throws.nonEmpty)(Reason.ThrowsClauses))
      .orElse(Option.when(method.parameters.exists(_.varargs))(Reason.VariableArguments))
      .orElse(Option.when(method.compact)(Reason.CompactConstructors))
      .orElse(Option.when(method.body.isEmpty)(Reason.MethodsWithoutBody))
      .orElse((method.returnType.filter(_ != JavaType.Void).toSeq ++ method.parameters.map(_.javaType)).flatMap(genericOnly).headOption)
      .orElse((modifiers(method.modifiers, method.annotations) +: method.parameters.map(parameter =>
        modifiers(parameter.modifiers, parameter.annotations))).flatten.headOption)

  private def variable[P](variable: JavaVariableDeclaration[P]): Option[Reason] =
    genericOnly(variable.javaType)
      .orElse(modifiers(variable.modifiers, variable.annotations))

  /** A generic type without a shared form; other unsupported types (`char`) are the lowering's to report where used. */
  private def genericOnly(javaType: JavaType): Option[Reason] = javaType match {
    case _: JavaType.Generic | _: JavaType.Wildcard => unsupportedType(javaType)
    case JavaType.ArrayOf(element) => genericOnly(element)
    case JavaType.ListOf(_, element) => element.flatMap(genericOnly)
    case JavaType.SetOf(_, element) => element.flatMap(genericOnly)
    case JavaType.MapOf(_, types) => types.flatMap((key, value) => genericOnly(key).orElse(genericOnly(value)))
    case _ => None
  }

  /** Why a statement has no shared form; declarations are [[declaration]]'s. */
  def statement[P](statement: JavaStatement[P]): Option[Reason] = statement match {
    case _: JavaSynchronized[?] => Some(Reason.Construct("synchronized"))
    case JavaBlockStatement(_, true, _) => Some(Reason.StaticInitializers)
    case _: JavaBlockStatement[?] => Some(Reason.NestedBlocks)
    case _: JavaLabeled[?] => Some(Reason.LabeledStatements)
    case JavaBreak(_, Some(_)) | JavaContinue(_, Some(_)) => Some(Reason.LabeledJumps)
    case _: JavaAssert[?] => Some(Reason.Construct("assert"))
    case value: JavaTry[?] if value.resources.nonEmpty => Some(Reason.Construct("try (...)"))
    case value: JavaTry[?] if value.catches.exists(_.otherTypes.nonEmpty) => Some(Reason.MultiCatch)
    case _: JavaDoWhile[?] => Some(Reason.Construct("do ... while"))
    case _: JavaYield[?] => Some(Reason.Construct("yield"))
    case _: JavaSwitch[?] => Some(Reason.Construct("switch"))
    case _: JavaThrow[?] | _: JavaTry[?] | _: JavaBreak[?] | _: JavaContinue[?] => Some(Reason.NoSharedStatement)
    case other => declaration(other)
  }

  /** Why an expression has no shared form, as far as its own syntax tells; an assignment used as a value is the
    * lowering's to decide (a loop's update is one).
    */
  def expression[P](expression: JavaExpression[P]): Option[Reason] = expression match {
    case _: JavaInstanceOf[?] => Some(Reason.Construct("instanceof"))
    case _: JavaSuper[?] | JavaConstructorCall(_, true, _) => Some(Reason.Construct("super"))
    case _: JavaConstructorCall[?] => Some(Reason.Construct("this(...)"))
    case _: JavaClassLiteral[?] => Some(Reason.Construct("....class"))
    case _: JavaQualifiedThis[?] => Some(Reason.Construct("....this"))
    case call: JavaMethodCall[P] if call.typeArguments.nonEmpty => Some(Reason.ExplicitTypeArguments)
    case call: JavaMethodCall[P] if call.receiver.exists(_.isInstanceOf[JavaSuper[?]]) => Some(Reason.Construct("super"))
    case JavaNew(_, _, _, Some(_)) => Some(Reason.AnonymousClasses)
    case JavaNew(_, _: JavaType.Generic, _, _) => Some(Reason.GenericConstruction)
    case JavaPatternLabel(_, Some(_), _) => Some(Reason.SwitchPatterns)
    case JavaPatternLabel(_, None, _) => Some(Reason.Construct("case default"))
    case JavaLiteral(_, JavaLiteralKind.OutOfRange, raw) => JavaNumberLiteral.read(raw).left.toOption
    case _: JavaConditional[?] => Some(Reason.Construct("... ? ... : ..."))
    case _: JavaLambda[?] => Some(Reason.Construct("(...) -> ..."))
    case _: JavaSwitchExpression[?] => Some(Reason.Construct("switch (...) { ... }"))
    case JavaMethodReference(_, _, name) => Some(Reason.Construct(s"...::$name"))
    case _: JavaCallOnValue[?] => Some(Reason.CalledValue)
    case _: JavaUpdate[?] => Some(Reason.NestedIncrement)
    case _ => None
  }

  /** A method without a shared form for overloading another of its class or global script with as many parameters, or
    * a constructor overloading another, with the reason: the shared form tells functions of one name apart by their
    * number of parameters, and a class has one constructor, as in Python.
    */
  private[javacode] final case class Overload(method: JavaMethodDef[?], reason: Reason)

  /** The methods of a program's classes (library classes excepted), its loose code and its global scripts that overload
    * another with as many parameters, and the constructors that overload another. A global script's start ([[MoveMainMethodsToGlobalCode.startOf]]) is no function,
    * so its further methods `main` are helpers like any other; its instance members have no shared form for being
    * instance members, so they are not reported here.
    */
  private[javacode] def overloads[P](program: Program[JavaCompilationUnit[P]], library: JavaClassDef[P] => Boolean,
      elsewhere: Set[(String, Int)] = Set.empty): Vector[Overload] = {
    def methodsOf(statements: Seq[JavaStatement[P]]): Vector[JavaMethodDef[P]] = statements.toVector.collect { case method: JavaMethodDef[P] => method }

    def sameArity(methods: Vector[JavaMethodDef[P]]): Vector[Overload] = methods.filter(method => methods.count(other =>
      other.name == method.name && (method.isConstructor || other.parameters.size == method.parameters.size)) > 1).map(overloaded)

    def classes(statements: Seq[JavaStatement[P]]): Vector[Overload] = statements.toVector.flatMap {
      case owner: JavaClassDef[P] if !library(owner) => sameArity(methodsOf(owner.members)) ++ classes(owner.members)
      case _ => Vector.empty
    }

    def script(members: Seq[JavaStatement[P]]): Vector[Overload] = {
      val start = MoveMainMethodsToGlobalCode.startOf(members)
      sameArity(methodsOf(members).filterNot(method => start.exists(_ eq method)))
        .filterNot(overload => MoveMainMethodsToGlobalCode.isInstanceMember(overload.method))
    }

    val topLevel = program.classDefinitions.flatMap(_.statements)
    val loose = methodsOf(topLevel)
    classes(topLevel) ++ (sameArity(loose) ++ loose.filter(method => elsewhere(method.name -> method.parameters.size)).map(overloaded)).distinctBy(_.method.origin) ++ program.globalCode.flatMap(unit => script(unit.statements))
  }

  /** The methods outside classes of `program` (a module) by name and number of parameters: loose methods of all modules
    * share one namespace, so these are overloads to the others ([[AdjustJavaUnsupported]]).
    */
  private[javacode] def looseMethods(program: Program[JavaCompilationUnit[?]]): Set[(String, Int)] =
    program.classDefinitions.flatMap(_.statements).collect { case method: JavaMethodDef[?] => method.name -> method.parameters.size }.toSet

  private def signature(method: JavaMethodDef[?]): String = s"${method.name}(${method.parameters.map(_.javaType.spelling).mkString(", ")})"

  private def overloaded(method: JavaMethodDef[?]): Overload =
    Overload(method, if method.isConstructor then Reason.OverloadedConstructor(signature(method)) else Reason.OverloadedMethod(signature(method)))
}
