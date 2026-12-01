package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.pipeline.parsed.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}

/** Module 2: Python's syntax tree, for reading and (later) writing. Every node has its span in its module (offsets of
  * the text as written, before [[PythonSourceText]]'s normalization); names and literals keep their spelling,
  * operators are enumerations and literal kinds are typed. The tree is sealed, so matches over it are checked for
  * exhaustiveness. Valid Python without a shared form is kept as unsupported nodes with a reason, unreadable lines as
  * unparsable nodes.
  */
sealed trait PythonAstElement extends ParsedAstElement {
  override def underlyingLanguage: ProgrammingLanguage = AppLanguage.Python
}

/** One module's tree: a whole Python file. */
final case class PythonModule(span: SourceSpan, statements: Vector[PythonStatement]) extends PythonAstElement {
  override def children: Seq[GenericAstElement] = statements
}

/** The indented statements of a compound statement, or the simple statements after its `:` on the same line. */
final case class PythonBlock(span: SourceSpan, statements: Vector[PythonStatement]) extends PythonAstElement {
  override def children: Seq[GenericAstElement] = statements
}

/** A parameter as written, e.g. `size: int = 3`. */
final case class PythonParameter(span: SourceSpan, name: String, typeHint: Option[PythonTypeHint], default: Option[PythonExpression])
    extends PythonAstElement {
  override def children: Seq[GenericAstElement] = default.toSeq
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))
}

/** `except ValueError as error:`; `isGroup` for `except*`. */
final case class PythonExceptHandler(span: SourceSpan, exception: Option[PythonExpression], name: Option[String], isGroup: Boolean,
    body: PythonBlock) extends PythonAstElement {
  override def children: Seq[GenericAstElement] = exception.toSeq :+ body
}

/** A type hint as written; not a node of its own. */
sealed trait PythonTypeHint {
  def spelling: String
}

object PythonTypeHint {
  enum Builtin(val spelling: String) extends PythonTypeHint {
    case Integer extends Builtin("int")
    case Float extends Builtin("float")
    case Text extends Builtin("str")
    case Boolean extends Builtin("bool")
    case NoneType extends Builtin("None")
    case AnyValue extends Builtin("Any")
  }

  final case class ListOf(element: PythonTypeHint) extends PythonTypeHint {
    override def spelling: String = s"list[${element.spelling}]"
  }

  /** `ClassVar[T]`: a class attribute that is the class's own (static) variable. */
  final case class ClassVar(element: PythonTypeHint) extends PythonTypeHint {
    override def spelling: String = s"ClassVar[${element.spelling}]"
  }

  final case class ArrayOf(element: PythonTypeHint) extends PythonTypeHint {
    override def spelling: String = s"array[${element.spelling}]"
  }

  final case class SetOf(element: PythonTypeHint) extends PythonTypeHint {
    override def spelling: String = s"set[${element.spelling}]"
  }

  final case class DictOf(key: PythonTypeHint, value: PythonTypeHint) extends PythonTypeHint {
    override def spelling: String = s"dict[${key.spelling}, ${value.spelling}]"
  }

  final case class Union(left: PythonTypeHint, right: PythonTypeHint) extends PythonTypeHint {
    override def spelling: String = s"${left.spelling}|${right.spelling}"
  }

  /** Any other name, e.g. `Turtle` or `number`. */
  final case class Named(name: String) extends PythonTypeHint {
    override def spelling: String = name
  }
}

// Statements

sealed trait PythonStatement extends PythonAstElement

/** A `#` comment on its own line or after a statement; `text` is trimmed and excludes the `#`. */
final case class PythonComment(span: SourceSpan, text: String) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** A line the grammar cannot read; `reason` explains common mistakes (`if x` without `:`). */
final case class PythonUnparsable(span: SourceSpan, reason: String) extends PythonStatement with UnparsableAstElement

/** Valid Python without a shared form, e.g. `with open(f) as file:` and its block. A function definition keeps its
  * `outline` for tools that show a program's structure (UML diagrams, structure editors); transformations treat it as
  * unsupported.
  */
final case class PythonUnsupportedStatement(span: SourceSpan, reason: String, outline: Option[PythonFunctionOutline] = None)
    extends PythonStatement with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

/** What an unsupported function definition declares, as written: decorators without their `@`, parameters such as
  * `*args` (named `args`) and the return hint's text.
  */
final case class PythonFunctionOutline(name: String, decorators: Vector[String], parameters: Vector[PythonFunctionOutline.Parameter],
    returnType: Option[String])

object PythonFunctionOutline {
  final case class Parameter(name: String, text: String)
}

final case class PythonPass(span: SourceSpan) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

final case class PythonBreak(span: SourceSpan) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

final case class PythonContinue(span: SourceSpan) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `del d[k]`: deleting one subscript; other targets are unsupported statements. */
final case class PythonDelete(span: SourceSpan, target: PythonExpression) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(target)
}

/** `global count, size` */
final case class PythonGlobal(span: SourceSpan, names: Vector[String]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `import turtle`, `import os.path` */
final case class PythonImport(span: SourceSpan, module: String) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `from math import sin, cos` or `from math import *` (`importAll`). */
final case class PythonImportFrom(span: SourceSpan, module: String, names: Vector[String], importAll: Boolean) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `raise ValueError()` or `raise error from cause` */
final case class PythonRaise(span: SourceSpan, value: Option[PythonExpression], cause: Option[PythonExpression]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = value.toSeq ++ cause
}

final case class PythonReturn(span: SourceSpan, value: Option[PythonExpression]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = value.toSeq
}

/** `if … elif … else …`: an `elif` is an else block holding just the nested `if`, whose span starts at `elif`. */
final case class PythonIf(span: SourceSpan, condition: PythonExpression, thenBlock: PythonBlock, elseBlock: Option[PythonBlock])
    extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(condition, thenBlock) ++ elseBlock
}

final case class PythonWhile(span: SourceSpan, condition: PythonExpression, body: PythonBlock, elseBlock: Option[PythonBlock])
    extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(condition, body) ++ elseBlock
}

/** `for target in iterable:`; several targets (`for i, x in …`) are one unsupported expression. */
final case class PythonFor(span: SourceSpan, target: PythonExpression, iterable: PythonExpression, body: PythonBlock,
    elseBlock: Option[PythonBlock], isAsync: Boolean) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(target, iterable, body) ++ elseBlock
}

final case class PythonTry(span: SourceSpan, body: PythonBlock, handlers: Vector[PythonExceptHandler], elseBlock: Option[PythonBlock],
    finallyBlock: Option[PythonBlock]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = (body +: handlers) ++ elseBlock ++ finallyBlock
}

/** A function or method; its span starts at its first decorator (`@staticmethod`), whose names `decorators` holds. */
final case class PythonFunctionDef(span: SourceSpan, name: String, parameters: Vector[PythonParameter], returnType: Option[PythonTypeHint],
    body: PythonBlock, isAsync: Boolean, decorators: Vector[String]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = parameters :+ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))
}

/** `class Box:` or `class Child(Base):` (`bases`). */
final case class PythonClassDef(span: SourceSpan, name: String, bases: Vector[PythonExpression], body: PythonBlock, isAsync: Boolean)
    extends PythonStatement {
  override def children: Seq[GenericAstElement] = bases :+ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))
  def members: Vector[PythonStatement] = body.statements
}

/** `target = value`, `target: hint = value`, or the declaration `target: hint` without a value. The target is a name,
  * a dotted name (`self.size`) or one subscript of either (`items[0]`).
  */
final case class PythonAssignment(span: SourceSpan, target: PythonExpression, typeHint: Option[PythonTypeHint], value: Option[PythonExpression])
    extends PythonStatement {
  override def children: Seq[GenericAstElement] = target +: value.toSeq
  override def asDefinition: Option[StructureDefinition] = target match {
    case PythonName(_, name) => Some(StructureDefinition(StructureType.Variable, name))
    case _ => None
  }
}

/** `target op= value`, e.g. `total += 1`. */
final case class PythonAugmentedAssignment(span: SourceSpan, target: PythonExpression, operator: PythonBinaryOperator, value: PythonExpression)
    extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** An expression used as a statement, e.g. `forward(10)`. */
final case class PythonExpressionStatement(span: SourceSpan, expression: PythonExpression) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

// Expressions

sealed trait PythonExpression extends PythonAstElement

/** A valid expression without a shared form, e.g. `a if c else b`, a lambda or a slice. */
final case class PythonUnsupportedExpression(span: SourceSpan, reason: String) extends PythonExpression with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

enum PythonLiteralKind {
  case Integer, HexInteger, OctalInteger, BinaryInteger, Float
  /** A string as written, with its quotes. */
  case Text
  case Boolean
  case NoneValue
}

final case class PythonLiteral(span: SourceSpan, kind: PythonLiteralKind, raw: String) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Nil
}

final case class PythonName(span: SourceSpan, name: String) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Nil
}

/** A list display `[a, b]`. */
final case class PythonList(span: SourceSpan, items: Vector[PythonExpression]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = items
}

/** `(a, b)`, `a, b` or `()`. */
final case class PythonTuple(span: SourceSpan, items: Vector[PythonExpression]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = items
}

/** `{a, b}` */
final case class PythonSet(span: SourceSpan, items: Vector[PythonExpression]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = items
}

/** `{key: value}` or `{}` */
final case class PythonDict(span: SourceSpan, entries: Vector[(PythonExpression, PythonExpression)]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = entries.flatMap((key, value) => Seq(key, value))
}

final case class PythonAttribute(span: SourceSpan, receiver: PythonExpression, name: String) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(receiver)
}

/** `items[0]` or `matrix[i, j]` */
final case class PythonSubscript(span: SourceSpan, receiver: PythonExpression, indices: Vector[PythonExpression]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = receiver +: indices
}

/** `forward(10)`, `turtle.forward(10)`, `make()(2)` */
final case class PythonCall(span: SourceSpan, callee: PythonExpression, arguments: Vector[PythonExpression]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = callee +: arguments
}

/** A keyword argument of a call, e.g. `file=sys.stderr`. */
final case class PythonKeywordArgument(span: SourceSpan, name: String, value: PythonExpression) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** The walrus `count := len(items)`. */
final case class PythonNamedExpression(span: SourceSpan, name: String, value: PythonExpression) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(value)
}

enum PythonBinaryOperator(val symbol: String) {
  case Or extends PythonBinaryOperator("or")
  case And extends PythonBinaryOperator("and")
  case BitOr extends PythonBinaryOperator("|")
  case BitXor extends PythonBinaryOperator("^")
  case BitAnd extends PythonBinaryOperator("&")
  case ShiftLeft extends PythonBinaryOperator("<<")
  case ShiftRight extends PythonBinaryOperator(">>")
  case Plus extends PythonBinaryOperator("+")
  case Minus extends PythonBinaryOperator("-")
  case Times extends PythonBinaryOperator("*")
  case MatrixTimes extends PythonBinaryOperator("@")
  case Divide extends PythonBinaryOperator("/")
  case FloorDivide extends PythonBinaryOperator("//")
  case Remainder extends PythonBinaryOperator("%")
  case Power extends PythonBinaryOperator("**")
  case Equal extends PythonBinaryOperator("==")
  case NotEqual extends PythonBinaryOperator("!=")
  case Less extends PythonBinaryOperator("<")
  case LessEqual extends PythonBinaryOperator("<=")
  case Greater extends PythonBinaryOperator(">")
  case GreaterEqual extends PythonBinaryOperator(">=")
  case In extends PythonBinaryOperator("in")
  case NotIn extends PythonBinaryOperator("not in")
  case Is extends PythonBinaryOperator("is")
  case IsNot extends PythonBinaryOperator("is not")
}

object PythonBinaryOperator {
  def bySymbol(symbol: String): PythonBinaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Python operator $symbol"))
}

final case class PythonBinary(span: SourceSpan, left: PythonExpression, operator: PythonBinaryOperator, right: PythonExpression)
    extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

/** A chain of two or more comparisons, `a < b < c`, which means `a < b and b < c`. */
final case class PythonComparison(span: SourceSpan, first: PythonExpression, comparisons: Vector[(PythonBinaryOperator, PythonExpression)])
    extends PythonExpression {
  override def children: Seq[GenericAstElement] = first +: comparisons.map(_._2)
}

enum PythonUnaryOperator(val symbol: String) {
  case Not extends PythonUnaryOperator("not")
  case Negate extends PythonUnaryOperator("-")
  case Plus extends PythonUnaryOperator("+")
  case Complement extends PythonUnaryOperator("~")
}

object PythonUnaryOperator {
  def bySymbol(symbol: String): PythonUnaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Python operator $symbol"))
}

final case class PythonUnary(span: SourceSpan, operator: PythonUnaryOperator, operand: PythonExpression) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(operand)
}
