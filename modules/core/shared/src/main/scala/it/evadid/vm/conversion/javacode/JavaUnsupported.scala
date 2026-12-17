package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.Program

/** Module 3: which valid Java has no shared form, and why. The syntax tree holds the program as written; the adjusting
  * step ([[AdjustJavaUnsupported]]) asks here for each declaration, statement and expression and keeps those with a
  * reason as unsupported parts. The constructs that never have a shared form (their nodes exist up to Normalized) always
  * have a reason here, and so do overloads with as many parameters ([[overloads]]). Types are [[JavaTypeLowering.unsupported]]'s.
  */
private[conversion] object JavaUnsupported {
  private val sharedModifiers = Set(JavaModifier.Public, JavaModifier.Private, JavaModifier.Protected, JavaModifier.Static,
    JavaModifier.Final, JavaModifier.Abstract)

  private def unsupportedType(javaType: JavaType): Option[String] = JavaTypeLowering.unsupported(javaType)

  /** Annotations, and modifiers without a shared meaning (`synchronized`, `default`, `sealed`, …). */
  private def modifiers[P](modifiers: Vector[JavaModifier], annotations: Vector[JavaAnnotation[P]]): Option[String] =
    Option.when(annotations.nonEmpty)("Annotations are not supported.")
      .orElse(modifiers.find(!sharedModifiers(_)).map(modifier => s"The modifier ${modifier.spelling} is not supported."))

  /** Why a declaration has no shared form: a type declaration, method, field or local. */
  def declaration[P](statement: JavaStatement[P]): Option[String] = statement match {
    case definition: JavaClassDef[P] => typeDeclaration(definition)
    case method: JavaMethodDef[P] => this.method(method)
    case variable: JavaVariableDeclaration[P] => this.variable(variable)
    case _: JavaVariableDeclarations[?] => Some("Declaring several variables in one statement is not supported.")
    case _ => None
  }

  private def typeDeclaration[P](definition: JavaClassDef[P]): Option[String] = (definition.kind match {
    case JavaTypeKind.Class => None
    case JavaTypeKind.Interface => Some("Interfaces are not supported.")
    case JavaTypeKind.Enum => Some("Enums are not supported.")
    case JavaTypeKind.Record => Some("Records are not supported.")
    case JavaTypeKind.AnnotationType => Some("Annotation types are not supported.")
  }).orElse(Option.when(definition.typeParameters.nonEmpty)("Generic classes are not supported."))
    .orElse(Option.when(definition.permits.nonEmpty)("Sealed classes are not supported."))
    .orElse((definition.extendsTypes ++ definition.implementsTypes).flatMap(supertype).headOption)
    .orElse(modifiers(definition.modifiers, definition.annotations))

  /** A supertype of a class: generic ones have no shared form. */
  private def supertype(javaType: JavaType): Option[String] = javaType match {
    case _: JavaType.ListOf | _: JavaType.SetOf | _: JavaType.MapOf => Some(genericType(javaType))
    case other => unsupportedType(other)
  }

  private[javacode] def genericType(javaType: JavaType): String =
    s"The generic type ${javaType.spelling} is not supported; only List, ArrayList, Set, HashSet, Map and HashMap take type arguments."

  private def method[P](method: JavaMethodDef[P]): Option[String] =
    Option.when(method.typeParameters.nonEmpty)("Generic methods are not supported.")
      .orElse(Option.when(method.throws.nonEmpty)("throws clauses are not supported."))
      .orElse(Option.when(method.parameters.exists(_.varargs))("Variable arguments (...) are not supported."))
      .orElse(Option.when(method.compact)("Compact constructors are not supported."))
      .orElse(Option.when(method.body.isEmpty)("Methods without a body are not supported."))
      .orElse((method.returnType.filter(_ != JavaType.Void).toSeq ++ method.parameters.map(_.javaType)).flatMap(genericOnly).headOption)
      .orElse((modifiers(method.modifiers, method.annotations) +: method.parameters.map(parameter =>
        modifiers(parameter.modifiers, parameter.annotations))).flatten.headOption)

  private def variable[P](variable: JavaVariableDeclaration[P]): Option[String] =
    genericOnly(variable.javaType)
      .orElse(modifiers(variable.modifiers, variable.annotations))

  /** A generic type without a shared form; other unsupported types (`char`) are the lowering's to report where used. */
  private def genericOnly(javaType: JavaType): Option[String] = javaType match {
    case _: JavaType.Generic | _: JavaType.Wildcard => unsupportedType(javaType)
    case JavaType.ArrayOf(element) => genericOnly(element)
    case JavaType.ListOf(_, element) => element.flatMap(genericOnly)
    case JavaType.SetOf(_, element) => element.flatMap(genericOnly)
    case JavaType.MapOf(_, types) => types.flatMap((key, value) => genericOnly(key).orElse(genericOnly(value)))
    case _ => None
  }

  /** Why a statement has no shared form; declarations are [[declaration]]'s. */
  def statement[P](statement: JavaStatement[P]): Option[String] = statement match {
    case _: JavaSynchronized[?] => Some("synchronized blocks are not supported.")
    case JavaBlockStatement(_, true, _) => Some("Static initializer blocks are not supported.")
    case _: JavaBlockStatement[?] => Some("Nested blocks and instance initializers are not supported.")
    case _: JavaLabeled[?] => Some("Labeled statements are not supported.")
    case JavaBreak(_, Some(_)) | JavaContinue(_, Some(_)) => Some("break and continue with a label are not supported.")
    case _: JavaAssert[?] => Some("assert statements are not supported.")
    case value: JavaTry[?] if value.resources.nonEmpty => Some("try-with-resources is not supported.")
    case value: JavaTry[?] if value.catches.exists(_.otherTypes.nonEmpty) => Some("Catching several exception types in one clause is not supported.")
    case _: JavaDoWhile[?] => Some("do-while loops are not supported")
    case _: JavaYield[?] => Some("yield is not supported")
    case _: JavaSwitch[?] => Some("switch statements are not supported")
    case _: JavaThrow[?] | _: JavaTry[?] | _: JavaBreak[?] | _: JavaContinue[?] => Some("Unsupported Java statement")
    case other => declaration(other)
  }

  /** Why an expression has no shared form, as far as its own syntax tells; an assignment used as a value is the
    * lowering's to decide (a loop's update is one).
    */
  def expression[P](expression: JavaExpression[P]): Option[String] = expression match {
    case _: JavaInstanceOf[?] => Some("instanceof is not supported.")
    case _: JavaSuper[?] | JavaConstructorCall(_, true, _) => Some("super is not supported.")
    case _: JavaConstructorCall[?] => Some("Calling another constructor with this(...) is not supported.")
    case _: JavaClassLiteral[?] => Some("Class literals are not supported.")
    case _: JavaQualifiedThis[?] => Some("Qualified this is not supported.")
    case call: JavaMethodCall[P] if call.typeArguments.nonEmpty => Some("Explicit type arguments are not supported.")
    case call: JavaMethodCall[P] if call.receiver.exists(_.isInstanceOf[JavaSuper[?]]) => Some("super is not supported.")
    case JavaNew(_, _, _, Some(_)) => Some("Anonymous classes are not supported.")
    case JavaNew(_, _: JavaType.Generic, _, _) => Some("Constructing generic types other than lists, sets and maps is not supported.")
    case JavaPatternLabel(_, Some(_), _) => Some("Patterns in switch labels are not supported.")
    case JavaPatternLabel(_, None, _) => Some("case default is not supported.")
    case JavaLiteral(_, JavaLiteralKind.OutOfRange, raw) => JavaNumberLiteral.read(raw).left.toOption
    case _: JavaConditional[?] => Some("... ? ... : ...")
    case _: JavaLambda[?] => Some("(...) -> ...")
    case _: JavaSwitchExpression[?] => Some("switch (...) { ... }")
    case JavaMethodReference(_, _, name) => Some(s"...::$name")
    case _: JavaCallOnValue[?] => Some("Calling a computed value is not supported.")
    case _: JavaUpdate[?] => Some("Increments inside other expressions are not supported.")
    case _ => None
  }

  /** A method without a shared form for overloading another of its class or global script with as many parameters, or
    * a constructor overloading another, with the reason in English, German and French: the shared form tells functions of one
    * name apart by their number of parameters, and a class has one constructor, as in Python.
    */
  private[javacode] final case class Overload(method: JavaMethodDef[?], english: String, german: String, french: String)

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
    if method.isConstructor then Overload(method,
      s"The constructor ${signature(method)} is overloaded; a class of the shared form has one constructor, as in Python.",
      s"Der Konstruktor ${signature(method)} ist überladen; eine Klasse der gemeinsamen Form hat einen Konstruktor, wie in Python.", s"Le constructeur ${signature(method)} est surchargé ; une classe de la forme commune a un seul constructeur, comme en Python.")
    else Overload(method,
      s"The method ${signature(method)} has an overload with as many parameters; the shared form tells overloads apart by their number of parameters alone.",
      s"Die Methode ${signature(method)} hat eine Überladung mit ebenso vielen Parametern; die gemeinsame Form unterscheidet Überladungen allein an der Zahl ihrer Parameter.", s"La méthode ${signature(method)} a une surcharge avec autant de paramètres ; la forme commune ne distingue les surcharges que par leur nombre de paramètres.")
}
