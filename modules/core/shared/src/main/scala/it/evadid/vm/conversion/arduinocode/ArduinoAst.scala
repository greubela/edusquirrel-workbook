package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.layer.{GenericAstElement, StructureDefinition, StructureType}
import it.evadid.vm.conversion.layer.{ParsedAstElement, UnparsableAstElement, UnsupportedAstElement}
import it.evadid.vm.conversion.layer.{Origin, Phase, UpToNormalized}

/** Arduino C's syntax tree, indexed by its layer `P` ([[it.evadid.vm.conversion.layer.Phase]]), like Java's
  * ([[it.evadid.vm.conversion.javacode.JavaAstElement]]). Every node has its span in its module; names, literals and
  * types keep their spelling. Compound assignments, increments and declarations of several variables are Parsed only
  * ([[NormalizeArduino]]); the constructs that never have a shared form (`switch`, `do`/`while`, `break`, `?:`,
  * `sizeof`, preprocessor lines other than `#include`, …) exist up to Normalized; pointers (`&x`, `*p`, `p->f`) exist up
  * to Normalized and become references or unsupported ([[AdjustArduinoUnsupported]]); the unsupported nodes are
  * Adjusted only. Only unreadable text is a node of its own, [[ArduinoUnparsable]].
  */
private[conversion] sealed trait ArduinoAstElement[P] extends ParsedAstElement

/** The nodes every phase holds. A phase change carries them over with only their children changed ([[ArduinoPhaseChange]]). */
private[conversion] sealed trait ArduinoInEveryPhase[P] extends ArduinoAstElement[P]

/** The nodes Parsed and Normalized hold: constructs without a shared form and pointers. */
private[conversion] sealed trait ArduinoUpToNormalizedNode[P <: UpToNormalized] extends ArduinoAstElement[P]

/** One sketch: its global declarations, functions, `struct`s and preprocessor lines. */
private[conversion] final case class ArduinoSketch[P](origin: Origin, statements: Vector[ArduinoStatement[P]]) extends ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** Statements in braces, or the single statement of an unbraced body. */
private[conversion] final case class ArduinoBlock[P](origin: Origin, statements: Vector[ArduinoStatement[P]]) extends ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = statements
}

/** One switch branch: its label (none for `default`) and its statements. */
private[conversion] final case class ArduinoSwitchCase[P <: UpToNormalized](origin: Origin, label: Option[ArduinoExpression[P]], body: ArduinoBlock[P])
  extends ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = label.toSeq :+ body
}

/** A type as written, with its qualifiers. */
private[conversion] sealed trait ArduinoType {
  def spelling: String
}

private[conversion] object ArduinoType {
  /** The whole-number and other number types, `bool` and `char`, each with its spellings. `int` is 32 bits, as Java's
    * (decision C5 of the Arduino C design).
    */
  enum Primitive(val spelling: String, val aliases: Seq[String] = Nil) extends ArduinoType {
    case Bool extends Primitive("bool", Seq("boolean"))
    case Char extends Primitive("char")
    case Byte extends Primitive("byte", Seq("uint8_t", "int8_t"))
    case Short extends Primitive("short", Seq("int16_t", "uint16_t", "word"))
    case Int extends Primitive("int", Seq("int32_t", "uint32_t", "size_t"))
    case Long extends Primitive("long", Seq("int64_t", "uint64_t"))
    case Float extends Primitive("float")
    case Double extends Primitive("double")
  }

  object Primitive {
    /** The primitive a (possibly `unsigned`) word spells. */
    def bySpelling(word: String): Option[Primitive] = values.find(primitive => primitive.spelling == word || primitive.aliases.contains(word))
  }

  case object Void extends ArduinoType {
    override val spelling = "void"
  }

  /** Arduino's `String` class. */
  case object Text extends ArduinoType {
    override val spelling = "String"
  }

  /** A `struct` by its name (`struct Plant` or, declared with `typedef`, `Plant`). */
  final case class Named(name: String) extends ArduinoType {
    override def spelling: String = name
  }

  /** `unsigned`, of the primitive it qualifies. */
  final case class Unsigned(primitive: Primitive) extends ArduinoType {
    override def spelling: String = s"unsigned ${primitive.spelling}"
  }

  /** An array `T name[size]`; `size` is the written size (none for `T name[]`). */
  final case class ArrayOf(element: ArduinoType, size: Option[String]) extends ArduinoType {
    override def spelling: String = s"${element.spelling}[${size.getOrElse("")}]"
  }

  /** A pointer `T*`. */
  final case class PointerTo(element: ArduinoType) extends ArduinoType {
    override def spelling: String = s"${element.spelling}*"
  }

  /** A reference parameter `T&`. */
  final case class ReferenceTo(element: ArduinoType) extends ArduinoType {
    override def spelling: String = s"${element.spelling}&"
  }

  /** `type` declared `const`. */
  final case class Const(qualified: ArduinoType) extends ArduinoType {
    override def spelling: String = s"const ${qualified.spelling}"
  }

  /** The type without `const`. */
  def unqualified(value: ArduinoType): ArduinoType = value match {
    case Const(qualified) => unqualified(qualified)
    case other => other
  }

  /** Whether `value` is a text: `String`, a `char` array or a `char` pointer (decision C6). */
  def isText(value: ArduinoType): Boolean = unqualified(value) match {
    case Text => true
    case ArrayOf(element, _) => unqualified(element) == Primitive.Char
    case PointerTo(element) => unqualified(element) == Primitive.Char
    case _ => false
  }
}

// Statements

private[conversion] sealed trait ArduinoStatement[P] extends ArduinoAstElement[P] {
  /** Whether this is a comment or an empty statement, which nothing runs. */
  def isTrivia: Boolean = this match {
    case _: ArduinoComment[P] | _: ArduinoEmptyStatement[P] => true
    case _ => false
  }
}

/** A `//` comment; `text` is trimmed and excludes the slashes. */
private[conversion] final case class ArduinoComment[P](origin: Origin, text: String) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** Text the grammar cannot read, up to the next `;` or `}`. */
private[conversion] final case class ArduinoUnparsable[P](origin: Origin, reason: UnsupportedReason) extends ArduinoStatement[P] with ArduinoInEveryPhase[P]
  with UnparsableAstElement

/** Adjusted only: a statement or declaration without a shared form, with the reason and the `original` node; a leaf. */
private[conversion] final case class ArduinoUnsupportedStatement(origin: Origin, reason: UnsupportedReason, original: ArduinoStatement[Phase.Normalized])
  extends ArduinoStatement[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil

  override def asDefinition: Option[StructureDefinition] = original.asDefinition
}

private[conversion] final case class ArduinoEmptyStatement[P](origin: Origin) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `#include <Arduino.h>`: what the sketch includes; the Arduino library is always there. */
private[conversion] final case class ArduinoInclude[P](origin: Origin, file: String) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** Any other preprocessor line, `#define LED 13`, as written after the `#`. */
private[conversion] final case class ArduinoDirective[P <: UpToNormalized](origin: Origin, text: String) extends ArduinoStatement[P]
  with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class ArduinoReturn[P](origin: Origin, value: Option[ArduinoExpression[P]]) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = value.toSeq
}

/** `break;` */
private[conversion] final case class ArduinoBreak[P <: UpToNormalized](origin: Origin) extends ArduinoStatement[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `continue;` */
private[conversion] final case class ArduinoContinue[P <: UpToNormalized](origin: Origin) extends ArduinoStatement[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** A block as a statement, nested in a body. */
private[conversion] final case class ArduinoBlockStatement[P <: UpToNormalized](origin: Origin, body: ArduinoBlock[P]) extends ArduinoStatement[P]
  with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(body)
}

/** Parsed only: variables declared in one statement, `int a, b = 2;`; normalizing splits them. */
private[conversion] final case class ArduinoVariableDeclarations(origin: Origin, declarations: Vector[ArduinoVariableDeclaration[Phase.Parsed]])
  extends ArduinoStatement[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = declarations
}

/** A global, local or parameter, `const int SENSOR_PIN = A0;`, `int werte[3] = {1, 2, 3};`, with its name written at
  * `nameSpan`; the type includes the array brackets written after the name.
  */
private[conversion] final case class ArduinoVariableDeclaration[P](origin: Origin, name: String, nameSpan: SourceSpan, arduinoType: ArduinoType,
    value: Option[ArduinoExpression[P]]) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = value.toSeq

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Variable, name))
}

private[conversion] final case class ArduinoIf[P](origin: Origin, condition: ArduinoExpression[P], thenBlock: ArduinoBlock[P], elseBlock: Option[ArduinoBlock[P]])
  extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, thenBlock) ++ elseBlock
}

private[conversion] final case class ArduinoWhile[P](origin: Origin, condition: ArduinoExpression[P], body: ArduinoBlock[P]) extends ArduinoStatement[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, body)
}

private[conversion] final case class ArduinoDoWhile[P <: UpToNormalized](origin: Origin, body: ArduinoBlock[P], condition: ArduinoExpression[P])
  extends ArduinoStatement[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(body, condition)
}

/** `for (init; condition; update) body`; `init` holds declarations, assignments and expression statements. */
private[conversion] final case class ArduinoFor[P](origin: Origin, init: Vector[ArduinoStatement[P]], condition: Option[ArduinoExpression[P]],
    update: Vector[ArduinoExpression[P]], body: ArduinoBlock[P]) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = init ++ condition ++ update :+ body
}

private[conversion] final case class ArduinoSwitch[P <: UpToNormalized](origin: Origin, selector: ArduinoExpression[P], cases: Vector[ArduinoSwitchCase[P]])
  extends ArduinoStatement[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = selector +: cases
}

/** `struct Plant { int pin; int grenze; };`, also `typedef struct { … } Plant;`: its fields, declarations without values. */
private[conversion] final case class ArduinoStructDef[P](origin: Origin, name: String, fields: Vector[ArduinoVariableDeclaration[P]])
  extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = fields

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Class, name))
}

/** A function, or its prototype (no `body`). `signature` spans its header from its return type to its parameters'
  * closing parenthesis, where its name is written.
  */
private[conversion] final case class ArduinoFunctionDef[P](origin: Origin, name: String, returnType: ArduinoType, parameters: Vector[ArduinoVariableDeclaration[P]],
    body: Option[ArduinoBlock[P]], signature: SourceSpan) extends ArduinoStatement[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = parameters ++ body

  override def asDefinition: Option[StructureDefinition] = Some(StructureDefinition(StructureType.Function, name))

  /** The statements of the body; none without one. */
  def statements: Vector[ArduinoStatement[P]] = body.fold(Vector.empty)(_.statements)
}

/** `target = value;` */
private[conversion] final case class ArduinoAssignment[P](origin: Origin, target: ArduinoExpression[P], value: ArduinoExpression[P]) extends ArduinoStatement[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** Parsed only: `target op= value`; normalizing expands it. */
private[conversion] final case class ArduinoCompoundAssignment(origin: Origin, target: ArduinoExpression[Phase.Parsed], operator: ArduinoBinaryOperator,
    value: ArduinoExpression[Phase.Parsed]) extends ArduinoStatement[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** An expression used as a statement, e.g. `digitalWrite(PUMP_PIN, HIGH);` or `i++;`. */
private[conversion] final case class ArduinoExpressionStatement[P](origin: Origin, expression: ArduinoExpression[P]) extends ArduinoStatement[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}

// Expressions

private[conversion] sealed trait ArduinoExpression[P] extends ArduinoAstElement[P]

/** Adjusted only: an expression without a shared form, with the reason and the `original` node; a leaf. */
private[conversion] final case class ArduinoUnsupportedExpression(origin: Origin, reason: UnsupportedReason, original: ArduinoExpression[Phase.Normalized])
  extends ArduinoExpression[Phase.Adjusted] with UnsupportedAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] enum ArduinoLiteralKind {
  /** A plain decimal whole number, e.g. `12`. */
  case Integer
  /** A plain decimal with a fraction, e.g. `1.5`. */
  case Decimal
  /** A string literal, as written with its quotes. */
  case Text
  /** A character literal `'a'`, as written with its quotes. */
  case Character
  /** `true`, `false`, also `HIGH`/`LOW` are names, not literals. */
  case Boolean
  /** `NULL`, `nullptr`. */
  case Null
  /** Any other number spelling (hexadecimal, binary, suffixes `UL`, `f`), as written. */
  case OtherNumber
}

private[conversion] final case class ArduinoLiteral[P](origin: Origin, kind: ArduinoLiteralKind, raw: String) extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class ArduinoName[P](origin: Origin, name: String) extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Nil
}

/** `receiver.name`; up to Normalized also `receiver->name` (`throughPointer`), which adjusting reads as `receiver.name`. */
private[conversion] final case class ArduinoMember[P](origin: Origin, receiver: ArduinoExpression[P], name: String, throughPointer: Boolean = false)
  extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(receiver)
}

/** `name(…)` or `receiver.name(…)` (`Serial.println(x)`, `text.length()`); `calleeSpan` covers `receiver.name` or `name`. */
private[conversion] final case class ArduinoCall[P](origin: Origin, receiver: Option[ArduinoExpression[P]], name: String, arguments: Vector[ArduinoExpression[P]],
    calleeSpan: SourceSpan) extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = receiver.toSeq ++ arguments
}

private[conversion] final case class ArduinoSubscript[P](origin: Origin, receiver: ArduinoExpression[P], index: ArduinoExpression[P]) extends ArduinoExpression[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(receiver, index)
}

/** `{1, 2, 3}`, an array's or a struct's initializer. */
private[conversion] final case class ArduinoInitializer[P](origin: Origin, values: Vector[ArduinoExpression[P]]) extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = values
}

/** An assignment used as a value, or a loop's update `i = i + 1`. */
private[conversion] final case class ArduinoAssignmentExpression[P](origin: Origin, target: ArduinoExpression[P], value: ArduinoExpression[P])
  extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** Parsed only: `target op= value` used as a value or a loop's update; normalizing expands it. */
private[conversion] final case class ArduinoCompoundAssignmentExpression(origin: Origin, target: ArduinoExpression[Phase.Parsed], operator: ArduinoBinaryOperator,
    value: ArduinoExpression[Phase.Parsed]) extends ArduinoExpression[Phase.Parsed] {
  override def children: Seq[GenericAstElement] = Seq(target, value)
}

/** `&value`: up to Normalized; adjusting reads it of a struct or array as the value itself (decision C1b). */
private[conversion] final case class ArduinoAddressOf[P <: UpToNormalized](origin: Origin, operand: ArduinoExpression[P]) extends ArduinoExpression[P]
  with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `*pointer`: up to Normalized; adjusting reads it of a pointer to a struct as the struct (decision C1b). */
private[conversion] final case class ArduinoDereference[P <: UpToNormalized](origin: Origin, operand: ArduinoExpression[P]) extends ArduinoExpression[P]
  with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `sizeof(x)` or `sizeof(int)`, as written inside the parentheses. */
private[conversion] final case class ArduinoSizeof[P <: UpToNormalized](origin: Origin, operand: String) extends ArduinoExpression[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Nil
}

private[conversion] final case class ArduinoConditional[P <: UpToNormalized](origin: Origin, condition: ArduinoExpression[P], whenTrue: ArduinoExpression[P],
    whenFalse: ArduinoExpression[P]) extends ArduinoExpression[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(condition, whenTrue, whenFalse)
}

private[conversion] enum ArduinoBinaryOperator(val symbol: String) {
  case Or extends ArduinoBinaryOperator("||")
  case And extends ArduinoBinaryOperator("&&")
  case BitOr extends ArduinoBinaryOperator("|")
  case BitXor extends ArduinoBinaryOperator("^")
  case BitAnd extends ArduinoBinaryOperator("&")
  case Equal extends ArduinoBinaryOperator("==")
  case NotEqual extends ArduinoBinaryOperator("!=")
  case Less extends ArduinoBinaryOperator("<")
  case LessEqual extends ArduinoBinaryOperator("<=")
  case Greater extends ArduinoBinaryOperator(">")
  case GreaterEqual extends ArduinoBinaryOperator(">=")
  case ShiftLeft extends ArduinoBinaryOperator("<<")
  case ShiftRight extends ArduinoBinaryOperator(">>")
  case Plus extends ArduinoBinaryOperator("+")
  case Minus extends ArduinoBinaryOperator("-")
  case Times extends ArduinoBinaryOperator("*")
  case Divide extends ArduinoBinaryOperator("/")
  case Remainder extends ArduinoBinaryOperator("%")
}

private[conversion] object ArduinoBinaryOperator {
  def bySymbol(symbol: String): ArduinoBinaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Arduino C operator $symbol"))

  /** The operator of a compound assignment `op=`, or none for `=`. */
  def ofAssignment(symbol: String): Option[ArduinoBinaryOperator] = Option.when(symbol != "=")(bySymbol(symbol.dropRight(1)))
}

private[conversion] final case class ArduinoBinary[P](origin: Origin, left: ArduinoExpression[P], operator: ArduinoBinaryOperator, right: ArduinoExpression[P])
  extends ArduinoExpression[P] with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(left, right)
}

private[conversion] enum ArduinoUnaryOperator(val symbol: String) {
  case Not extends ArduinoUnaryOperator("!")
  case Negate extends ArduinoUnaryOperator("-")
  case Plus extends ArduinoUnaryOperator("+")
  case Complement extends ArduinoUnaryOperator("~")
}

private[conversion] object ArduinoUnaryOperator {
  def bySymbol(symbol: String): ArduinoUnaryOperator =
    values.find(_.symbol == symbol).getOrElse(throw IllegalArgumentException(s"Unknown Arduino C operator $symbol"))
}

private[conversion] final case class ArduinoUnary[P](origin: Origin, operator: ArduinoUnaryOperator, operand: ArduinoExpression[P]) extends ArduinoExpression[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `i++`, `--i`: as a statement or a loop's update normalizing makes it `i = i + 1`; inside other expressions it stays
  * (and has no shared form).
  */
private[conversion] final case class ArduinoUpdate[P <: UpToNormalized](origin: Origin, operand: ArduinoExpression[P], increment: Boolean, prefix: Boolean)
  extends ArduinoExpression[P] with ArduinoUpToNormalizedNode[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

/** `(int) x`, also the functional cast `int(x)` is a call. */
private[conversion] final case class ArduinoCast[P](origin: Origin, arduinoType: ArduinoType, operand: ArduinoExpression[P]) extends ArduinoExpression[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(operand)
}

private[conversion] final case class ArduinoParenthesized[P](origin: Origin, expression: ArduinoExpression[P]) extends ArduinoExpression[P]
  with ArduinoInEveryPhase[P] {
  override def children: Seq[GenericAstElement] = Seq(expression)
}
