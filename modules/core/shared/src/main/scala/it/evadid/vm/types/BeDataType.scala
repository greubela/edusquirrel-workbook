package it.evadid.vm.types

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import it.evadid.vm.naming.{BeEntityName, ErrorKind, ErrorNames, NamingStyle, SourceNames}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.error.SerializedException
import upickle.ReadWriter
import upickle.default.*
import it.evadid.core.util.io.serializer.DefaultSerializer
import scala.util.Try

sealed trait BeDataType {

  def formatTypeForDisplay: LanguageMap[ProgrammingLanguage]

  def formatValueForDisplay(valueStr: String): LanguageMap[ProgrammingLanguage]


  def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible

  def isValidLiteral(valueStr: String): Boolean

  /** The classes this type names, a collection's in its items' types. */
  final def classes: Set[BeEntityName] = this match {
    case BeDataType.ClassType(name) => Set(name)
    case BeDataType.ListType(element) => element.classes
    case BeDataType.SetType(element) => element.classes
    case BeDataType.DictType(key, value) => key.classes ++ value.classes
    case BeDataType.BeUnionAllowedTypes(types) => types.flatMap(_.classes).toSet
    case _ => Set.empty
  }

}


object BeDataType {

  /** Atomic types are saved by their registered name, e.g. `"Int"`. */
  private given rwAtom: ReadWriter[BeDataTypeAtomic] = readwriter[String].bimap[BeDataTypeAtomic](
    atomic => atomicTypes.all.find(_.dataType eq atomic).map(_.persistedName)
      .getOrElse(throw new IllegalArgumentException("Cannot serialize an unregistered atomic data type")),
    name => atomicTypes.read(name).dataType)

  // Atomic and singleton codecs write JSON strings. They cannot be merged by
  // macroRW, which requires case-class readers for every sealed-trait member.
  given rw: ReadWriter[BeDataType] = readwriter[ujson.Value].bimap[BeDataType](
    {
      case AnyType => ujson.Str("AnyType")
      case atomic: BeDataTypeAtomic => writeJs(atomic)(using rwAtom)
      case named: ClassType => writeJs(named)
      case union: BeUnionAllowedTypes => writeJs(union)
      case list: ListType => ujson.Obj("listOf" -> writeJs[BeDataType](list.element)(using rw))
      case set: SetType => ujson.Obj("setOf" -> writeJs[BeDataType](set.element)(using rw))
      case dict: DictType => ujson.Obj("dictOf" -> ujson.Obj("key" -> writeJs[BeDataType](dict.key)(using rw), "value" -> writeJs[BeDataType](dict.value)(using rw)))
    },
    {
      case ujson.Str("AnyType") => AnyType
      case json: ujson.Str => JsonText.read[BeDataTypeAtomic](json)(using rwAtom)
      case json: ujson.Obj if json.obj.contains("className") => JsonText.read[ClassType](json)
      case json: ujson.Obj if json.obj.contains("listOf") => ListType(JsonText.read[BeDataType](json("listOf"))(using rw))
      case json: ujson.Obj if json.obj.contains("setOf") => SetType(JsonText.read[BeDataType](json("setOf"))(using rw))
      case json: ujson.Obj if json.obj.contains("dictOf") =>
        DictType(JsonText.read[BeDataType](json("dictOf")("key"))(using rw), JsonText.read[BeDataType](json("dictOf")("value"))(using rw))
      case json: ujson.Obj => JsonText.read[BeUnionAllowedTypes](json)
      case _ => throw new IllegalArgumentException("Invalid data type representation")
    }
  )

  given rwUnion: ReadWriter[BeUnionType] = rw.bimap[BeUnionType](
    union => union,
    {
      case union: BeUnionType => union
      case _ => throw new IllegalArgumentException("Expected a union data type")
    }
  )

  sealed trait BeUnionType extends BeDataType {

  }


  @upickle.implicits.key("ClassType")
  case class ClassType(className: BeEntityName) extends BeUnionType derives ReadWriter {
    /** The class's name with capital initials, as every language writes it (`math` → `Math`). */
    def capitalized: String = NamingStyle.fromAnyNotationToParts(className.universalInterpretation()).map(_.capitalize).mkString

    /** [[capitalized]], kept apart where a text language uses the name itself ([[SourceNames.identifier]]: `Math_` in Java);
      * an error's class as the language calls it ([[ErrorNames.nameIn]]).
      */
    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = {
      val error = ErrorKind.named(className)

      def spelled(language: ProgrammingLanguage) = language -> error.flatMap(ErrorNames.nameIn(_, language))
        .getOrElse(SourceNames.identifier(capitalized, language))

      LanguageMap.mapBasedLanguageMapWithFallback[ProgrammingLanguage](Map(spelled(Java), spelled(Python), spelled(Scala), spelled(ArduinoC)), capitalized)
    }

    def formatValueForDisplay(value: String): LanguageMap[ProgrammingLanguage] = LanguageMap.universalMap(value)

    def isValidLiteral(value: String): Boolean = false

    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = other match {
      case AnyType => AssigningPossibleWithImplicitCast(this)
      case value if value == this => AssigningPossibleWithSameType(this)
      case BeUnionAllowedTypes(types) if types.contains(this) => AssigningPossibleWithImplicitCast(this)
      case _ => AssigningNotPossible()
    }
  }

  /** A mutable, ordered list whose items are `element`s; Python `list[T]`, Java `List<T>` (also for arrays), Scala `ArrayBuffer[T]`. Values
    * of this type are references: assigning a list shares it.
    */
  case class ListType(element: BeDataType) extends BeUnionType {
    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = LanguageMap.mapBasedLanguageMapWithFallback[ProgrammingLanguage](
      Map(Python -> s"list[${element.formatTypeForDisplay.getInLanguage(Python)}]", Java -> s"List<${ListType.javaReference(element)}>",
        Scala -> s"ArrayBuffer[${element.formatTypeForDisplay.getInLanguage(Scala)}]"), "list")

    def formatValueForDisplay(value: String): LanguageMap[ProgrammingLanguage] = LanguageMap.universalMap(value)

    def isValidLiteral(value: String): Boolean = false

    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = other match {
      case value if value == this => AssigningPossibleWithSameType(this)
      // An empty or untyped list fits any list.
      case AnyType | ListType(AnyType) => AssigningPossibleWithImplicitCast(this)
      case ListType(_) if element == AnyType => AssigningPossibleWithImplicitCast(this)
      case BeUnionAllowedTypes(types) if types.contains(this) => AssigningPossibleWithImplicitCast(this)
      case _ => AssigningNotPossible()
    }
  }

  /** A mutable set of distinct `element`s, kept in insertion order; Python `set[T]`, Java `Set<T>`. Values of this type
    * are references, like lists.
    */
  case class SetType(element: BeDataType) extends BeUnionType {
    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = LanguageMap.mapBasedLanguageMapWithFallback[ProgrammingLanguage](
      Map(Python -> s"set[${element.formatTypeForDisplay.getInLanguage(Python)}]", Java -> s"Set<${ListType.javaReference(element)}>",
        Scala -> s"mutable.LinkedHashSet[${element.formatTypeForDisplay.getInLanguage(Scala)}]"), "set")

    def formatValueForDisplay(value: String): LanguageMap[ProgrammingLanguage] = LanguageMap.universalMap(value)

    def isValidLiteral(value: String): Boolean = false

    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = other match {
      case value if value == this => AssigningPossibleWithSameType(this)
      // An empty or untyped set fits any set.
      case AnyType | SetType(AnyType) => AssigningPossibleWithImplicitCast(this)
      case SetType(_) if element == AnyType => AssigningPossibleWithImplicitCast(this)
      case BeUnionAllowedTypes(types) if types.contains(this) => AssigningPossibleWithImplicitCast(this)
      case _ => AssigningNotPossible()
    }
  }

  /** A mutable map from distinct `key`s to `value`s, kept in insertion order; Python `dict[K, V]`, Java `Map<K, V>`.
    * Values of this type are references, like lists.
    */
  case class DictType(key: BeDataType, value: BeDataType) extends BeUnionType {
    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = LanguageMap.mapBasedLanguageMapWithFallback[ProgrammingLanguage](
      Map(Python -> s"dict[${key.formatTypeForDisplay.getInLanguage(Python)}, ${value.formatTypeForDisplay.getInLanguage(Python)}]",
        Java -> s"Map<${ListType.javaReference(key)}, ${ListType.javaReference(value)}>",
        Scala -> s"mutable.LinkedHashMap[${key.formatTypeForDisplay.getInLanguage(Scala)}, ${value.formatTypeForDisplay.getInLanguage(Scala)}]"), "dict")

    def formatValueForDisplay(valueStr: String): LanguageMap[ProgrammingLanguage] = LanguageMap.universalMap(valueStr)

    def isValidLiteral(valueStr: String): Boolean = false

    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = other match {
      case same if same == this => AssigningPossibleWithSameType(this)
      // An empty or untyped dictionary fits any dictionary.
      case AnyType | DictType(AnyType, AnyType) => AssigningPossibleWithImplicitCast(this)
      case DictType(_, _) if key == AnyType && value == AnyType => AssigningPossibleWithImplicitCast(this)
      case BeUnionAllowedTypes(types) if types.contains(this) => AssigningPossibleWithImplicitCast(this)
      case _ => AssigningNotPossible()
    }
  }

  object ListType {
    /** Java generics take reference types: `int` items are `Integer`s. */
    def javaReference(element: BeDataType): String = element match {
      case Int => "Integer"
      case Numeric => "Double"
      case Boolean => "Boolean"
      case other => other.formatTypeForDisplay.getInLanguage(Java)
    }
  }

  @upickle.implicits.key("AnyType")
  case object AnyType extends BeUnionType {
    private val displayMap: LanguageMap[ProgrammingLanguage] =
      LanguageMap.mapBasedLanguageMapWithFallback[ProgrammingLanguage](Map(Python -> "Any", Java -> "Object"), "Any")

    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = displayMap

    def formatValueForDisplay(valueStr: String): LanguageMap[ProgrammingLanguage] = LanguageMap.universalMap(valueStr)

    def isValidLiteral(valueStr: String): Boolean = false


    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = AssigningPossibleWithSameType(this)
  }

  // Hand-written: a union's members are written in one order, for the answer's fingerprint (DefaultSerializer.canonicalSet).
  private given ReadWriter[Set[BeDataType]] = DefaultSerializer.canonicalSet(rw)

  @upickle.implicits.key("BeUnionAllowedTypes")
  case class BeUnionAllowedTypes(dataTypes: Set[BeDataType]) extends BeUnionType derives ReadWriter {

    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = {
      val members = dataTypes.toList.sortBy(_.formatTypeForDisplay.getInLanguage(Python))
      members.map(_.formatTypeForDisplay).reduceOption { (left, right) =>
        LanguageMap.concatLanguageMaps(
          LanguageMap.concatLanguageMaps(left, LanguageMap.universalMap[ProgrammingLanguage]("|")), right
        )
      }.getOrElse(LanguageMap.universalMap[ProgrammingLanguage](""))
    }

    def formatValueForDisplay(valueStr: String): LanguageMap[ProgrammingLanguage] = LanguageMap.universalMap(valueStr)


    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = {
      other match {
        case AnyType => AssigningPossibleWithImplicitCast(this)
        case BeUnionAllowedTypes(otherTypes) => {
          val typeIntersection = BeDataType.allowedTypesIntersection(this, BeUnionAllowedTypes(otherTypes))
          if (typeIntersection.isEmpty) AssigningNotPossible()
          else if (typeIntersection.get == this) AssigningPossibleWithSameType(this)
          else AssigningPossibleWithImplicitCast(typeIntersection.get)
        }
        case named: ClassType => if dataTypes.contains(named) then AssigningPossibleWithImplicitCast(named) else AssigningNotPossible()
        case collection@(_: ListType | _: SetType | _: DictType) =>
          if dataTypes.contains(collection) then AssigningPossibleWithImplicitCast(collection) else AssigningNotPossible()
        case BeDataTypeAtomic(_, _, _, otherAllowedImplicitCasts) => {
          if (dataTypes.contains(other)) AssigningPossibleWithImplicitCast(other)
          else AssigningNotPossible()
        }
      }
    }

    def isValidLiteral(valueStr: String): Boolean = dataTypes.exists(_.isValidLiteral(valueStr))
  }


  def allowedTypesIntersection(setA: BeUnionAllowedTypes, setB: BeUnionAllowedTypes): Option[BeDataType] = {
    val intersection = setA.dataTypes.intersect(setB.dataTypes)
    if (intersection.isEmpty) None
    else if (intersection.size == 1) Some(intersection.head)
    else Some(BeUnionAllowedTypes(intersection))
  }

  def typeIntersection(typeA: BeUnionType, typeB: BeUnionType): Option[BeDataType] = {
    if (typeA == AnyType) Some(typeB)
    else if (typeB == AnyType) Some(typeA)
    else {
      def members(value: BeUnionType): BeUnionAllowedTypes = value match {
        case union: BeUnionAllowedTypes => union
        case single => BeUnionAllowedTypes(Set(single))
      }

      allowedTypesIntersection(members(typeA), members(typeB))
    }
  }

  /*trait ClassDataType extends BeDataType {
    def definedClass: BeDefineClass
  }

  case class ClassDataTypeImpl(override val definedClass: BeDefineClass) extends ClassDataType {

  }*/


  /** An atomic type saved under `persistedName`; atomic types are values, not singletons, so they are registered here. */
  private final case class AtomicTypeName(persistedName: String, dataType: BeDataTypeAtomic) extends Persisted

  private lazy val atomicTypes: PersistedNames[AtomicTypeName] = PersistedNames(List(
    AtomicTypeName("String", String), AtomicTypeName("Numeric", Numeric), AtomicTypeName("Int", Int),
    AtomicTypeName("Boolean", Boolean), AtomicTypeName("Date", Date), AtomicTypeName("Unit", Unit), AtomicTypeName("Error", Error)))

  lazy val allAtomic: Seq[BeDataTypeAtomic] = atomicTypes.all.map(_.dataType)


  case class BeDataTypeAtomic(
      val pFormatTypeForDisplay: LanguageMap[ProgrammingLanguage],
      val pFormatValueForDisplay: String => LanguageMap[ProgrammingLanguage],
      val pIsValidLiteral: String => Boolean,
      val allowImplicitCastTo: Set[BeDataType] = Set()
  ) extends BeDataType {

    def canTakeValuesFrom(other: BeDataType): BeDataTypeAssigningPossible = other match {
      case BeUnionAllowedTypes(otherTypes) => {
        if (otherTypes.contains(this)) AssigningPossibleWithImplicitCast(this)
        else AssigningNotPossible()
      }
      case AnyType => AssigningPossibleWithImplicitCast(this)
      case _: ClassType | _: ListType | _: SetType | _: DictType => AssigningNotPossible()
      case BeDataTypeAtomic(_, _, _, otherAllowedImplicitCasts) => {
        if (other == this) AssigningPossibleWithSameType(this)
        else if (otherAllowedImplicitCasts.contains(this)) AssigningPossibleWithImplicitCast(this)
        else AssigningNotPossible()
      }
    }

    def formatTypeForDisplay: LanguageMap[ProgrammingLanguage] = pFormatTypeForDisplay

    def formatValueForDisplay(valueStr: String): LanguageMap[ProgrammingLanguage] = {
      if (isValidLiteral(valueStr)) pFormatValueForDisplay(valueStr) else LanguageMap.universalMap(valueStr)
    }

    def isValidLiteral(valueStr: String): Boolean = pIsValidLiteral(valueStr)
  }

  object BeDataTypeAtomic {
    given ReadWriter[BeDataTypeAtomic] = rwAtom
  }


  val String = BeDataTypeAtomic(
    LanguageMap.mapBasedLanguageMap(Map(Python -> "str", Java -> "String", Scala -> "String", Cpp -> "String")),
    str => {
      val trimmed = str.trim
      val alreadyQuoted =
        (trimmed.length >= 2 && ((trimmed.head == '"' && trimmed.last == '"') || (trimmed.head == '\'' && trimmed.last == '\''))) ||
          (trimmed.length >= 6 && ((trimmed.startsWith("\"\"\"") && trimmed.endsWith("\"\"\"")) || (trimmed.startsWith("'''") && trimmed.endsWith("'''"))))
      val value = if (alreadyQuoted) trimmed else s"\"$str\""
      LanguageMap.universalMap(value)
    },
    str => {
      // In the block editor we treat the content of a string literal as valid even if it is not quoted,
      // because the formatter is responsible for adding quotes in text-based languages.
      // (Otherwise Serial.print/println would emit unquoted strings.)
      true
    },
    Set())

  val Numeric = BeDataTypeAtomic(
    LanguageMap.mapBasedLanguageMap(Map(Python -> "float", Java -> "double", Scala -> "Double")),
    str => LanguageMap.universalMap(BigDecimal(str.trim).toDouble.toString),
    str => Try(BigDecimal(str.trim)).isSuccess,
    Set(String))

  // Separate integer type, useful for languages like C++ where int/float matters.
  // Can be implicitly cast to Numeric (float) and String.
  val Int = BeDataTypeAtomic(
    LanguageMap.mapBasedLanguageMap(Map(Python -> "int", Java -> "int", Scala -> "Int", Cpp -> "int")),
    str => LanguageMap.universalMap(str.trim),
    str => Try(BigInt(str.trim)).isSuccess,
    Set(Numeric, String)
  )

  val Boolean = BeDataTypeAtomic(
    LanguageMap.mapBasedLanguageMap(Map(Python -> "bool", Java -> "boolean", Scala -> "Boolean")),
    str => LanguageMap.universalMap(str),
    str => {
      val trimmed = str.trim
      trimmed.equalsIgnoreCase("true") || trimmed.equalsIgnoreCase("false")
    },
    Set(String)
  )

  val Date = BeDataTypeAtomic(
    LanguageMap.mapBasedLanguageMap(Map(Python -> "date", Java -> "Date", Scala -> "java.util.Date")),
    str => LanguageMap.universalMap(str.toString),
    str => {
      val trimmed = str.trim
      val isoDatePattern = """\d{4}-\d{2}-\d{2}""".r
      isoDatePattern.matches(trimmed)
    },
    Set(String)
  )

  val Unit = BeDataTypeAtomic(
    LanguageMap.mapBasedLanguageMap(Map(Python -> "None", Java -> "void", Scala -> "Unit")),
    str => LanguageMap.universalMap(str.toString),
    str => false,
    Set(String))

  /** The type of what has none: an unparsable or unsupported expression, a literal no type accepts, a rejected
    * assignment. No literal is valid for it and it converts to no other type; type inference reads it as unknown.
    */
  val Error = BeDataTypeAtomic(LanguageMap.universalMap("Error"),
    str => LanguageMap.universalMap(str.toString), str => false, Set())

}

