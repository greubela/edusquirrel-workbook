package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.layer.{GenericAstElement, Origin, ParsedAstElement, Phase, SourceSpan, StructureDefinition, StructureType,
  UnparsableAstElement, UnsupportedAstElement, UpToNormalized}
import it.evadid.vm.diagnostics.UnsupportedReason

/** Scala's syntax tree, indexed by its layer `P` ([[it.evadid.vm.conversion.layer.Phase]]), like Java's
  * ([[it.evadid.vm.conversion.javacode.JavaAstElement]]). Every node has its span in its module; names, literals and
  * types keep their spelling. Blocks are the same node whether written with braces or by indentation ([[ScalaBlocks]]).
  * Infix calls, interpolated texts and loops over several generators are Parsed only
  * ([[NormalizeScala]]); constructs without a shared form (`match`, lambdas, `yield`, …) exist up to Normalized; the
  * unsupported nodes are Adjusted only. Only unreadable text is a node of its own, [[ScalaUnparsable]].
  */
private[conversion] sealed trait ScalaAstElement[P] extends ParsedAstElement

/** The nodes every phase holds. A phase change carries them over with only their children changed ([[ScalaPhaseChange]]). */
private[conversion] sealed trait ScalaInEveryPhase[P] extends ScalaAstElement[P]

/** The nodes Parsed and Normalized hold: constructs without a shared form. */
private[conversion] sealed trait ScalaUpToNormalizedNode[P <: UpToNormalized] extends ScalaAstElement[P]

/** One source file: its definitions and statements. */
private[conversion] final case class ScalaUnit[P](origin: Origin, statements: Vector[ScalaStatement[P]]) extends ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** Statements in braces or indented, or the single statement of a body written on its line. */
private[conversion] final case class ScalaBlock[P](origin: Origin, statements: Vector[ScalaStatement[P]]) extends ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** A type as written. */
private[conversion] sealed trait ScalaType {
  def spelling: String
}

private[conversion] object ScalaType {
  /** A type by its name, qualified as written (`Int`, `Hund`, `mutable.Set`). */
  final case class Named(path: Vector[String]) extends ScalaType {
    override def spelling: String = path.mkString(".")

    /** The name without what qualifies it. */
    def name: String = path.last
  }

  /** `ArrayBuffer[Int]` */
  final case class Applied(constructor: Named, arguments: Vector[ScalaType]) extends ScalaType {
    override def spelling: String = s"${constructor.spelling}[${arguments.map(_.spelling).mkString(", ")}]"
  }

  /** Any other type (`Int => Int`, `(Int, String)`, `A | B`), named by its text. */
  final case class Other(spelling: String) extends ScalaType

  def apply(name: String): ScalaType = Named(Vector(name))

  val Unit: ScalaType = ScalaType("Unit")
}

/** A word before a definition: `private`, `override`, `inline`, … */
private[conversion] final case class ScalaModifier(word: String)

private[conversion] object ScalaModifier {
  val Private: ScalaModifier = ScalaModifier("private")
  val Protected: ScalaModifier = ScalaModifier("protected")
  val Override: ScalaModifier = ScalaModifier("override")
  val Abstract: ScalaModifier = ScalaModifier("abstract")
  val Final: ScalaModifier = ScalaModifier("final")
  val Case: ScalaModifier = ScalaModifier("case")

  /** The words the grammar reads as modifiers; `case` before `class` or `object` is one too. */
  val words: Set[String] = Set("private", "protected", "override", "abstract", "final", "sealed", "implicit", "lazy", "inline", "open",
    "transparent", "opaque", "infix")
}

// Statements

private[conversion] sealed trait ScalaStatement[P] extends ScalaAstElement[P] {
  /** Whether this is a comment, which nothing runs. */
  def isTrivia: Boolean = this.isInstanceOf[ScalaComment[?]]
}

/** A `//` comment; `text` is trimmed and excludes the slashes. */
private[conversion] final case class ScalaComment[P](origin: Origin, text: String) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** Text the grammar cannot read, up to the end of its statement. */
private[conversion] final case class ScalaUnparsable[P](origin: Origin, reason: UnsupportedReason) extends ScalaStatement[P] with ScalaInEveryPhase[P]
  with UnparsableAstElement

/** Adjusted only: a statement or definition without a shared form, with the reason and the `original` node; a leaf. */
private[conversion] final case class ScalaUnsupportedStatement(origin: Origin, reason: UnsupportedReason, original: ScalaStatement[Phase.Normalized])
  extends ScalaStatement[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil

  override def asDefinition: Option[StructureDefinition] = original.asDefinition
}

/** `import scala.collection.mutable.ArrayBuffer`, as written after the word. */
private[conversion] final case class ScalaImport[P](origin: Origin, text: String) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `package schule`, as written after the word. */
private[conversion] final case class ScalaPackage[P](origin: Origin, text: String) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** A statement or definition that never has a shared form (`type`, `given`, `val (a, b) = …`), with the `reason`. */
private[conversion] final case class ScalaOtherStatement[P <: UpToNormalized](origin: Origin, reason: UnsupportedReason) extends ScalaStatement[P]
  with ScalaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** An `@name` before a definition, with its arguments as written. */
private[conversion] final case class ScalaAnnotation(name: String)

private[conversion] object ScalaAnnotation {
  /** What marks the function a program starts with. */
  val Main: ScalaAnnotation = ScalaAnnotation("main")
}

/** A variable or attribute: `val` or `var` (`mutable`), its name written at `nameSpan`. */
private[conversion] final case class ScalaVariableDef[P](origin: Origin, mutable: Boolean, name: String, nameSpan: SourceSpan, scalaType: Option[ScalaType],
    value: Option[ScalaExpression[P]], modifiers: Vector[ScalaModifier] = Vector.empty, annotations: Vector[ScalaAnnotation] = Vector.empty)
  extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = value.toSeq

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))
}

/** A parameter of a function or class; a class's may also be an attribute (`var name: String`, `attribute` whether it is
  * mutable).
  */
private[conversion] final case class ScalaParameter[P](origin: Origin, name: String, nameSpan: SourceSpan, scalaType: ScalaType, default: Option[ScalaExpression[P]],
    attribute: Option[Boolean] = None, modifiers: Vector[ScalaModifier] = Vector.empty, repeated: Boolean = false) extends ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = default.toSeq
}

/** A function or method, a class's further constructor (`this`) or an abstract method (no `body`). `signature` spans its
  * header from `def` to its result type. Several parameter lists stand as `lists`.
  */
private[conversion] final case class ScalaFunctionDef[P](origin: Origin, name: String, typeParameters: Option[String], lists: Vector[Vector[ScalaParameter[P]]],
    returnType: Option[ScalaType], body: Option[ScalaBlock[P]], signature: SourceSpan, modifiers: Vector[ScalaModifier] = Vector.empty,
    annotations: Vector[ScalaAnnotation] = Vector.empty) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  def parameters: Vector[ScalaParameter[P]] = lists.flatten

  override def children: Seq[GenericAstElement] = parameters ++ body

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))

  /** The statements of the body; none without one. */
  def statements: Vector[ScalaStatement[P]] = body.fold(Vector.empty)(_.statements)
}

private[conversion] enum ScalaClassKind(val word: String) {
  case Class extends ScalaClassKind("class")
  /** One object of its own; beside a class of its name its companion, which holds the class's static members. */
  case Object extends ScalaClassKind("object")
  case Trait extends ScalaClassKind("trait")
  case Enum extends ScalaClassKind("enum")
}

/** What a class extends, with the arguments its constructor passes (`extends Tier(name)`). */
private[conversion] final case class ScalaParent[P](origin: Origin, scalaType: ScalaType, arguments: Vector[ScalaExpression[P]]) extends ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = arguments
}

/** A class, object, trait or enum: its constructor's parameters (`lists`), what it extends and its body's statements. */
private[conversion] final case class ScalaClassDef[P](origin: Origin, kind: ScalaClassKind, name: String, typeParameters: Option[String],
    lists: Vector[Vector[ScalaParameter[P]]], parents: Vector[ScalaParent[P]], members: Vector[ScalaStatement[P]],
    modifiers: Vector[ScalaModifier] = Vector.empty, annotations: Vector[ScalaAnnotation] = Vector.empty) extends ScalaStatement[P]
  with ScalaInEveryPhase[P] {
  def parameters: Vector[ScalaParameter[P]] = lists.flatten

  override def children: Seq[GenericAstElement] = parameters ++ parents ++ members

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))
}

private[conversion] final case class ScalaReturn[P](origin: Origin, value: Option[ScalaExpression[P]]) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = value.toSeq
}

private[conversion] final case class ScalaThrow[P](origin: Origin, error: ScalaExpression[P]) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(error)
}

/** A block as a statement, `{ … }` or `locally { … }`: in a class's body code its constructor runs; elsewhere it has no
  * shared form.
  */
private[conversion] final case class ScalaBlockStatement[P](origin: Origin, body: ScalaBlock[P]) extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(body)
}

private[conversion] final case class ScalaIf[P](origin: Origin, condition: ScalaExpression[P], thenBlock: ScalaBlock[P], elseBlock: Option[ScalaBlock[P]])
  extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, thenBlock) ++ elseBlock
}

private[conversion] final case class ScalaWhile[P](origin: Origin, condition: ScalaExpression[P], body: ScalaBlock[P]) extends ScalaStatement[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, body)
}

/** What a `for` takes its values from, `x <- xs`, with the conditions after it (`if x > 0`), which skip a pass. */
private[conversion] final case class ScalaGenerator[P](origin: Origin, variable: String, nameSpan: SourceSpan, collection: ScalaExpression[P],
    guards: Vector[ScalaExpression[P]]) extends ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = collection +: guards
}

/** A `for … do`; normalizing leaves one generator without guards. */
private[conversion] final case class ScalaFor[P](origin: Origin, generators: Vector[ScalaGenerator[P]], body: ScalaBlock[P]) extends ScalaStatement[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = generators :+ body
}

/** `case error: Exception => …`; without a type or name as written. */
private[conversion] final case class ScalaCatch[P](origin: Origin, variable: Option[String], scalaType: Option[ScalaType], body: ScalaBlock[P])
  extends ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(body)
}

private[conversion] final case class ScalaTry[P](origin: Origin, body: ScalaBlock[P], catches: Vector[ScalaCatch[P]], finallyBlock: Option[ScalaBlock[P]])
  extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = body +: (catches ++ finallyBlock)
}

/** `target = value` */
private[conversion] final case class ScalaAssignment[P](origin: Origin, target: ScalaExpression[P], value: ScalaExpression[P]) extends ScalaStatement[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** `target op= value`: a change of the collection `target` (`xs += 1`) or an assignment, which only the target's type
  * tells, so the lowering decides ([[ScalaToNeutral]]).
  */
private[conversion] final case class ScalaCompoundAssignment[P](origin: Origin, target: ScalaExpression[P], operator: String, value: ScalaExpression[P])
  extends ScalaStatement[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** An expression used as a statement, or the value of a block that ends with it. */
private[conversion] final case class ScalaExpressionStatement[P](origin: Origin, expression: ScalaExpression[P]) extends ScalaStatement[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

// Expressions

private[conversion] sealed trait ScalaExpression[P] extends ScalaAstElement[P]

/** Adjusted only: an expression without a shared form, with the reason and the `original` node; a leaf. */
private[conversion] final case class ScalaUnsupportedExpression(origin: Origin, reason: UnsupportedReason, original: ScalaExpression[Phase.Normalized])
  extends ScalaExpression[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] enum ScalaLiteralKind {
  case Integer, Decimal
  /** A text, as written with its quotes (`"…"` or `"""…"""`). */
  case Text
  case Character, Boolean, Null
  /** Any other number spelling (`0xFF`, `10L`, `1_000`, `1e3`), as written. */
  case OtherNumber
}

private[conversion] final case class ScalaLiteral[P](origin: Origin, kind: ScalaLiteralKind, raw: String) extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** Parsed only: `s"Hallo $name"` as its texts and the values between them; normalizing concatenates them. */
private[conversion] final case class ScalaInterpolated(origin: Origin, parts: Vector[Either[String, ScalaExpression[Phase.Parsed]]])
  extends ScalaExpression[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = parts.collect { case Right(value) => value }
}

private[conversion] final case class ScalaName[P](origin: Origin, name: String) extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class ScalaThis[P](origin: Origin) extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class ScalaSuper[P](origin: Origin) extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `receiver.name`: an attribute or a method called without parentheses. */
private[conversion] final case class ScalaMember[P](origin: Origin, receiver: ScalaExpression[P], name: String) extends ScalaExpression[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(receiver)
}

/** `name(…)` or `receiver.name(…)`, also an item (`xs(0)`), which only its name's meaning tells. `calleeSpan` covers
  * `receiver.name` or `name`, `types` are the written type arguments.
  */
private[conversion] final case class ScalaCall[P](origin: Origin, receiver: Option[ScalaExpression[P]], name: String, types: Vector[ScalaType],
    arguments: Vector[ScalaExpression[P]], calleeSpan: SourceSpan) extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = receiver.toSeq ++ arguments
}

/** `value(…)` of a computed value: an item, `f()(0)`. */
private[conversion] final case class ScalaApply[P](origin: Origin, receiver: ScalaExpression[P], arguments: Vector[ScalaExpression[P]]) extends ScalaExpression[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = receiver +: arguments
}

/** `new Hund("Rex")` */
private[conversion] final case class ScalaNew[P](origin: Origin, scalaType: ScalaType, arguments: Vector[ScalaExpression[P]]) extends ScalaExpression[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = arguments
}

/** `name = value` as an argument. */
private[conversion] final case class ScalaNamedArgument[P <: UpToNormalized](origin: Origin, name: String, value: ScalaExpression[P]) extends ScalaExpression[P]
  with ScalaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(value)
}

/** `left operator right` by the operator's symbol. */
private[conversion] final case class ScalaBinary[P](origin: Origin, left: ScalaExpression[P], operator: String, right: ScalaExpression[P])
  extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

/** Parsed only: `left name right`, a method between its values (`1 to 10`, `a max b`); normalizing makes it a call. */
private[conversion] final case class ScalaInfix(origin: Origin, left: ScalaExpression[Phase.Parsed], name: String, nameSpan: SourceSpan,
    right: ScalaExpression[Phase.Parsed]) extends ScalaExpression[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

private[conversion] final case class ScalaUnary[P](origin: Origin, operator: String, operand: ScalaExpression[P]) extends ScalaExpression[P]
  with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

private[conversion] final case class ScalaParenthesized[P](origin: Origin, expression: ScalaExpression[P]) extends ScalaExpression[P] with ScalaInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

/** A control structure used as a value inside another expression: an `if`, `try` or block. */
private[conversion] final case class ScalaStatementValue[P <: UpToNormalized](origin: Origin, statement: ScalaStatement[P]) extends ScalaExpression[P]
  with ScalaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(statement)
}

/** An expression that never has a shared form (a lambda, `match`, a tuple, `yield`), with the `reason`. */
private[conversion] final case class ScalaOtherExpression[P <: UpToNormalized](origin: Origin, reason: UnsupportedReason) extends ScalaExpression[P]
  with ScalaUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}
