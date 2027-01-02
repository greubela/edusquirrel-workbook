package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.diagnostics.UnsupportedReason as Reason

/** Scala types as the neutral layer's types. `Char` and `Byte` have no shared form, as in Java's reading
  * ([[it.evadid.vm.conversion.javacode.JavaTypeLowering]]).
  */
private[conversion] object ScalaTypeLowering {
  private val lists = Set("ArrayBuffer", "ListBuffer", "Buffer", "Array", "List", "Seq", "IndexedSeq", "Vector")
  private val sets = Set("Set", "HashSet", "LinkedHashSet")
  private val maps = Set("Map", "HashMap", "LinkedHashMap")

  /** The kinds of collections the shared tree has. */
  enum Collection {
    case List, Set, Map
  }

  /** The collection a class named `name` is, if it is one. */
  def collection(name: String): Option[Collection] =
    if lists(name) then Some(Collection.List) else if sets(name) then Some(Collection.Set) else Option.when(maps(name))(Collection.Map)

  /** The collection `value` is a type of, with the types of its items. */
  def collectionOf(value: ScalaType): Option[(Collection, Vector[ScalaType])] = value match {
    case ScalaType.Applied(constructor, arguments) => collection(constructor.name).map(_ -> arguments)
    case named: ScalaType.Named => collection(named.name).map(_ -> Vector.empty)
    case _: ScalaType.Other => None
  }

  /** Why a type has no shared form, if it has none. */
  def unsupported(value: ScalaType): Option[Reason] = value match {
    case ScalaType.Applied(_, arguments) if collectionOf(value).nonEmpty => arguments.flatMap(unsupported).headOption
    case named: ScalaType.Named => named.name match {
      case "Char" => Some(Reason.CharType)
      case "Byte" => Some(Reason.ByteType)
      case _ => None
    }
    case _ => Some(Reason.GenericType(value.spelling))
  }

  /** `value` as the neutral layer's type as far as it has one; a type without a shared form is any value. */
  def erased(value: ScalaType): NeutralType = collectionOf(value) match {
    case Some((Collection.List, items)) => NeutralType.ListOf(items.headOption.fold(NeutralType.AnyValue)(erased))
    case Some((Collection.Set, items)) => NeutralType.SetOf(items.headOption.fold(NeutralType.AnyValue)(erased))
    case Some((Collection.Map, Vector(key, item))) => NeutralType.DictOf(erased(key), erased(item))
    case Some((Collection.Map, _)) => NeutralType.DictOf(NeutralType.AnyValue, NeutralType.AnyValue)
    case None => value match {
      case named: ScalaType.Named => named.name match {
        case "Int" | "Long" | "Short" => NeutralType.Integer
        case "Double" | "Float" => NeutralType.Numeric
        case "Boolean" => NeutralType.Boolean
        case "String" => NeutralType.Text
        case "Date" | "LocalDate" => NeutralType.Date
        case "Unit" | "Null" => NeutralType.Unit
        case "Any" | "AnyRef" | "AnyVal" | "Matchable" | "Object" | "Char" | "Byte" => NeutralType.AnyValue
        case name => NeutralType.Named(name)
      }
      case _ => NeutralType.AnyValue
    }
  }
}
