package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{Declaration, GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.pipeline.parsed.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}

/** Module 2: Java's syntax tree. Every node has its span in its module; names, literals and types keep their
  * spelling, operators and modifiers are enumerations. The tree is sealed, so matches over it are checked for
  * exhaustiveness. Valid Java without a shared form is kept as unsupported nodes with a reason, unreadable text as
  * unparsable nodes.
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

final case class JavaCatchClause(span: SourceSpan, parameter: JavaVariableDeclaration, body: JavaBlock) extends JavaAstElement {
  override def children: Seq[GenericAstElement] = Seq(parameter, body)
}

enum JavaModifier(val spelling: String) {
  case Public extends JavaModifier("public")
  case Private extends JavaModifier("private")
  case Protected extends JavaModifier("protected")
  case Static extends JavaModifier("static")
  case Final extends JavaModifier("final")
  case Abstract extends JavaModifier("abstract")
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
}

// Statements

sealed trait JavaStatement extends JavaAstElement

/** A `//` comment; `text` is trimmed and excludes the slashes. */
final case class JavaComment(span: SourceSpan, text: String) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** Text the grammar cannot read, up to the next `;` or `}`. */
final case class JavaUnparsable(span: SourceSpan, reason: String) extends JavaStatement with UnparsableAstElement

/** Valid Java without a shared form, e.g. `assert x > 0;` or an interface. A declaration keeps its `outline` for tools
  * that show a program's structure (UML diagrams); transformations treat it as unsupported.
  */
final case class JavaUnsupportedStatement(span: SourceSpan, reason: String, outline: Option[JavaDeclarationOutline] = None)
    extends JavaStatement with UnsupportedAstElement {
  override def declarations: Vector[Declaration] = JavaDeclarations.of(this)
  override def children: Seq[GenericAstElement] = Nil
}

/** What an unsupported declaration declares, as far as it is read; types the tree has no form for keep their text. */
sealed trait JavaDeclarationOutline

object JavaDeclarationOutline {
  /** A `class`, `interface`, `enum` or `record` (`keyword`); `members` are its body's statements when they can be read. */
  final case class TypeDeclaration(keyword: String, name: String, modifiers: Vector[JavaModifier], extendsTypes: Vector[String],
      implementsTypes: Vector[String], members: Vector[JavaStatement]) extends JavaDeclarationOutline

  /** A method, or a constructor (no `returnType`); a varargs parameter's type ends with `...`. */
  final case class Method(name: String, modifiers: Vector[JavaModifier], returnType: Option[String], parameters: Vector[Parameter],
      hasBody: Boolean) extends JavaDeclarationOutline

  final case class Parameter(name: String, typeText: String)

  /** Fields declared in one statement, e.g. `int a, b;` or `Map<String, Integer> scores;`. */
  final case class Fields(modifiers: Vector[JavaModifier], typeText: String, names: Vector[String]) extends JavaDeclarationOutline

  /** An annotated declaration: the statement after its annotations. */
  final case class Annotated(declaration: JavaStatement) extends JavaDeclarationOutline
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

final case class JavaBreak(span: SourceSpan) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
}

final case class JavaContinue(span: SourceSpan) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Nil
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

final case class JavaTry(span: SourceSpan, body: JavaBlock, catches: Vector[JavaCatchClause], finallyBlock: Option[JavaBlock]) extends JavaStatement {
  override def children: Seq[GenericAstElement] = (body +: catches) ++ finallyBlock
}

final case class JavaClassDef(span: SourceSpan, name: String, modifiers: Vector[JavaModifier], extendsType: Option[JavaType],
    implementsTypes: Vector[JavaType], body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = Seq(body)
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))
  override def declarations: Vector[Declaration] = JavaDeclarations.of(this)
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
  def members: Vector[JavaStatement] = body.statements
}

/** A method, or a constructor (no `returnType`). */
final case class JavaMethodDef(span: SourceSpan, name: String, modifiers: Vector[JavaModifier], returnType: Option[JavaType],
    parameters: Vector[JavaVariableDeclaration], body: JavaBlock) extends JavaStatement {
  override def children: Seq[GenericAstElement] = parameters :+ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))
  override def declarations: Vector[Declaration] = JavaDeclarations.of(this)
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
  def isConstructor: Boolean = returnType.isEmpty
}

/** A field, local, parameter or loop variable, e.g. `private int count = 0;`. */
final case class JavaVariableDeclaration(span: SourceSpan, name: String, javaType: JavaType, value: Option[JavaExpression],
    modifiers: Vector[JavaModifier] = Vector.empty) extends JavaStatement {
  override def children: Seq[GenericAstElement] = value.toSeq
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))
  override def declarations: Vector[Declaration] = JavaDeclarations.of(this)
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

final case class JavaUnsupportedExpression(span: SourceSpan, reason: String) extends JavaExpression with UnsupportedAstElement {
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

/** `name(…)` or `receiver.name(…)`; `calleeSpan` covers `receiver.name` or `name`. */
final case class JavaMethodCall(span: SourceSpan, receiver: Option[JavaExpression], name: String, arguments: Vector[JavaExpression],
    calleeSpan: SourceSpan) extends JavaExpression {
  override def children: Seq[GenericAstElement] = receiver.toSeq ++ arguments
}

/** A call of a computed value, e.g. `make()(x)`. */
final case class JavaCallOnValue(span: SourceSpan, callee: JavaExpression, arguments: Vector[JavaExpression]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = callee +: arguments
}

final case class JavaSubscript(span: SourceSpan, receiver: JavaExpression, index: JavaExpression) extends JavaExpression {
  override def children: Seq[GenericAstElement] = Seq(receiver, index)
}

/** `new Walker(…)`, `new ArrayList<>(…)`. */
final case class JavaNew(span: SourceSpan, javaType: JavaType, arguments: Vector[JavaExpression]) extends JavaExpression {
  override def children: Seq[GenericAstElement] = arguments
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
