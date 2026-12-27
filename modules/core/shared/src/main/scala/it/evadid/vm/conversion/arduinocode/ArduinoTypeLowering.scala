package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.arduinocode.ArduinoType.{ArrayOf, Const, Named, PointerTo, Primitive, ReferenceTo, Unsigned}
import it.evadid.vm.conversion.neutral.NeutralType

/** Arduino C's declared types as the shared tree's ([[NeutralType]]): every whole number is an `Integer`, `float` and
  * `double` are `Numeric`, texts (`String`, `char[]`, `char*`, decision C6) are `Text`, arrays are lists, a struct is
  * the class of its name, and a pointer or reference to one reads as the struct itself (decision C1b). Adjusting has
  * left only types with a shared form ([[ArduinoUnsupported.declaredType]]).
  */
private[conversion] object ArduinoTypeLowering {
  def lowered(value: ArduinoType): NeutralType = value match {
    case Const(qualified) => lowered(qualified)
    case _ if ArduinoType.isText(value) => NeutralType.Text
    case Primitive.Bool => NeutralType.Boolean
    case Primitive.Float | Primitive.Double => NeutralType.Numeric
    case _: Primitive | _: Unsigned => NeutralType.Integer
    case ArduinoType.Void => NeutralType.Unit
    case ArduinoType.Text => NeutralType.Text
    case Named(name) => NeutralType.Named(name)
    case ArrayOf(element, _) => NeutralType.ListOf(lowered(element))
    case PointerTo(element) => lowered(element)
    case ReferenceTo(element) => lowered(element)
  }

  /** A function's result type: none for `void`. */
  def result(value: ArduinoType): Option[NeutralType] = Option.unless(ArduinoType.unqualified(value) == ArduinoType.Void)(lowered(value))
}
