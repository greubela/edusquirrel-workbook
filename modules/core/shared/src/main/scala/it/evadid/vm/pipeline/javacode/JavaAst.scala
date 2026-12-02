package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.pipeline.parsed.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}

/** Module 2: Java's syntax tree. Every node has its span in its module; names, literals and types keep their
  * spelling, operators and modifiers are enumerations. The tree is sealed, so matches over it are checked for
  * exhaustiveness. It holds the program as written, also what has no shared form (interfaces, generics, annotations,
  * `instanceof`, …); only unreadable text is a node of its own, [[JavaUnparsable]]. The adjusting step
  * ([[AdjustJavaUnsupported]]) replaces what has no shared form by [[JavaUnsupportedStatement]] and
  * [[JavaUnsupportedExpression]], which keep the node they replace; the grammar never builds them.
  */
sealed trait JavaAstElement extends ParsedAstElement {
  override def underlyingLanguage: ProgrammingLanguage = AppLanguage.Java
}

/** One module's tree: a class with its package and imports, or loose code. */
final case class JavaCompilationUnit(span: SourceSpan, statements: Vector[JavaStatement]) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = statements
}

/** Statements in braces, or the single statement of an unbraced body. */
final case class JavaBlock(span: SourceSpan, statements: Vector[JavaStatement]) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = statements
}

/** One switch branch: its labels (none for `default`) and its statements. */
final case class JavaSwitchCase(span: SourceSpan, labels: Vector[JavaExpression], body: JavaBlock) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = labels :+ body
}

/** `catch (A e)`, or `catch (A | B e)` with the further types in `otherTypes`. */
final case class JavaCatchClause(span: SourceSpan, parameter: JavaVariableDeclaration, body: JavaBlock,
    otherTypes: Vector[JavaType] = Vector.empty) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = Seq(parameter, body)
}

/** `@Override`, `@SuppressWarnings("unchecked")`: its name and arguments (values, `name = value` pairs, `{…}`). */
final case class JavaAnnotation(span: SourceSpan, name: String, arguments: Vector[JavaExpression]) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = arguments
}

/** A type parameter `T` or `T extends A & B`. */
final case class JavaTypeParameter(name: String, bounds: Vector[JavaType])

enum JavaModifier(val spelling: String) {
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

object JavaModifier {
  def bySpelling(spelling: String): Option[JavaModifier] = values.find(_.spelling == spelling)
}

/** A type as written. */
sealed trait JavaType {
  def spelling: String
}

object JavaType {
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

sealed trait JavaStatement extends JavaAstElement

/** A `//` comment; `text` is trimmed and excludes the slashes. */
final case class JavaComment(span: SourceSpan, text: String) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** Text the grammar cannot read, up to the next `;` or `}`. */
final case class JavaUnparsable(span: SourceSpan, reason: String) extends JavaStatement with UnparsableAstElement

/** Adjusted only: a statement or declaration without a shared form, e.g. `assert x > 0;` or an interface, with the
  * reason. It keeps the `original` node for tools that show what it declares; steps after it treat it as a leaf.
  */
final case class JavaUnsupportedStatement(span: SourceSpan, reason: String, original: JavaStatement)
    extends JavaStatement with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
  override def asDefinition: Option[StructureDefinition] = original.asDefinition
}

final case class JavaEmptyStatement(span: SourceSpan) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaPackage(span: SourceSpan, name: String) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `import java.util.List;`, `import static java.lang.Math.*;` */
final case class JavaImport(span: SourceSpan, name: String, isStatic: Boolean, importAll: Boolean) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaReturn(span: SourceSpan, value: Option[JavaExpression]) extends JavaStatement {
  override def children: Seq[GenericAstElement] = value.toSeq
}

final case class JavaThrow(span: SourceSpan, value: JavaExpression) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** A switch expression's result, `yield 3;`. */
final case class JavaYield(span: SourceSpan, value: JavaExpression) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `break;` or `break label;` */
final case class JavaBreak(span: SourceSpan, label: Option[String] = None) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `continue;` or `continue label;` */
final case class JavaContinue(span: SourceSpan, label: Option[String] = None) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `label: statement` */
final case class JavaLabeled(span: SourceSpan, label: String, statement: JavaStatement) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(statement)
}

/** `assert condition;` or `assert condition : message;` */
final case class JavaAssert(span: SourceSpan, condition: JavaExpression, message: Option[JavaExpression]) extends JavaStatement {
  override def children: Seq[GenericAstElement] = condition +: message.toSeq
}

/** `synchronized (lock) { … }` */
final case class JavaSynchronized(span: SourceSpan, lock: JavaExpression, body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(lock, body)
}

/** A block as a statement: nested in a body, or in a class body an initializer (`static { … }` when `isStatic`). */
final case class JavaBlockStatement(span: SourceSpan, isStatic: Boolean, body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(body)
}

/** Variables declared in one statement, `int a, b = 2;`: one declaration each, of the same type and modifiers. */
final case class JavaVariableDeclarations(span: SourceSpan, declarations: Vector[JavaVariableDeclaration]) extends JavaStatement {
  override def children: Seq[GenericAstElement] = declarations
}

final case class JavaIf(span: SourceSpan, condition: JavaExpression, thenBlock: JavaBlock, elseBlock: Option[JavaBlock]) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(condition, thenBlock) ++ elseBlock
}

final case class JavaWhile(span: SourceSpan, condition: JavaExpression, body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(condition, body)
}

final case class JavaDoWhile(span: SourceSpan, body: JavaBlock, condition: JavaExpression) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(body, condition)
}

/** `for (init; condition; update) body`; `init` holds declarations, assignments and expression statements. */
final case class JavaFor(span: SourceSpan, init: Vector[JavaStatement], condition: Option[JavaExpression], update: Vector[JavaExpression],
    body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = init ++ condition ++ update :+ body
}

/** `for (int value : values) body` */
final case class JavaForEach(span: SourceSpan, variable: JavaVariableDeclaration, iterable: JavaExpression, body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(variable, iterable, body)
}

final case class JavaSwitch(span: SourceSpan, selector: JavaExpression, cases: Vector[JavaSwitchCase]) extends JavaStatement {
  override def children: Seq[GenericAstElement] = selector +: cases
}

/** `try { … } catch … finally { … }`, with the declarations or names of try-with-resources in `resources`. */
final case class JavaTry(span: SourceSpan, body: JavaBlock, catches: Vector[JavaCatchClause], finallyBlock: Option[JavaBlock],
    resources: Vector[JavaStatement] = Vector.empty) extends JavaStatement {
  override def children: Seq[GenericAstElement] = (resources ++ (body +: catches)) ++ finallyBlock
}

/** The kind of a type declaration. */
enum JavaTypeKind(val keyword: String) {
  case Class extends JavaTypeKind("class")
  case Interface extends JavaTypeKind("interface")
  case Enum extends JavaTypeKind("enum")
  case Record extends JavaTypeKind("record")
  case AnnotationType extends JavaTypeKind("@interface")
}

/** An enum constant `RED`, `RED(1)` or `RED { … }`. */
final case class JavaEnumConstant(span: SourceSpan, name: String, arguments: Vector[JavaExpression], body: Option[JavaBlock],
    annotations: Vector[JavaAnnotation] = Vector.empty) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = annotations ++ arguments ++ body
}

/** A class, interface, enum, record or annotation type (`kind`). An interface may extend several types; a record's
  * `components` are its header's parameters, an enum's `constants` precede its members.
  */
final case class JavaClassDef(span: SourceSpan, name: String, modifiers: Vector[JavaModifier], extendsTypes: Vector[JavaType],
    implementsTypes: Vector[JavaType], body: JavaBlock, kind: JavaTypeKind = JavaTypeKind.Class,
    typeParameters: Vector[JavaTypeParameter] = Vector.empty, permits: Vector[JavaType] = Vector.empty,
    components: Vector[JavaVariableDeclaration] = Vector.empty, constants: Vector[JavaEnumConstant] = Vector.empty,
    annotations: Vector[JavaAnnotation] = Vector.empty) extends JavaStatement {
  override def children: Seq[GenericAstElement] = (annotations ++ components ++ constants) :+ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
  def members: Vector[JavaStatement] = body.statements
}

/** A method, or a constructor (no `returnType`); an abstract or interface method has no `body`. `bracketsAfterName`
  * counts `[]` after the parameters (`int values()[]`); an annotation type's member may have a `defaultValue`; a
  * record's compact constructor has no parameter list (`compact`).
  */
final case class JavaMethodDef(span: SourceSpan, name: String, modifiers: Vector[JavaModifier], returnType: Option[JavaType],
    parameters: Vector[JavaVariableDeclaration], body: Option[JavaBlock], typeParameters: Vector[JavaTypeParameter] = Vector.empty,
    throws: Vector[JavaType] = Vector.empty, annotations: Vector[JavaAnnotation] = Vector.empty, bracketsAfterName: Int = 0,
    defaultValue: Option[JavaExpression] = None, compact: Boolean = false) extends JavaStatement {
  override def children: Seq[GenericAstElement] = (annotations ++ parameters ++ defaultValue) ++ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
  def isConstructor: Boolean = returnType.isEmpty
  /** The statements of the body; none without one. */
  def statements: Vector[JavaStatement] = body.fold(Vector.empty)(_.statements)
}

/** A field, local, parameter or loop variable, e.g. `private int count = 0;`. A parameter may be `varargs`
  * (`String... rest`); `bracketsAfterName` counts `[]` after the name (`int values[]`).
  */
final case class JavaVariableDeclaration(span: SourceSpan, name: String, javaType: JavaType, value: Option[JavaExpression],
    modifiers: Vector[JavaModifier] = Vector.empty, annotations: Vector[JavaAnnotation] = Vector.empty, varargs: Boolean = false,
    bracketsAfterName: Int = 0) extends JavaStatement {
  override def children: Seq[GenericAstElement] = annotations ++ value.toSeq
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
}

/** `target = value;`, or `target op= value;` with `operator`. */
final case class JavaAssignment(span: SourceSpan, target: JavaExpression, operator: Option[JavaBinaryOperator], value: JavaExpression)
    extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** An expression used as a statement, e.g. `forward(10);` or `i++;`. */
final case class JavaExpressionStatement(span: SourceSpan, expression: JavaExpression) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

// Expressions

sealed trait JavaExpression extends JavaAstElement

/** Adjusted only: an expression without a shared form, with the reason and the `original` node; a leaf. */
final case class JavaUnsupportedExpression(span: SourceSpan, reason: String, original: JavaExpression)
    extends JavaExpression with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

enum JavaLiteralKind {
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

final case class JavaLiteral(span: SourceSpan, kind: JavaLiteralKind, raw: String) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaName(span: SourceSpan, name: String) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaThis(span: SourceSpan) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaFieldAccess(span: SourceSpan, receiver: JavaExpression, name: String) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(receiver)
}

/** `name(…)` or `receiver.name(…)`, with explicit `typeArguments` (`Collections.<String>emptyList()`); `calleeSpan`
  * covers `receiver.name` or `name`.
  */
final case class JavaMethodCall(span: SourceSpan, receiver: Option[JavaExpression], name: String, arguments: Vector[JavaExpression],
    calleeSpan: SourceSpan, typeArguments: Vector[JavaType] = Vector.empty) extends JavaExpression {
  override def children: Seq[GenericAstElement] = receiver.toSeq ++ arguments
}

/** A call of a computed value, e.g. `make()(x)`. */
final case class JavaCallOnValue(span: SourceSpan, callee: JavaExpression, arguments: Vector[JavaExpression]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = callee +: arguments
}

final case class JavaSubscript(span: SourceSpan, receiver: JavaExpression, index: JavaExpression) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(receiver, index)
}

/** `new Walker(…)`, `new ArrayList<>(…)`, or an anonymous class `new Runnable() { … }` with its `body`. */
final case class JavaNew(span: SourceSpan, javaType: JavaType, arguments: Vector[JavaExpression], body: Option[JavaBlock] = None)
    extends JavaExpression {
  override def children: Seq[GenericAstElement] = arguments ++ body
}

/** `super`, as the receiver of a member (`super.draw()`) */
final case class JavaSuper(span: SourceSpan) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Nil
}

/** A constructor calling another one: `this(…)`, or `super(…)` when `ofSuperclass`. */
final case class JavaConstructorCall(span: SourceSpan, ofSuperclass: Boolean, arguments: Vector[JavaExpression]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = arguments
}

/** `String.class`, `void.class` */
final case class JavaClassLiteral(span: SourceSpan, javaType: JavaType) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Nil
}

/** `Outer.this` */
final case class JavaQualifiedThis(span: SourceSpan, qualifier: String) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Nil
}

/** A pattern: a type with an optional variable (`String s`, `final Point p`), or a record pattern (`Point(int x, var y)`). */
sealed trait JavaPattern extends JavaAstElement

final case class JavaTypePattern(span: SourceSpan, javaType: JavaType, variable: Option[String]) extends JavaPattern {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaRecordPattern(span: SourceSpan, javaType: JavaType, components: Vector[JavaPattern]) extends JavaPattern {
  override def children: Seq[GenericAstElement] = components
}

/** `value instanceof Type` or `value instanceof Type name`, with the type in `pattern`. */
final case class JavaInstanceOf(span: SourceSpan, value: JavaExpression, pattern: JavaPattern) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(value, pattern)
}

/** A switch label that is a pattern (`case Circle c when c.r > 0`), or `default` among case labels (`case null, default`). */
final case class JavaPatternLabel(span: SourceSpan, pattern: Option[JavaPattern], guard: Option[JavaExpression]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = pattern.toSeq ++ guard
}

/** `new int[3][]` or `new int[] {1, 2}`: `dimensions` are the sized ones; `elementType` includes the unsized ones. */
final case class JavaArrayCreation(span: SourceSpan, elementType: JavaType, dimensions: Vector[JavaExpression],
    initializer: Option[JavaArrayInitializer]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = dimensions ++ initializer
}

/** `{1, 2}` */
final case class JavaArrayInitializer(span: SourceSpan, values: Vector[JavaExpression]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = values
}

/** An assignment used as a value, e.g. `(count = next())`. */
final case class JavaAssignmentExpression(span: SourceSpan, target: JavaExpression, operator: Option[JavaBinaryOperator], value: JavaExpression)
    extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** `x -> x + 1`; an expression body is a block of one expression statement. */
final case class JavaLambda(span: SourceSpan, parameters: Vector[String], body: JavaBlock) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(body)
}

final case class JavaSwitchExpression(span: SourceSpan, selector: JavaExpression, cases: Vector[JavaSwitchCase]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = selector +: cases
}

/** `System.out::println`, or `int[]::new` (a type receiver). */
final case class JavaMethodReference(span: SourceSpan, receiver: Either[JavaType, JavaExpression], name: String) extends JavaExpression {
  override def children: Seq[GenericAstElement] = receiver.toSeq
}

final case class JavaConditional(span: SourceSpan, condition: JavaExpression, whenTrue: JavaExpression, whenFalse: JavaExpression)
    extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(condition, whenTrue, whenFalse)
}

enum JavaBinaryOperator(val symbol: String) {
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

object JavaBinaryOperator {
  def bySymbol(symbol: String): JavaBinaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Java operator $symbol"))

  /** The operator of a compound assignment `op=`, or none for `=`. */
  def ofAssignment(symbol: String): Option[JavaBinaryOperator] = Option.when(symbol != "=")(bySymbol(symbol.dropRight(1)))
}

final case class JavaBinary(span: SourceSpan, left: JavaExpression, operator: JavaBinaryOperator, right: JavaExpression) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

enum JavaUnaryOperator(val symbol: String) {
  case Not extends JavaUnaryOperator("!")
  case Negate extends JavaUnaryOperator("-")
  case Plus extends JavaUnaryOperator("+")
  case Complement extends JavaUnaryOperator("~")
}

object JavaUnaryOperator {
  def bySymbol(symbol: String): JavaUnaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Java operator $symbol"))
}

final case class JavaUnary(span: SourceSpan, operator: JavaUnaryOperator, operand: JavaExpression) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `i++`, `--i` */
final case class JavaUpdate(span: SourceSpan, operand: JavaExpression, increment: Boolean, prefix: Boolean) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

final case class JavaCast(span: SourceSpan, javaType: JavaType, operand: JavaExpression) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

final case class JavaParenthesized(span: SourceSpan, expression: JavaExpression) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(expression)
}
