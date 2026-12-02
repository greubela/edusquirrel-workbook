package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.neutral.NeutralType

/** Java types as the neutral layer's types. `char` and `byte` (also boxed, or as items) have no shared form, as Python has
  * neither type.
  */
private[javacode] object JavaTypeLowering {
  /** Why a Java type has no shared form, if it has none. */
  def unsupported(value: JavaType): Option[String] = value match {
    case JavaType.ArrayOf(element) => unsupported(element)
    case JavaType.ListOf(_, element) => element.flatMap(unsupported)
    case JavaType.SetOf(_, element) => element.flatMap(unsupported)
    case JavaType.MapOf(_, types) => types.flatMap((key, value) => unsupported(key).orElse(unsupported(value)))
    case JavaType.Generic(_, _, arguments) if arguments.exists(_.isInstanceOf[JavaType.Wildcard]) => Some("Wildcard type arguments (?) are not supported.")
    case generic: JavaType.Generic => Some(JavaUnsupported.genericType(generic))
    case _: JavaType.Wildcard => Some("Wildcard type arguments (?) are not supported.")
    case JavaType.Primitive.Char | JavaType.Named("Character") => Some("The Java type char is not supported: Python has no character type.")
    case JavaType.Primitive.Byte | JavaType.Named("Byte") => Some("The Java type byte is not supported: Python has no byte type.")
    case _ => None
  }

  /** @throws ProgrammingConversionException for a type without a shared form */
  def lowered(value: JavaType): NeutralType = value match {
    case JavaType.ArrayOf(element) => NeutralType.ListOf(lowered(element))
    case JavaType.ListOf(_, element) => NeutralType.ListOf(element.fold(NeutralType.AnyValue)(lowered))
    case JavaType.SetOf(_, element) => NeutralType.SetOf(element.fold(NeutralType.AnyValue)(lowered))
    case JavaType.MapOf(_, types) => types.fold(NeutralType.DictOf(NeutralType.AnyValue, NeutralType.AnyValue))((key, value) =>
      NeutralType.DictOf(lowered(key), lowered(value)))
    case JavaType.Primitive.Short | JavaType.Primitive.Int | JavaType.Primitive.Long => NeutralType.Integer
    case JavaType.Primitive.Float | JavaType.Primitive.Double => NeutralType.Numeric
    case JavaType.Primitive.Boolean => NeutralType.Boolean
    case JavaType.Text => NeutralType.Text
    case JavaType.Void => NeutralType.Unit
    case other if unsupported(other).nonEmpty => throw ProgrammingConversionException.unsupported(unsupported(other).get)
    case JavaType.Named(name) => name match {
      case "Object" => NeutralType.AnyValue
      case "Void" | "java.lang.Void" => NeutralType.Unit
      // Boxed items of generic lists.
      case "Integer" | "Long" | "Short" => NeutralType.Integer
      case "Double" | "Float" => NeutralType.Numeric
      case "Boolean" => NeutralType.Boolean
      case "Date" | "LocalDate" => NeutralType.Date
      case other => NeutralType.Named(other)
    }
    case other => throw ProgrammingConversionException.unsupported(unsupported(other).getOrElse(s"The Java type ${other.spelling} is not supported."))
  }

  /** The value Java gives a new array item of `element` type. */
  def defaultItem(element: NeutralType): String = element match {
    case NeutralType.Integer | NeutralType.Numeric => "0"
    case NeutralType.Boolean => "False"
    case NeutralType.Text => throw ProgrammingConversionException.unsupported("New String arrays hold null items, which have no shared form. Initialize them with {...}.")
    case _ => throw ProgrammingConversionException.unsupported("Arrays of this item type need their items, for example {a, b}.")
  }
}
