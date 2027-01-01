package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.layer.{GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.conversion.layer.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}
import it.evadid.vm.conversion.layer.{FromNormalized, Origin, Phase, UpToNormalized}

/** Module 2: Java's syntax tree, indexed by its layer `P` ([[it.evadid.vm.conversion.layer.Phase]]). Every node has its
  * span in its module; names, literals and types keep their spelling, operators and modifiers are enumerations. The tree
  * is sealed, so matches over it are checked for exhaustiveness, and a node only some layers hold extends the family at
  * those phases: compound assignments are Parsed only, [[JavaNarrowed]] exists from Normalized on, the constructs that
  * never have a shared form (`assert`, `switch`, lambdas, `instanceof`, …) exist up to Normalized, and the unsupported
  * nodes are Adjusted only. It holds the program as written, also what has no shared form (interfaces, generics, annotations,
  * `instanceof`, …); only unreadable text is a node of its own, [[JavaUnparsable]]. The adjusting step
  * ([[AdjustJavaUnsupported]]) replaces what has no shared form by [[JavaUnsupportedStatement]] and
  * [[JavaUnsupportedExpression]], which keep the node they replace; the grammar never builds them.
  */
private[conversion] sealed trait JavaAstElement[P] extends ParsedAstElement {
}

/** The nodes every phase holds. A phase change carries them over with only their children changed ([[JavaPhaseChange]]). */
private[conversion] sealed trait JavaInEveryPhase[P] extends JavaAstElement[P]

/** The nodes Parsed and Normalized hold, the constructs without a shared form. Normalizing carries them over with only
  * their children changed; adjusting replaces them ([[AdjustJavaUnsupported]]).
  */
private[conversion] sealed trait JavaUpToNormalizedNode[P <: UpToNormalized] extends JavaAstElement[P]

/** One module's tree: a class with its package and imports, or loose code. */
private[conversion] final case class JavaCompilationUnit[P](origin: Origin, statements: Vector[JavaStatement[P]]) extends JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** Statements in braces, or the single statement of an unbraced body. */
private[conversion] final case class JavaBlock[P](origin: Origin, statements: Vector[JavaStatement[P]]) extends JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** One switch branch: its labels (none for `default`) and its statements. */
private[conversion] final case class JavaSwitchCase[P <: UpToNormalized](origin: Origin, labels: Vector[JavaExpression[P]], body: JavaBlock[P]) extends JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = labels :+ body
}

/** `catch (A e)`, or `catch (A | B e)` with the further types in `otherTypes`. */
private[conversion] final case class JavaCatchClause[P <: UpToNormalized](origin: Origin, parameter: JavaVariableDeclaration[P], body: JavaBlock[P],
    otherTypes: Vector[JavaType] = Vector.empty) extends JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(parameter, body)
}

/** `@Override`, `@SuppressWarnings("unchecked")`: its name and arguments (values, `name = value` pairs, `{…}`). */
private[conversion] final case class JavaAnnotation[P](origin: Origin, name: String, arguments: Vector[JavaExpression[P]]) extends JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = arguments
}

/** A type parameter `T` or `T extends A & B`. */
private[conversion] final case class JavaTypeParameter(name: String, bounds: Vector[JavaType])

private[conversion] enum JavaModifier(val spelling: String) {
  case Public extends JavaModifier("public")
  case Private extends JavaModifier("private")
  case Protected extends JavaModifier("protected")
  case Static extends JavaModifier("static")
  case Final extends JavaModifier("final")
  case Abstract extends JavaModifier("abstract")
  case Synchronized extends JavaModifier("synchronized")
  case Native extends JavaModifier("native")
  case Transient extends JavaModifier("transient")
  case Volatile extends JavaModifier("volatile")
  case Strictfp extends JavaModifier("strictfp")
  case Default extends JavaModifier("default")
  case Sealed extends JavaModifier("sealed")
  case NonSealed extends JavaModifier("non-sealed")
}

private[conversion] object JavaModifier {
  def bySpelling(spelling: String): Option[JavaModifier] = values.find(_.spelling == spelling)

  /** A class's or member's access modifier; without one it is package-private. */
  def visibility(modifiers: Vector[JavaModifier]): BeVisibility =
    if modifiers.contains(Public) then BeVisibility.Public
    else if modifiers.contains(Protected) then BeVisibility.Protected
    else if modifiers.contains(Private) then BeVisibility.Private
    else BeVisibility.Package
}

/** A type as written. */
private[conversion] sealed trait JavaType {
  def spelling: String
}

private[conversion] object JavaType {
  /** `element` with `brackets` array dimensions added, as `[]` written after a declaration's name add them. */
  def arrayOf(element: JavaType, brackets: Int): JavaType = (0 until brackets).foldLeft(element)((inner, _) => ArrayOf(inner))

  enum Primitive(val spelling: String) extends JavaType {
    case Boolean extends Primitive("boolean")
    case Byte extends Primitive("byte")
    case Short extends Primitive("short")
    case Int extends Primitive("int")
    case Long extends Primitive("long")
    case Float extends Primitive("float")
    case Double extends Primitive("double")
    case Char extends Primitive("char")
  }

  case object Void extends JavaType {
    override val spelling = "void"
  }

  case object Text extends JavaType {
    override val spelling = "String"
  }

  /** Any other (possibly qualified) class name, e.g. `Walker` or `java.awt.Color`. */
  final case class Named(name: String) extends JavaType {
    override def spelling: String = name
  }

  /** `List<T>`, `ArrayList<T>`, also qualified; the diamond `ArrayList<>` has no `element`. */
  final case class ListOf(collection: String, element: Option[JavaType]) extends JavaType {
    override def spelling: String = s"$collection<${element.fold("")(_.spelling)}>"
  }

  /** `Set<T>`, `HashSet<T>`, also qualified; the diamond `HashSet<>` has no `element`. */
  final case class SetOf(collection: String, element: Option[JavaType]) extends JavaType {
    override def spelling: String = s"$collection<${element.fold("")(_.spelling)}>"
  }

  /** `Map<K, V>`, `HashMap<K, V>`, also qualified; the diamond `HashMap<>` has no `types`. */
  final case class MapOf(collection: String, types: Option[(JavaType, JavaType)]) extends JavaType {
    override def spelling: String = s"$collection<${types.fold("")((key, value) => s"${key.spelling}, ${value.spelling}")}>"
  }

  final case class ArrayOf(element: JavaType) extends JavaType {
    override def spelling: String = s"${element.spelling}[]"
  }

  /** Any other type with type arguments, e.g. `TreeMap<String, Integer>` or `Map.Entry<K, V>`; `owner` is a generic
    * type it is nested in (`Outer<A>.Inner<B>`).
    */
  final case class Generic(owner: Option[JavaType], name: String, arguments: Vector[JavaType]) extends JavaType {
    override def spelling: String = owner.fold("")(_.spelling + ".") + s"$name<${arguments.map(_.spelling).mkString(", ")}>"
  }

  /** A type argument `?`, `? extends T` (`upper`) or `? super T`. */
  final case class Wildcard(bound: Option[JavaType], upper: Boolean) extends JavaType {
    override def spelling: String = bound.fold("?")(value => s"? ${if upper then "extends" else "super"} ${value.spelling}")
  }
}

// Statements

private[conversion] sealed trait JavaStatement[P] extends JavaAstElement[P] {
  /** Whether this is a comment or an empty statement, which nothing runs. */
  def isTrivia: Boolean = this match {
    case _: JavaComment[P] | _: JavaEmptyStatement[P] => true
    case _ => false
  }
}

/** A `//` comment; `text` is trimmed and excludes the slashes. */
private[conversion] final case class JavaComment[P](origin: Origin, text: String) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** Text the grammar cannot read, up to the next `;` or `}`. */
private[conversion] final case class JavaUnparsable[P](origin: Origin, reason: UnsupportedReason) extends JavaStatement[P] with JavaInEveryPhase[P] with UnparsableAstElement

/** Adjusted only: a statement or declaration without a shared form, e.g. `assert x > 0;` or an interface, with the
  * reason. It keeps the `original` node for tools that show what it declares; steps after it treat it as a leaf.
  */
private[conversion] final case class JavaUnsupportedStatement(origin: Origin, reason: UnsupportedReason, original: JavaStatement[Phase.Normalized])
  extends JavaStatement[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil

  override def asDefinition: Option[StructureDefinition] = original.asDefinition
}

private[conversion] final case class JavaEmptyStatement[P](origin: Origin) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class JavaPackage[P](origin: Origin, name: String) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `import java.util.List;`, `import static java.lang.Math.*;` */
private[conversion] final case class JavaImport[P](origin: Origin, name: String, isStatic: Boolean, importAll: Boolean) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class JavaReturn[P](origin: Origin, value: Option[JavaExpression[P]]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = value.toSeq
}

private[conversion] final case class JavaThrow[P <: UpToNormalized](origin: Origin, value: JavaExpression[P]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** A switch expression's result, `yield 3;`. */
private[conversion] final case class JavaYield[P <: UpToNormalized](origin: Origin, value: JavaExpression[P]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `break;` or `break label;` */
private[conversion] final case class JavaBreak[P <: UpToNormalized](origin: Origin, label: Option[String] = None) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `continue;` or `continue label;` */
private[conversion] final case class JavaContinue[P <: UpToNormalized](origin: Origin, label: Option[String] = None) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `label: statement` */
private[conversion] final case class JavaLabeled[P <: UpToNormalized](origin: Origin, label: String, statement: JavaStatement[P]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(statement)
}

/** `assert condition;` or `assert condition : message;` */
private[conversion] final case class JavaAssert[P <: UpToNormalized](origin: Origin, condition: JavaExpression[P], message: Option[JavaExpression[P]]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = condition +: message.toSeq
}

/** `synchronized (lock) { … }` */
private[conversion] final case class JavaSynchronized[P <: UpToNormalized](origin: Origin, lock: JavaExpression[P], body: JavaBlock[P]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(lock, body)
}

/** A block as a statement: nested in a body, or in a class body an initializer (`static { … }` when `isStatic`). */
private[conversion] final case class JavaBlockStatement[P <: UpToNormalized](origin: Origin, isStatic: Boolean, body: JavaBlock[P]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(body)
}

/** Variables declared in one statement, `int a, b = 2;`: one declaration each, of the same type and modifiers. */
private[conversion] final case class JavaVariableDeclarations[P <: UpToNormalized](origin: Origin, declarations: Vector[JavaVariableDeclaration[P]]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = declarations
}

private[conversion] final case class JavaIf[P](origin: Origin, condition: JavaExpression[P], thenBlock: JavaBlock[P], elseBlock: Option[JavaBlock[P]]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, thenBlock) ++ elseBlock
}

private[conversion] final case class JavaWhile[P](origin: Origin, condition: JavaExpression[P], body: JavaBlock[P]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, body)
}

private[conversion] final case class JavaDoWhile[P <: UpToNormalized](origin: Origin, body: JavaBlock[P], condition: JavaExpression[P]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(body, condition)
}

/** `for (init; condition; update) body`; `init` holds declarations, assignments and expression statements. */
private[conversion] final case class JavaFor[P](origin: Origin, init: Vector[JavaStatement[P]], condition: Option[JavaExpression[P]], update: Vector[JavaExpression[P]],
    body: JavaBlock[P]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = init ++ condition ++ update :+ body
}

/** `for (int value : values) body` */
private[conversion] final case class JavaForEach[P](origin: Origin, variable: JavaVariableDeclaration[P], iterable: JavaExpression[P], body: JavaBlock[P]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(variable, iterable, body)
}

private[conversion] final case class JavaSwitch[P <: UpToNormalized](origin: Origin, selector: JavaExpression[P], cases: Vector[JavaSwitchCase[P]]) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = selector +: cases
}

/** `try { … } catch … finally { … }`, with the declarations or names of try-with-resources in `resources`. */
private[conversion] final case class JavaTry[P <: UpToNormalized](origin: Origin, body: JavaBlock[P], catches: Vector[JavaCatchClause[P]], finallyBlock: Option[JavaBlock[P]],
    resources: Vector[JavaStatement[P]] = Vector.empty) extends JavaStatement[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = (resources ++ (body +: catches)) ++ finallyBlock
}

/** The kind of a type declaration. */
private[conversion] enum JavaTypeKind(val keyword: String) {
  case Class extends JavaTypeKind("class")
  case Interface extends JavaTypeKind("interface")
  case Enum extends JavaTypeKind("enum")
  case Record extends JavaTypeKind("record")
  case AnnotationType extends JavaTypeKind("@interface")
}

/** An enum constant `RED`, `RED(1)` or `RED { … }`. */
private[conversion] final case class JavaEnumConstant[P](origin: Origin, name: String, arguments: Vector[JavaExpression[P]], body: Option[JavaBlock[P]],
    annotations: Vector[JavaAnnotation[P]] = Vector.empty) extends JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = annotations ++ arguments ++ body
}

/** A class, interface, enum, record or annotation type (`kind`). An interface may extend several types; a record's
  * `components` are its header's parameters, an enum's `constants` precede its members.
  */
private[conversion] final case class JavaClassDef[P](origin: Origin, name: String, modifiers: Vector[JavaModifier], extendsTypes: Vector[JavaType],
    implementsTypes: Vector[JavaType], body: JavaBlock[P], kind: JavaTypeKind = JavaTypeKind.Class,
    typeParameters: Vector[JavaTypeParameter] = Vector.empty, permits: Vector[JavaType] = Vector.empty,
    components: Vector[JavaVariableDeclaration[P]] = Vector.empty, constants: Vector[JavaEnumConstant[P]] = Vector.empty,
    annotations: Vector[JavaAnnotation[P]] = Vector.empty) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = (annotations ++ components ++ constants) :+ body

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))

  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)

  def members: Vector[JavaStatement[P]] = body.statements

  /** The class a class extends. */
  def superclass: Option[String] = extendsTypes.headOption.map(_.spelling)
}

/** A method, or a constructor (no `returnType`); an abstract or interface method has no `body`. Its span includes its
  * annotations; `signature` spans its header after the annotations written before it, from its first modifier (or
  * type parameters, type or name) to the end of its parameters or `throws` clause, where its name is written.
  * `bracketsAfterName` counts `[]` after the parameters (`int values()[]`); an annotation type's member may have a
  * `defaultValue`; a record's compact constructor has no parameter list (`compact`).
  */
private[conversion] final case class JavaMethodDef[P](origin: Origin, name: String, modifiers: Vector[JavaModifier], returnType: Option[JavaType],
    parameters: Vector[JavaVariableDeclaration[P]], body: Option[JavaBlock[P]], signature: SourceSpan,
    typeParameters: Vector[JavaTypeParameter] = Vector.empty,
    throws: Vector[JavaType] = Vector.empty, annotations: Vector[JavaAnnotation[P]] = Vector.empty, bracketsAfterName: Int = 0,
    defaultValue: Option[JavaExpression[P]] = None, compact: Boolean = false) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = (annotations ++ parameters ++ defaultValue) ++ body

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))

  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)

  def isConstructor: Boolean = returnType.isEmpty

  /** The statements of the body; none without one. */
  def statements: Vector[JavaStatement[P]] = body.fold(Vector.empty)(_.statements)
}

/** A field, local, parameter or loop variable, e.g. `private int count = 0;`, with its name written at `nameSpan`. A
  * parameter may be `varargs` (`String... rest`); `bracketsAfterName` counts `[]` after the name (`int values[]`).
  */
private[conversion] final case class JavaVariableDeclaration[P](origin: Origin, name: String, nameSpan: SourceSpan, javaType: JavaType, value: Option[JavaExpression[P]],
    modifiers: Vector[JavaModifier] = Vector.empty, annotations: Vector[JavaAnnotation[P]] = Vector.empty, varargs: Boolean = false,
    bracketsAfterName: Int = 0) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = annotations ++ value.toSeq

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))

  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
}

/** `target = value;`, or `target op= value;` with `operator`. */
private[conversion] final case class JavaAssignment[P](origin: Origin, target: JavaExpression[P], value: JavaExpression[P]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** Parsed only: `target op= value`; normalizing expands it ([[JavaNarrowed]] keeps Java's narrowing where it matters). */
private[conversion] final case class JavaCompoundAssignment(origin: Origin, target: JavaExpression[Phase.Parsed], operator: JavaBinaryOperator,
    value: JavaExpression[Phase.Parsed]) extends JavaStatement[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** An expression used as a statement, e.g. `forward(10);` or `i++;`. */
private[conversion] final case class JavaExpressionStatement[P](origin: Origin, expression: JavaExpression[P]) extends JavaStatement[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

// Expressions

private[conversion] sealed trait JavaExpression[P] extends JavaAstElement[P]

/** Adjusted only: an expression without a shared form, with the reason and the `original` node; a leaf. */
private[conversion] final case class JavaUnsupportedExpression(origin: Origin, reason: UnsupportedReason, original: JavaExpression[Phase.Normalized])
  extends JavaExpression[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

/** Normalized only: an expression that needs Java's type `char`, which has no shared form, where its variable
  * became a text ([[JavaCharacters]]); a leaf, which adjusting reports ([[JavaUnsupported]]).
  */
private[conversion] final case class JavaCharValue(origin: Origin, value: JavaExpression[Phase.Normalized])
  extends JavaExpression[Phase.Normalized] with JavaUpToNormalizedNode[Phase.Normalized] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] enum JavaLiteralKind {
  /** A plain decimal whole number, e.g. `12`. */
  case Integer
  /** A plain decimal with a fraction, e.g. `1.5`. */
  case Decimal
  /** A string literal, as written with its quotes. */
  case Text
  /** A character literal `'a'`, as written with its quotes. */
  case Character
  case Boolean
  case Null
  /** A number outside the shared numeric range, as written. */
  case OutOfRange
}

private[conversion] final case class JavaLiteral[P](origin: Origin, kind: JavaLiteralKind, raw: String) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class JavaName[P](origin: Origin, name: String) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class JavaThis[P](origin: Origin) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class JavaFieldAccess[P](origin: Origin, receiver: JavaExpression[P], name: String) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(receiver)
}

/** `name(…)` or `receiver.name(…)`, with explicit `typeArguments` (`Collections.<String>emptyList()`); `calleeSpan`
  * covers `receiver.name` or `name`.
  */
private[conversion] final case class JavaMethodCall[P](origin: Origin, receiver: Option[JavaExpression[P]], name: String, arguments: Vector[JavaExpression[P]],
    calleeSpan: SourceSpan, typeArguments: Vector[JavaType] = Vector.empty) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = receiver.toSeq ++ arguments
}

/** A call of a computed value, e.g. `make()(x)`. */
private[conversion] final case class JavaCallOnValue[P <: UpToNormalized](origin: Origin, callee: JavaExpression[P], arguments: Vector[JavaExpression[P]]) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = callee +: arguments
}

private[conversion] final case class JavaSubscript[P](origin: Origin, receiver: JavaExpression[P], index: JavaExpression[P]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(receiver, index)
}

/** `new Walker(…)`, `new ArrayList<>(…)`, or an anonymous class `new Runnable() { … }` with its `body`. */
private[conversion] final case class JavaNew[P](origin: Origin, javaType: JavaType, arguments: Vector[JavaExpression[P]], body: Option[JavaBlock[P]] = None)
  extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = arguments ++ body
}

/** `super`, as the receiver of a member (`super.draw()`) */
private[conversion] final case class JavaSuper[P](origin: Origin) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** A constructor calling another one: `this(…)`, or `super(…)` when `ofSuperclass`. */
private[conversion] final case class JavaConstructorCall[P](origin: Origin, ofSuperclass: Boolean, arguments: Vector[JavaExpression[P]]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = arguments
}

/** `String.class`, `void.class` */
private[conversion] final case class JavaClassLiteral[P <: UpToNormalized](origin: Origin, javaType: JavaType) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `Outer.this` */
private[conversion] final case class JavaQualifiedThis[P <: UpToNormalized](origin: Origin, qualifier: String) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** A pattern: a type with an optional variable (`String s`, `final Point p`), or a record pattern (`Point(int x, var y)`). */
private[conversion] sealed trait JavaPattern[P] extends JavaAstElement[P]

private[conversion] final case class JavaTypePattern[P <: UpToNormalized](origin: Origin, javaType: JavaType, variable: Option[String]) extends JavaPattern[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class JavaRecordPattern[P <: UpToNormalized](origin: Origin, javaType: JavaType, components: Vector[JavaPattern[P]]) extends JavaPattern[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = components
}

/** `value instanceof Type` or `value instanceof Type name`, with the type in `pattern`. */
private[conversion] final case class JavaInstanceOf[P <: UpToNormalized](origin: Origin, value: JavaExpression[P], pattern: JavaPattern[P]) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value, pattern)
}

/** A switch label that is a pattern (`case Circle c when c.r > 0`), or `default` among case labels (`case null, default`). */
private[conversion] final case class JavaPatternLabel[P <: UpToNormalized](origin: Origin, pattern: Option[JavaPattern[P]], guard: Option[JavaExpression[P]]) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = pattern.toSeq ++ guard
}

/** `new int[3][]` or `new int[] {1, 2}`: `dimensions` are the sized ones; `elementType` includes the unsized ones. */
private[conversion] final case class JavaArrayCreation[P](origin: Origin, elementType: JavaType, dimensions: Vector[JavaExpression[P]],
    initializer: Option[JavaArrayInitializer[P]]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = dimensions ++ initializer
}

/** `{1, 2}` */
private[conversion] final case class JavaArrayInitializer[P](origin: Origin, values: Vector[JavaExpression[P]]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = values
}

/** An assignment used as a value, e.g. `(count = next())`, or a counting loop's update `i = i + 1`. */
private[conversion] final case class JavaAssignmentExpression[P](origin: Origin, target: JavaExpression[P], value: JavaExpression[P]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** Parsed only: `target op= value` used as a value or a loop's update; normalizing expands it. */
private[conversion] final case class JavaCompoundAssignmentExpression(origin: Origin, target: JavaExpression[Phase.Parsed], operator: JavaBinaryOperator,
    value: JavaExpression[Phase.Parsed]) extends JavaExpression[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** From Normalized on: `value` converted to its target's type, Java's implicit narrowing of `x /= y` and `x %= y`
  * (`x = (int) (x / y)` for an `int x`); the lowering resolves it from the operands' widths.
  */
private[conversion] final case class JavaNarrowed[P <: FromNormalized](origin: Origin, value: JavaExpression[P]) extends JavaExpression[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `x -> x + 1`, each parameter with the span of its name; an expression body is a block of one expression statement. */
private[conversion] final case class JavaLambda[P <: UpToNormalized](origin: Origin, parameters: Vector[(String, SourceSpan)], body: JavaBlock[P]) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(body)
}

private[conversion] final case class JavaSwitchExpression[P <: UpToNormalized](origin: Origin, selector: JavaExpression[P], cases: Vector[JavaSwitchCase[P]]) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = selector +: cases
}

/** `System.out::println`, or `int[]::new` (a type receiver). */
private[conversion] final case class JavaMethodReference[P <: UpToNormalized](origin: Origin, receiver: Either[JavaType, JavaExpression[P]], name: String) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = receiver.toSeq
}

private[conversion] final case class JavaConditional[P <: UpToNormalized](origin: Origin, condition: JavaExpression[P], whenTrue: JavaExpression[P], whenFalse: JavaExpression[P])
  extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, whenTrue, whenFalse)
}

private[conversion] enum JavaBinaryOperator(val symbol: String) {
  case Or extends JavaBinaryOperator("||")
  case And extends JavaBinaryOperator("&&")
  case BitOr extends JavaBinaryOperator("|")
  case BitXor extends JavaBinaryOperator("^")
  case BitAnd extends JavaBinaryOperator("&")
  case Equal extends JavaBinaryOperator("==")
  case NotEqual extends JavaBinaryOperator("!=")
  case Less extends JavaBinaryOperator("<")
  case LessEqual extends JavaBinaryOperator("<=")
  case Greater extends JavaBinaryOperator(">")
  case GreaterEqual extends JavaBinaryOperator(">=")
  case ShiftLeft extends JavaBinaryOperator("<<")
  case ShiftRight extends JavaBinaryOperator(">>")
  case UnsignedShiftRight extends JavaBinaryOperator(">>>")
  case Plus extends JavaBinaryOperator("+")
  case Minus extends JavaBinaryOperator("-")
  case Times extends JavaBinaryOperator("*")
  case Divide extends JavaBinaryOperator("/")
  case Remainder extends JavaBinaryOperator("%")
}

private[conversion] object JavaBinaryOperator {
  def bySymbol(symbol: String): JavaBinaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Java operator $symbol"))

  /** The operator of a compound assignment `op=`, or none for `=`. */
  def ofAssignment(symbol: String): Option[JavaBinaryOperator] = Option.when(symbol != "=")(bySymbol(symbol.dropRight(1)))
}

private[conversion] final case class JavaBinary[P](origin: Origin, left: JavaExpression[P], operator: JavaBinaryOperator, right: JavaExpression[P]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

private[conversion] enum JavaUnaryOperator(val symbol: String) {
  case Not extends JavaUnaryOperator("!")
  case Negate extends JavaUnaryOperator("-")
  case Plus extends JavaUnaryOperator("+")
  case Complement extends JavaUnaryOperator("~")
}

private[conversion] object JavaUnaryOperator {
  def bySymbol(symbol: String): JavaUnaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Java operator $symbol"))
}

private[conversion] final case class JavaUnary[P](origin: Origin, operator: JavaUnaryOperator, operand: JavaExpression[P]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `i++`, `--i` */
private[conversion] final case class JavaUpdate[P <: UpToNormalized](origin: Origin, operand: JavaExpression[P], increment: Boolean, prefix: Boolean) extends JavaExpression[P] with JavaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

private[conversion] final case class JavaCast[P](origin: Origin, javaType: JavaType, operand: JavaExpression[P]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

private[conversion] final case class JavaParenthesized[P](origin: Origin, expression: JavaExpression[P]) extends JavaExpression[P] with JavaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}
