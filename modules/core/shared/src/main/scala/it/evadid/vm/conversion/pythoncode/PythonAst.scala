package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.{GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.conversion.layer.{Origin, Phase, SourceSpan, UpToNormalized}
import it.evadid.vm.conversion.layer.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}

/** Module 2: Python's syntax tree, indexed by its layer `P` ([[it.evadid.vm.conversion.layer.Phase]]). Every node has its
  * span in its module (offsets of the text as written, before [[PythonSourceText]]'s normalization); names and literals
  * keep their spelling, operators are enumerations and literal kinds are typed. The tree is sealed, so matches over it
  * are checked for exhaustiveness, and a node only some layers hold extends the family at those phases: augmented
  * assignments and comparison chains are Parsed only, the constructs that never have a shared form (`with`, `match`,
  * comprehensions, lambdas, `*args`, `try`, …) exist up to Normalized, and the unsupported nodes are Adjusted only. It
  * holds the program as written; only unreadable lines are nodes of their own, [[PythonUnparsable]]. The adjusting
  * step ([[AdjustPythonUnsupported]]) replaces what has no shared form by [[PythonUnsupportedStatement]] and
  * [[PythonUnsupportedExpression]], which keep the node they replace; the grammar never builds them.
  */
private[conversion] sealed trait PythonAstElement[P] extends ParsedAstElement {
}

/** The nodes every phase holds. A phase change carries them over with only their children changed ([[PythonPhaseChange]]). */
private[conversion] sealed trait PythonInEveryPhase[P] extends PythonAstElement[P]

/** The nodes Parsed and Normalized hold, the constructs without a shared form. Normalizing carries them over with only
  * their children changed; adjusting replaces them ([[AdjustPythonUnsupported]]).
  */
private[conversion] sealed trait PythonUpToNormalizedNode[P <: UpToNormalized] extends PythonAstElement[P]

/** One module's tree: a whole Python file. */
private[conversion] final case class PythonModule[P](origin: Origin, statements: Vector[PythonStatement[P]]) extends PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** The indented statements of a compound statement, or the simple statements after its `:` on the same line. */
private[conversion] final case class PythonBlock[P](origin: Origin, statements: Vector[PythonStatement[P]]) extends PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** A parameter's kind: a plain one, `*args`, `**kwargs`, or the markers `/` (positional only before it) and a bare `*`
  * (keyword only after it), which have no name.
  */
private[conversion] enum PythonParameterKind {
  case Plain, VariablePositional, VariableKeyword, PositionalOnlyMarker, KeywordOnlyMarker
}

/** A parameter as written, e.g. `size: int = 3` or `*args`. */
private[conversion] final case class PythonParameter[P](origin: Origin, name: String, typeHint: Option[PythonTypeHint], default: Option[PythonExpression[P]],
    kind: PythonParameterKind = PythonParameterKind.Plain) extends PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = default.toSeq

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))
}

/** `except ValueError as error:`; `isGroup` for `except*`. */
private[conversion] final case class PythonExceptHandler[P <: UpToNormalized](origin: Origin, exception: Option[PythonExpression[P]], name: Option[String], isGroup: Boolean,
    body: PythonBlock[P]) extends PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = exception.toSeq :+ body
}

/** A type hint as written; not a node of its own. */
private[conversion] sealed trait PythonTypeHint {
  def spelling: String
}

private[conversion] object PythonTypeHint {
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

private[conversion] sealed trait PythonStatement[P] extends PythonAstElement[P]

/** A `#` comment on its own line or after a statement; `text` is trimmed and excludes the `#`. */
private[conversion] final case class PythonComment[P](origin: Origin, text: String) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** A line the grammar cannot read; `reason` explains common mistakes (`if x` without `:`). */
private[conversion] final case class PythonUnparsable[P](origin: Origin, reason: UnsupportedReason) extends PythonStatement[P] with PythonInEveryPhase[P] with UnparsableAstElement

/** Adjusted only: a statement or definition without a shared form, e.g. `with open(f) as file:` and its block, with the
  * reason. It keeps the `original` node for tools that show what it declares; steps after it treat it as a leaf.
  */
private[conversion] final case class PythonUnsupportedStatement(origin: Origin, reason: UnsupportedReason, original: PythonStatement[Phase.Normalized])
  extends PythonStatement[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil

  override def asDefinition: Option[StructureDefinition] = original.asDefinition
}

/** `with a as b, c:` (`isAsync` for `async with`). */
private[conversion] final case class PythonWith[P <: UpToNormalized](origin: Origin, items: Vector[PythonWithItem[P]], body: PythonBlock[P], isAsync: Boolean) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = items :+ body
}

/** One context of a `with`: `open(name) as file`. */
private[conversion] final case class PythonWithItem[P <: UpToNormalized](origin: Origin, context: PythonExpression[P], target: Option[PythonExpression[P]]) extends PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = context +: target.toSeq
}

/** `match subject:` with its `case` clauses. */
private[conversion] final case class PythonMatch[P <: UpToNormalized](origin: Origin, subject: PythonExpression[P], cases: Vector[PythonMatchCase[P]]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = subject +: cases
}

/** `case pattern as name if guard:`; the pattern is read as the expression it is spelled like (`Point(x=0)`, `[a, *rest]`,
  * `1 | 2`, `_`).
  */
private[conversion] final case class PythonMatchCase[P <: UpToNormalized](origin: Origin, pattern: PythonExpression[P], alias: Option[String], guard: Option[PythonExpression[P]],
    body: PythonBlock[P]) extends PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = (pattern +: guard.toSeq) :+ body
}

/** `assert condition` or `assert condition, message` */
private[conversion] final case class PythonAssert[P <: UpToNormalized](origin: Origin, condition: PythonExpression[P], message: Option[PythonExpression[P]]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = condition +: message.toSeq
}

/** `nonlocal count, size` */
private[conversion] final case class PythonNonlocal[P <: UpToNormalized](origin: Origin, names: Vector[String]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `type Pair[T] = tuple[T, T]`, with its type parameters as written. */
private[conversion] final case class PythonTypeAlias[P <: UpToNormalized](origin: Origin, name: String, typeParameters: Vector[String], value: PythonExpression[P]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `a = b = value`: two or more targets. */
private[conversion] final case class PythonChainedAssignment[P <: UpToNormalized](origin: Origin, targets: Vector[PythonExpression[P]], value: PythonExpression[P]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = targets :+ value
}

private[conversion] final case class PythonPass[P](origin: Origin) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class PythonBreak[P <: UpToNormalized](origin: Origin) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class PythonContinue[P <: UpToNormalized](origin: Origin) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `del target`, e.g. `del d[k]`; several targets are a tuple. */
private[conversion] final case class PythonDelete[P](origin: Origin, target: PythonExpression[P]) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target)
}

/** `global count, size` */
private[conversion] final case class PythonGlobal[P](origin: Origin, names: Vector[String]) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `import turtle`, `import os.path`, `import numpy as np` (`alias`); `import a, b` lists the further modules in `others`. */
private[conversion] final case class PythonImport[P](origin: Origin, module: String, alias: Option[String] = None, others: Vector[(String, Option[String])] = Vector.empty)
  extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `from math import sin, cos` or `from math import *` (`importAll`); `from . import x` has a `level` (its dots), and
  * `aliases` holds each name's `as` name, if any is given.
  */
private[conversion] final case class PythonImportFrom[P](origin: Origin, module: String, names: Vector[String], importAll: Boolean, level: Int = 0,
    aliases: Vector[Option[String]] = Vector.empty) extends PythonStatement[P] with PythonInEveryPhase[P] {
  /** Each imported name as the code writes it (its alias, if it has one), with the name the module gives it. */
  def written: Vector[(String, String)] = names.zipWithIndex.map((name, index) => aliases.lift(index).flatten.getOrElse(name) -> name)

  override def children: Seq[GenericAstElement] = Nil
}

/** `raise ValueError()` or `raise error from cause` */
private[conversion] final case class PythonRaise[P <: UpToNormalized](origin: Origin, value: Option[PythonExpression[P]], cause: Option[PythonExpression[P]]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = value.toSeq ++ cause
}

private[conversion] final case class PythonReturn[P](origin: Origin, value: Option[PythonExpression[P]]) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = value.toSeq
}

/** `if … elif … else …`: an `elif` is an else block holding just the nested `if`, whose span starts at `elif`. */
private[conversion] final case class PythonIf[P](origin: Origin, condition: PythonExpression[P], thenBlock: PythonBlock[P], elseBlock: Option[PythonBlock[P]])
  extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, thenBlock) ++ elseBlock
}

private[conversion] final case class PythonWhile[P](origin: Origin, condition: PythonExpression[P], body: PythonBlock[P], elseBlock: Option[PythonBlock[P]])
  extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, body) ++ elseBlock
}

/** `for target in iterable:`; several targets (`for i, x in …`) are a tuple. */
private[conversion] final case class PythonFor[P](origin: Origin, target: PythonExpression[P], iterable: PythonExpression[P], body: PythonBlock[P],
    elseBlock: Option[PythonBlock[P]], isAsync: Boolean) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, iterable, body) ++ elseBlock
}

private[conversion] final case class PythonTry[P <: UpToNormalized](origin: Origin, body: PythonBlock[P], handlers: Vector[PythonExceptHandler[P]], elseBlock: Option[PythonBlock[P]],
    finallyBlock: Option[PythonBlock[P]]) extends PythonStatement[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = (body +: handlers) ++ elseBlock ++ finallyBlock
}

/** A function or method; its span starts at its first decorator, whose texts without `@` `decorators` holds
  * (`staticmethod`, `lru_cache(None)`); `signature` spans its header after the decorators, from `def` (or `async`) to
  * its colon, where its name is written.
  */
private[conversion] final case class PythonFunctionDef[P](origin: Origin, name: String, parameters: Vector[PythonParameter[P]], returnType: Option[PythonTypeHint],
    body: PythonBlock[P], isAsync: Boolean, decorators: Vector[String], signature: SourceSpan) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = parameters :+ body

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))
}

/** `class Box:` or `class Child(Base, metaclass=M):` (`bases`), with its decorators' texts without `@`. */
private[conversion] final case class PythonClassDef[P](origin: Origin, name: String, bases: Vector[PythonExpression[P]], body: PythonBlock[P], isAsync: Boolean,
    decorators: Vector[String] = Vector.empty) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = bases :+ body

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))

  def members: Vector[PythonStatement[P]] = body.statements
}

/** `target = value`, `target: hint = value`, or the declaration `target: hint` without a value. The target is any
  * expression as written: a name, a dotted name (`self.size`), a subscript (`items[0]`), a tuple (`a, b`), …
  */
private[conversion] final case class PythonAssignment[P](origin: Origin, target: PythonExpression[P], typeHint: Option[PythonTypeHint], value: Option[PythonExpression[P]])
  extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = target +: value.toSeq

  override def asDefinition: Option[StructureDefinition] = target match {
    case PythonName(_, name) => Some(StructureDefinition(StructureType.Variable, name))
    case _ => None
  }
}

/** Parsed only: `target op= value`, e.g. `total += 1`; normalizing makes it `target = target op value` ([[NormalizePython]]). */
private[conversion] final case class PythonAugmentedAssignment(origin: Origin, target: PythonExpression[Phase.Parsed], operator: PythonBinaryOperator,
    value: PythonExpression[Phase.Parsed]) extends PythonStatement[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** An expression used as a statement, e.g. `forward(10)`. */
private[conversion] final case class PythonExpressionStatement[P](origin: Origin, expression: PythonExpression[P]) extends PythonStatement[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

// Expressions

private[conversion] sealed trait PythonExpression[P] extends PythonAstElement[P]

/** Adjusted only: an expression without a shared form, e.g. `a if c else b`, with the reason and the `original` node; a
  * leaf.
  */
private[conversion] final case class PythonUnsupportedExpression(origin: Origin, reason: UnsupportedReason, original: PythonExpression[Phase.Normalized])
  extends PythonExpression[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] enum PythonLiteralKind {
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

private[conversion] final case class PythonLiteral[P](origin: Origin, kind: PythonLiteralKind, raw: String) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** Parsed only: an f-string whose replacement fields are plain expressions, `f"Hi {name}!"`, as its text pieces
  * (escapes and doubled braces read) and fields in order; it means the pieces joined with each field as `str(field)`
  * ([[NormalizePython]]). An f-string with a conversion, a format specification or `=` (`{x!r}`, `{x:.2f}`, `{x=}`)
  * stays a [[PythonLiteralKind.PrefixedText]] literal.
  */
private[conversion] final case class PythonFormattedText(origin: Origin, parts: Vector[Either[String, PythonExpression[Phase.Parsed]]])
  extends PythonExpression[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = parts.flatMap(_.toOption)
}

private[conversion] final case class PythonName[P](origin: Origin, name: String) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** A list display `[a, b]`. */
private[conversion] final case class PythonList[P](origin: Origin, items: Vector[PythonExpression[P]]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = items
}

/** `(a)`: kept by reading until the Normalized patterns leave out those the writers do not write
  * ([[RedundantParenthesesLeftOut]]); adjusting drops the others, whose operand the tree's shape holds together.
  */
private[conversion] final case class PythonParenthesized[P <: UpToNormalized](origin: Origin, expression: PythonExpression[P]) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

/** `(a, b)`, `a, b` or `()`. */
private[conversion] final case class PythonTuple[P](origin: Origin, items: Vector[PythonExpression[P]]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = items
}

/** `{a, b}` */
private[conversion] final case class PythonSet[P](origin: Origin, items: Vector[PythonExpression[P]]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = items
}

/** `{key: value}` or `{}`; mappings unpacked into it (`**defaults`, each a [[PythonStarred]]) are `unpacked`. */
private[conversion] final case class PythonDict[P](origin: Origin, entries: Vector[(PythonExpression[P], PythonExpression[P])], unpacked: Vector[PythonExpression[P]] = Vector.empty)
  extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = entries.flatMap((key, value) => Seq(key, value)) ++ unpacked
}

private[conversion] final case class PythonAttribute[P](origin: Origin, receiver: PythonExpression[P], name: String) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(receiver)
}

/** `items[0]` or `matrix[i, j]` */
private[conversion] final case class PythonSubscript[P](origin: Origin, receiver: PythonExpression[P], indices: Vector[PythonExpression[P]]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = receiver +: indices
}

/** `forward(10)`, `turtle.forward(10)`, `make()(2)` */
private[conversion] final case class PythonCall[P](origin: Origin, callee: PythonExpression[P], arguments: Vector[PythonExpression[P]]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = callee +: arguments
}

/** A keyword argument of a call, e.g. `file=sys.stderr`. */
private[conversion] final case class PythonKeywordArgument[P](origin: Origin, name: String, value: PythonExpression[P]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** The walrus `count := len(items)`. */
private[conversion] final case class PythonNamedExpression[P <: UpToNormalized](origin: Origin, name: String, value: PythonExpression[P]) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

private[conversion] enum PythonBinaryOperator(val symbol: String) {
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

private[conversion] object PythonBinaryOperator {
  def bySymbol(symbol: String): PythonBinaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Python operator $symbol"))
}

private[conversion] final case class PythonBinary[P](origin: Origin, left: PythonExpression[P], operator: PythonBinaryOperator, right: PythonExpression[P])
  extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

/** Parsed only: a chain of two or more comparisons, `a < b < c`, which means `a < b and b < c` ([[NormalizePython]]). */
private[conversion] final case class PythonComparison(origin: Origin, first: PythonExpression[Phase.Parsed],
    comparisons: Vector[(PythonBinaryOperator, PythonExpression[Phase.Parsed])]) extends PythonExpression[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = first +: comparisons.map(_._2)
}

private[conversion] enum PythonUnaryOperator(val symbol: String) {
  case Not extends PythonUnaryOperator("not")
  case Negate extends PythonUnaryOperator("-")
  case Plus extends PythonUnaryOperator("+")
  case Complement extends PythonUnaryOperator("~")
}

private[conversion] object PythonUnaryOperator {
  def bySymbol(symbol: String): PythonUnaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Python operator $symbol"))
}

private[conversion] final case class PythonUnary[P](origin: Origin, operator: PythonUnaryOperator, operand: PythonExpression[P]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `*items` or `**options` (`double`): unpacking in a call, display, target or pattern. */
private[conversion] final case class PythonStarred[P <: UpToNormalized](origin: Origin, value: PythonExpression[P], double: Boolean) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `whenTrue if condition else whenFalse` */
private[conversion] final case class PythonConditional[P <: UpToNormalized](origin: Origin, condition: PythonExpression[P], whenTrue: PythonExpression[P], whenFalse: PythonExpression[P])
  extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(whenTrue, condition, whenFalse)
}

private[conversion] enum PythonComprehensionKind {
  case List, Set, Dict, Generator
}

/** `[x * 2 for x in xs if x > 0]`, also a set, a dict (`{k: v for …}`, with `value`) or a generator `(x for x in xs)`. */
private[conversion] final case class PythonComprehension[P](origin: Origin, kind: PythonComprehensionKind, element: PythonExpression[P], value: Option[PythonExpression[P]],
    clauses: Vector[PythonComprehensionClause[P]]) extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = (element +: value.toSeq) ++ clauses
}

/** The one comprehension with a shared form, a table of new rows: `[[value] * columns for _ in range(rows)]`, whose row
  * does not use the variable.
  */
private[conversion] object PythonTable {
  /** Its rows, columns and value. */
  def unapply[P](comprehension: PythonComprehension[P]): Option[(PythonExpression[P], PythonExpression[P], PythonExpression[P])] = comprehension match {
    case PythonComprehension(_, PythonComprehensionKind.List, row, None, Vector(PythonComprehensionClause(_, PythonName(_, counter),
      PythonCall(_, PythonName(_, "range"), Vector(rows)), Vector(), false))) if !row.subtree.exists {
      case PythonName(_, used) => used == counter
      case _ => false
    } => row match {
      case PythonBinary(_, PythonList(_, Vector(value)), PythonBinaryOperator.Times, columns) => Some((rows, columns, value))
      case PythonBinary(_, columns, PythonBinaryOperator.Times, PythonList(_, Vector(value))) => Some((rows, columns, value))
      case _ => None
    }
    case _ => None
  }
}

/** `for target in iterable if condition …` of a comprehension; several targets are a tuple. */
private[conversion] final case class PythonComprehensionClause[P](origin: Origin, target: PythonExpression[P], iterable: PythonExpression[P],
    conditions: Vector[PythonExpression[P]], isAsync: Boolean) extends PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = (target +: iterable +: conditions)
}

/** `lambda x, y=1: x + y` */
private[conversion] final case class PythonLambda[P <: UpToNormalized](origin: Origin, parameters: Vector[PythonParameter[P]], body: PythonExpression[P]) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = parameters :+ body
}

private[conversion] final case class PythonAwait[P <: UpToNormalized](origin: Origin, value: PythonExpression[P]) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `yield`, `yield value` or `yield from values` (`from`). */
private[conversion] final case class PythonYield[P <: UpToNormalized](origin: Origin, value: Option[PythonExpression[P]], from: Boolean) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = value.toSeq
}

/** A slice in a subscript, `xs[lower:upper:step]`, each part optional. Adjusted, it is the one index of a subscript and
  * has no step (a part of a list or a text, `BeIntrinsic.ListSlice` and `BeIntrinsic.TextSlice`).
  */
private[conversion] final case class PythonSlice[P](origin: Origin, lower: Option[PythonExpression[P]], upper: Option[PythonExpression[P]], step: Option[PythonExpression[P]])
  extends PythonExpression[P] with PythonInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = lower.toSeq ++ upper ++ step
}

/** Strings written next to each other without `+`, at least one with a prefix (`"a" f"{b}"`), each as written. */
private[conversion] final case class PythonAdjacentStrings[P <: UpToNormalized](origin: Origin, pieces: Vector[String]) extends PythonExpression[P] with PythonUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}
