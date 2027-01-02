package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.diagnostics.UnsupportedReason as Reason
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.conversion.intrinsics.OperatorIntrinsics
import it.evadid.vm.conversion.arduinocode.ArduinoType.{ArrayOf, Const, Named, PointerTo, Primitive, ReferenceTo}

/** Which valid Arduino C has no shared form, and why, as [[it.evadid.vm.conversion.javacode.JavaUnsupported]] says for
  * Java. The adjusting step ([[AdjustArduinoUnsupported]]) asks here for each declaration, statement and expression;
  * the constructs that never have a shared form (their nodes exist up to Normalized) always have a reason here.
  * Pointers are the exception: a pointer to a struct or an array reads as a reference to it (decision C1b), which adjusting decides
  * from the declared types ([[ArduinoTypes]]). Structs are not supported for now ([[structsSupported]]).
  *
  * Everything a node cannot do on its own is decided here. The lowering ([[ArduinoToNeutral]]) adds only reasons that
  * need more than the node: where it stands (a function or struct inside a function, an initializer list or assignment
  * used as a value), what its operands are known to be (a division or remainder of a number not known to be whole), a
  * loop that is no counting loop and updates other than by assignments, and a struct's fields, while structs are not
  * supported.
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

  /** Why a statement has no shared form, one that defines a name Arduino C has itself included; prototypes are left out by
    * adjusting, not unsupported.
    */
  def statement[P](statement: ArduinoStatement[P]): Option[Reason] = shape(statement).orElse(SourceNames.taken(statement match {
    case variable: ArduinoVariableDeclaration[P] => Seq(variable.name)
    case function: ArduinoFunctionDef[P] => function.name +: function.parameters.map(_.name)
    case struct: ArduinoStructDef[P] => struct.name +: struct.fields.map(_.name)
    case _ => Nil
  }, AppLanguage.ArduinoC))

  private def shape[P](statement: ArduinoStatement[P]): Option[Reason] = statement match {
    case _: ArduinoDirective[?] => Some(Reason.Construct("#define"))
    case ArduinoInclude(_, file) if file != arduinoHeader => Some(Reason.Imports)
    case _: ArduinoDoWhile[?] => Some(Reason.Construct("do ... while"))
    case _: ArduinoSwitch[?] => Some(Reason.Construct("switch"))
    case _: ArduinoBlockStatement[?] => Some(Reason.NestedBlocks)
    case _: ArduinoBreak[?] | _: ArduinoContinue[?] => Some(Reason.NoSharedStatement)
    case variable: ArduinoVariableDeclaration[P] => declaredType(variable.arduinoType).orElse(variable.value match {
      case Some(value) => initialized(value, variable.arduinoType)
      // C starts an array with as many zeros as its size, which only a written whole number gives.
      case None => Option.when(!sized(variable.arduinoType))(Reason.ArrayItemsNeeded)
        .orElse(Option.when(dimensions(variable.arduinoType) > 2)(Reason.Construct(variable.arduinoType.spelling)))
    })
    case ArduinoAssignment(_, target, _) if !assignable(target) => Some(Reason.AssignmentTarget)
    case ArduinoExpressionStatement(_, ArduinoAssignmentExpression(_, target, _)) if !assignable(target) => Some(Reason.AssignmentTarget)
    case function: ArduinoFunctionDef[P] => (function.returnType +: function.parameters.map(_.arduinoType)).flatMap(declaredType).headOption
    case struct: ArduinoStructDef[P] => structs.orElse(struct.fields.map(_.arduinoType).flatMap(declaredType).headOption)
    case _ => None
  }

  /** Whether every dimension of an array is a written whole number; anything else is. */
  private def sized(declared: ArduinoType): Boolean = ArduinoType.unqualified(declared) match {
    case ArrayOf(element, size) if !ArduinoType.isText(declared) => size.flatMap(_.toIntOption).nonEmpty && sized(element)
    case _ => true
  }

  /** The dimensions of an array; as in Java, more than two made by their sizes alone have no shared form. */
  private def dimensions(declared: ArduinoType): Int = ArduinoType.unqualified(declared) match {
    case ArrayOf(element, _) if !ArduinoType.isText(declared) => 1 + dimensions(element)
    case _ => 0
  }

  /** A target the shared tree assigns: a name, a member or an item, also in parentheses. */
  private def assignable[P](target: ArduinoExpression[P]): Boolean = target match {
    case _: ArduinoName[?] | _: ArduinoMember[?] | _: ArduinoSubscript[?] => true
    case ArduinoParenthesized(_, inner) => assignable(inner)
    case _ => false
  }

  /** Why `value` cannot start a variable of type `declared`: an initializer list starts an array (its items alike) or a
    * struct, nothing else.
    */
  private def initialized[P](value: ArduinoExpression[P], declared: ArduinoType): Option[Reason] = (value, ArduinoType.unqualified(declared)) match {
    case (ArduinoInitializer(_, items), ArrayOf(element, _)) if !ArduinoType.isText(declared) => items.flatMap(initialized(_, element)).headOption
    case (_: ArduinoInitializer[?], Named(_)) => None
    case (_: ArduinoInitializer[?], _) => Some(Reason.Construct("{...}"))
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
    case ArduinoUnary(_, operator, _) if OperatorIntrinsics.read(AppLanguage.ArduinoC, operator.symbol).isEmpty => Some(Reason.Operator(operator.symbol))
    case ArduinoBinary(_, _, operator, _) if operator != ArduinoBinaryOperator.Divide && operator != ArduinoBinaryOperator.Remainder &&
      OperatorIntrinsics.read(AppLanguage.ArduinoC, operator.symbol).isEmpty => Some(Reason.Operator(operator.symbol))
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
