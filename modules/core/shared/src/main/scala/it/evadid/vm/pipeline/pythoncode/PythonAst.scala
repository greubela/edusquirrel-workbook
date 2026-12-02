package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.ast.{GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.pipeline.parsed.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}

/** Module 2: Python's syntax tree, for reading and (later) writing. Every node has its span in its module (offsets of
  * the text as written, before [[PythonSourceText]]'s normalization); names and literals keep their spelling,
  * operators are enumerations and literal kinds are typed. The tree is sealed, so matches over it are checked for
  * exhaustiveness. It holds the program as written, also what has no shared form (`with`, `match`, comprehensions,
  * lambdas, slices, `*args`, …); only unreadable lines are nodes of their own, [[PythonUnparsable]]. The adjusting step
  * ([[AdjustPythonUnsupported]]) replaces what has no shared form by [[PythonUnsupportedStatement]] and
  * [[PythonUnsupportedExpression]], which keep the node they replace; the grammar never builds them.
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

/** A parameter's kind: a plain one, `*args`, `**kwargs`, or the markers `/` (positional only before it) and a bare `*`
  * (keyword only after it), which have no name.
  */
enum PythonParameterKind {
  case Plain, VariablePositional, VariableKeyword, PositionalOnlyMarker, KeywordOnlyMarker
}

/** A parameter as written, e.g. `size: int = 3` or `*args`. */
final case class PythonParameter(span: SourceSpan, name: String, typeHint: Option[PythonTypeHint], default: Option[PythonExpression],
    kind: PythonParameterKind = PythonParameterKind.Plain) extends PythonAstElement {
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

  /** Any other hint, as written, e.g. `Optional[int]` or `Callable[[int], str]`. */
  final case class Other(spelling: String) extends PythonTypeHint
}

// Statements

sealed trait PythonStatement extends PythonAstElement

/** A `#` comment on its own line or after a statement; `text` is trimmed and excludes the `#`. */
final case class PythonComment(span: SourceSpan, text: String) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** A line the grammar cannot read; `reason` explains common mistakes (`if x` without `:`). */
final case class PythonUnparsable(span: SourceSpan, reason: String) extends PythonStatement with UnparsableAstElement

/** Adjusted only: a statement or definition without a shared form, e.g. `with open(f) as file:` and its block, with the
  * reason. It keeps the `original` node for tools that show what it declares; steps after it treat it as a leaf.
  */
final case class PythonUnsupportedStatement(span: SourceSpan, reason: String, original: PythonStatement)
    extends PythonStatement with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
  override def asDefinition: Option[StructureDefinition] = original.asDefinition
}

/** `with a as b, c:` (`isAsync` for `async with`). */
final case class PythonWith(span: SourceSpan, items: Vector[PythonWithItem], body: PythonBlock, isAsync: Boolean) extends PythonStatement {
  override def children: Seq[GenericAstElement] = items :+ body
}

/** One context of a `with`: `open(name) as file`. */
final case class PythonWithItem(span: SourceSpan, context: PythonExpression, target: Option[PythonExpression]) extends PythonAstElement {
  override def children: Seq[GenericAstElement] = context +: target.toSeq
}

/** `match subject:` with its `case` clauses. */
final case class PythonMatch(span: SourceSpan, subject: PythonExpression, cases: Vector[PythonMatchCase]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = subject +: cases
}

/** `case pattern as name if guard:`; the pattern is read as the expression it is spelled like (`Point(x=0)`, `[a, *rest]`,
  * `1 | 2`, `_`).
  */
final case class PythonMatchCase(span: SourceSpan, pattern: PythonExpression, alias: Option[String], guard: Option[PythonExpression],
    body: PythonBlock) extends PythonAstElement {
  override def children: Seq[GenericAstElement] = (pattern +: guard.toSeq) :+ body
}

/** `assert condition` or `assert condition, message` */
final case class PythonAssert(span: SourceSpan, condition: PythonExpression, message: Option[PythonExpression]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = condition +: message.toSeq
}

/** `nonlocal count, size` */
final case class PythonNonlocal(span: SourceSpan, names: Vector[String]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `type Pair[T] = tuple[T, T]`, with its type parameters as written. */
final case class PythonTypeAlias(span: SourceSpan, name: String, typeParameters: Vector[String], value: PythonExpression) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `a = b = value`: two or more targets. */
final case class PythonChainedAssignment(span: SourceSpan, targets: Vector[PythonExpression], value: PythonExpression) extends PythonStatement {
  override def children: Seq[GenericAstElement] = targets :+ value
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

/** `del target`, e.g. `del d[k]`; several targets are a tuple. */
final case class PythonDelete(span: SourceSpan, target: PythonExpression) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(target)
}

/** `global count, size` */
final case class PythonGlobal(span: SourceSpan, names: Vector[String]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `import turtle`, `import os.path`, `import numpy as np` (`alias`); `import a, b` lists the further modules in `others`. */
final case class PythonImport(span: SourceSpan, module: String, alias: Option[String] = None, others: Vector[(String, Option[String])] = Vector.empty)
    extends PythonStatement {
  override def children: Seq[GenericAstElement] = Nil
}

/** `from math import sin, cos` or `from math import *` (`importAll`); `from . import x` has a `level` (its dots), and
  * `aliases` holds each name's `as` name, if any is given.
  */
final case class PythonImportFrom(span: SourceSpan, module: String, names: Vector[String], importAll: Boolean, level: Int = 0,
    aliases: Vector[Option[String]] = Vector.empty) extends PythonStatement {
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

/** `for target in iterable:`; several targets (`for i, x in …`) are a tuple. */
final case class PythonFor(span: SourceSpan, target: PythonExpression, iterable: PythonExpression, body: PythonBlock,
    elseBlock: Option[PythonBlock], isAsync: Boolean) extends PythonStatement {
  override def children: Seq[GenericAstElement] = Seq(target, iterable, body) ++ elseBlock
}

final case class PythonTry(span: SourceSpan, body: PythonBlock, handlers: Vector[PythonExceptHandler], elseBlock: Option[PythonBlock],
    finallyBlock: Option[PythonBlock]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = (body +: handlers) ++ elseBlock ++ finallyBlock
}

/** A function or method; its span starts at its first decorator, whose texts without `@` `decorators` holds
  * (`staticmethod`, `lru_cache(None)`).
  */
final case class PythonFunctionDef(span: SourceSpan, name: String, parameters: Vector[PythonParameter], returnType: Option[PythonTypeHint],
    body: PythonBlock, isAsync: Boolean, decorators: Vector[String]) extends PythonStatement {
  override def children: Seq[GenericAstElement] = parameters :+ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))
}

/** `class Box:` or `class Child(Base, metaclass=M):` (`bases`), with its decorators' texts without `@`. */
final case class PythonClassDef(span: SourceSpan, name: String, bases: Vector[PythonExpression], body: PythonBlock, isAsync: Boolean,
    decorators: Vector[String] = Vector.empty) extends PythonStatement {
  override def children: Seq[GenericAstElement] = bases :+ body
  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))
  def members: Vector[PythonStatement] = body.statements
}

/** `target = value`, `target: hint = value`, or the declaration `target: hint` without a value. The target is any
  * expression as written: a name, a dotted name (`self.size`), a subscript (`items[0]`), a tuple (`a, b`), …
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

/** Adjusted only: an expression without a shared form, e.g. `a if c else b`, with the reason and the `original` node; a
  * leaf.
  */
final case class PythonUnsupportedExpression(span: SourceSpan, reason: String, original: PythonExpression)
    extends PythonExpression with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

enum PythonLiteralKind {
  case Integer, HexInteger, OctalInteger, BinaryInteger, Float
  /** A string as written, with its quotes. */
  case Text
  case Boolean
  case NoneValue
  /** A string with a prefix, e.g. `f"{x}"`, `r"\d"` or `b"abc"`, as written. */
  case PrefixedText
  /** An imaginary number, e.g. `2j`. */
  case Imaginary
  /** `...` */
  case Ellipsis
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

/** `{key: value}` or `{}`; mappings unpacked into it (`**defaults`) are `unpacked`. */
final case class PythonDict(span: SourceSpan, entries: Vector[(PythonExpression, PythonExpression)], unpacked: Vector[PythonStarred] = Vector.empty)
    extends PythonExpression {
  override def children: Seq[GenericAstElement] = entries.flatMap((key, value) => Seq(key, value)) ++ unpacked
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

/** `*items` or `**options` (`double`): unpacking in a call, display, target or pattern. */
final case class PythonStarred(span: SourceSpan, value: PythonExpression, double: Boolean) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `whenTrue if condition else whenFalse` */
final case class PythonConditional(span: SourceSpan, condition: PythonExpression, whenTrue: PythonExpression, whenFalse: PythonExpression)
    extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(whenTrue, condition, whenFalse)
}

enum PythonComprehensionKind {
  case List, Set, Dict, Generator
}

/** `[x * 2 for x in xs if x > 0]`, also a set, a dict (`{k: v for …}`, with `value`) or a generator `(x for x in xs)`. */
final case class PythonComprehension(span: SourceSpan, kind: PythonComprehensionKind, element: PythonExpression, value: Option[PythonExpression],
    clauses: Vector[PythonComprehensionClause]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = (element +: value.toSeq) ++ clauses
}

/** `for target in iterable if condition …` of a comprehension; several targets are a tuple. */
final case class PythonComprehensionClause(span: SourceSpan, target: PythonExpression, iterable: PythonExpression,
    conditions: Vector[PythonExpression], isAsync: Boolean) extends PythonAstElement {
  override def children: Seq[GenericAstElement] = (target +: iterable +: conditions)
}

/** `lambda x, y=1: x + y` */
final case class PythonLambda(span: SourceSpan, parameters: Vector[PythonParameter], body: PythonExpression) extends PythonExpression {
  override def children: Seq[GenericAstElement] = parameters :+ body
}

final case class PythonAwait(span: SourceSpan, value: PythonExpression) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `yield`, `yield value` or `yield from values` (`from`). */
final case class PythonYield(span: SourceSpan, value: Option[PythonExpression], from: Boolean) extends PythonExpression {
  override def children: Seq[GenericAstElement] = value.toSeq
}

/** A slice in a subscript, `xs[lower:upper:step]`, each part optional. */
final case class PythonSlice(span: SourceSpan, lower: Option[PythonExpression], upper: Option[PythonExpression], step: Option[PythonExpression])
    extends PythonExpression {
  override def children: Seq[GenericAstElement] = lower.toSeq ++ upper ++ step
}

/** Strings written next to each other without `+`, at least one with a prefix (`"a" f"{b}"`), each as written. */
final case class PythonAdjacentStrings(span: SourceSpan, pieces: Vector[String]) extends PythonExpression {
  override def children: Seq[GenericAstElement] = Nil
}
