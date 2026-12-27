package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.diagnostics.UnsupportedReason as Reason
import it.evadid.vm.conversion.arduinocode.ArduinoType.{ArrayOf, Const, Named, PointerTo, Primitive, ReferenceTo}

/** Which valid Arduino C has no shared form, and why, as [[it.evadid.vm.conversion.javacode.JavaUnsupported]] says for
  * Java. The adjusting step ([[AdjustArduinoUnsupported]]) asks here for each declaration, statement and expression;
  * the constructs that never have a shared form (their nodes exist up to Normalized) always have a reason here.
  * Pointers are the exception: a pointer to a struct or an array reads as a reference to it (decision C1b), which adjusting decides
  * from the declared types ([[ArduinoTypes]]). Structs are not supported for now ([[structsSupported]]).
  */
private[conversion] object ArduinoUnsupported {
  /** Whether structs are supported. Not for now: no task needs them yet, and the shared tree does not keep that C
    * copies a struct on assignment. Until then each struct type, definition and member access has the reason
    * [[Reason.ArduinoStructs]], and [[BeToArduino]] writes no class; reading and converting them stays in place.
    */
  val structsSupported = false

  private def structs: Option[Reason] = Option.unless(structsSupported)(Reason.ArduinoStructs)

  /** The file every sketch includes implicitly. */
  val arduinoHeader = "Arduino.h"

  /** Why a declared type has no shared form: a struct, also behind a pointer or reference, while
    * [[structsSupported]] does not hold, a pointer to anything else, a reference to anything but an array or text, and a single
    * `char` (as in Java, [[Reason.CharType]]).
    */
  def declaredType(declared: ArduinoType): Option[Reason] = declared match {
    case Const(qualified) => declaredType(qualified)
    case _ if ArduinoType.isText(declared) => None
    case _: Named => structs
    case PointerTo(element) => ArduinoType.unqualified(element) match {
      case _: Named => structs
      case other => Some(Reason.Construct(s"${other.spelling}*"))
    }
    case ReferenceTo(element) => ArduinoType.unqualified(element) match {
      case _: Named => structs
      case _: ArrayOf | ArduinoType.Text => None
      case other => Some(Reason.Construct(s"${other.spelling}&"))
    }
    case ArrayOf(element, _) => declaredType(element)
    case Primitive.Char => Some(Reason.CharType)
    case _ => None
  }

  /** Why a statement has no shared form; prototypes are left out by adjusting, not unsupported. */
  def statement[P](statement: ArduinoStatement[P]): Option[Reason] = statement match {
    case _: ArduinoDirective[?] => Some(Reason.Construct("#define"))
    case ArduinoInclude(_, file) if file != arduinoHeader => Some(Reason.Imports)
    case _: ArduinoDoWhile[?] => Some(Reason.Construct("do ... while"))
    case _: ArduinoSwitch[?] => Some(Reason.Construct("switch"))
    case _: ArduinoBlockStatement[?] => Some(Reason.NestedBlocks)
    case _: ArduinoBreak[?] | _: ArduinoContinue[?] => Some(Reason.NoSharedStatement)
    case variable: ArduinoVariableDeclaration[P] => declaredType(variable.arduinoType)
    case function: ArduinoFunctionDef[P] => (function.returnType +: function.parameters.map(_.arduinoType)).flatMap(declaredType).headOption
    case struct: ArduinoStructDef[P] => structs.orElse(struct.fields.map(_.arduinoType).flatMap(declaredType).headOption)
    case _ => None
  }

  /** Why an expression has no shared form, as far as its own syntax tells; `&` and `*` are decided by adjusting. */
  def expression[P](expression: ArduinoExpression[P]): Option[Reason] = expression match {
    case _: ArduinoConditional[?] => Some(Reason.ConditionalExpressions)
    case _: ArduinoMember[?] => structs
    case ArduinoSizeof(_, operand) => Some(Reason.Construct(s"sizeof($operand)"))
    case _: ArduinoUpdate[?] => Some(Reason.NestedIncrement)
    case ArduinoCall(_, _, "", _, _) => Some(Reason.CalledValue)
    case ArduinoLiteral(_, ArduinoLiteralKind.OtherNumber, raw) => ArduinoNumberLiteral.read(raw).left.toOption
    case ArduinoLiteral(_, ArduinoLiteralKind.Character, _) => Some(Reason.CharType)
    case ArduinoCast(_, cast, _) => ArduinoType.unqualified(cast) match {
      case _: Primitive | _: ArduinoType.Unsigned => None
      case other => Some(Reason.Construct(s"(${other.spelling})"))
    }
    case _ => None
  }
}

/** The declared types of the names in scope, as far as adjusting needs them to read pointers (decision C1b): the
  * sketch's globals, and in a function also its parameters and locals. Names a function declares twice in nested
  * blocks share one entry, the first; the binder checks the program's types.
  */
private[conversion] final case class ArduinoTypes(declared: Map[String, ArduinoType]) {
  def of(name: String): Option[ArduinoType] = declared.get(name).map(ArduinoType.unqualified)

  /** Whether `&name` reads as `name`: a struct or an array. */
  def referable(name: String): Boolean = of(name).exists {
    case _: Named | _: ArrayOf => true
    case _ => false
  }

  /** Whether `*name` reads as `name`: a pointer to a struct. */
  def pointsToStruct(name: String): Boolean = of(name).exists {
    case PointerTo(element) => ArduinoType.unqualified(element).isInstanceOf[Named]
    case _ => false
  }

  def ++(more: Map[String, ArduinoType]): ArduinoTypes = ArduinoTypes(more ++ declared)
}

private[conversion] object ArduinoTypes {
  /** The globals of `sketch`. */
  def globals[P](sketch: ArduinoSketch[P]): ArduinoTypes =
    ArduinoTypes(sketch.statements.collect { case variable: ArduinoVariableDeclaration[P] => variable.name -> variable.arduinoType }.toMap)

  /** `function`'s parameters and locals. */
  def within[P](function: ArduinoFunctionDef[P]): Map[String, ArduinoType] =
    (function.parameters ++ function.body.toSeq.flatMap(_.subtree.collect { case variable: ArduinoVariableDeclaration[P] @unchecked => variable }))
      .reverse.map(variable => variable.name -> variable.arduinoType).toMap
}
