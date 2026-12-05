package it.evadid.vm.naming

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.vm.conversion.intrinsics.{IntrinsicSpellings, SystemIntrinsics}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*

/** Hard-coded, role-separated names that the block environment can recognize without parsing user code. */
object KnownBeEntityNames {

  val classNames: List[BeEntityName] = List(
    BeEntityName.fromUniversalNameInParts("turtle"),
    BeEntityName.fromMapInCodeNotation(Map(English -> "string", German -> "zeichenkette")),
    BeEntityName.fromMapInCodeNotation(Map(English -> "integer", German -> "ganzzahl")),
    BeEntityName.fromMapInCodeNotation(Map(English -> "number", German -> "zahl")),
    BeEntityName.fromMapInCodeNotation(Map(English -> "boolean", German -> "wahrheitswert")),
    BeEntityName.fromUniversalNameInParts("list"),
    BeEntityName.fromUniversalNameInParts("tuple"),
    BeEntityName.fromUniversalNameInParts("dict"),
    BeEntityName.fromUniversalNameInParts("set"),
    BeEntityName.fromUniversalNameInParts("range"),
    BeEntityName.fromUniversalNameInParts("object")
  )


  val functionNames: List[BeEntityName] = List(
    BeEntityName.fromUniversalNameInParts("str"),
    BeEntityName.fromUniversalNameInParts("int"),
    BeEntityName.fromUniversalNameInParts("float"),
    BeEntityName.fromUniversalNameInParts("bool"),
    BeEntityName.fromUniversalNameInParts("abs"),
    SystemIntrinsics.print,
    SystemIntrinsics.printToErr,
    SystemIntrinsics.printInline,
    SystemIntrinsics.printInlineToErr,
    BeEntityName.fromUniversalNameInParts("input"),
    BeEntityName.fromUniversalNameInParts("len"),
    BeEntityName.fromUniversalNameInParts("range"),
    BeEntityName.fromUniversalNameInParts("round"),
    BeEntityName.fromUniversalNameInParts("min"),
    BeEntityName.fromUniversalNameInParts("max"),
    BeEntityName.fromUniversalNameInParts("sqrt"),
    BeEntityName.fromUniversalNameInParts("random"),
    BeEntityName.fromUniversalNameInParts("sum"),
    BeEntityName.fromUniversalNameInParts("sorted"),
    BeEntityName.fromUniversalNameInParts("enumerate"),
    BeEntityName.fromUniversalNameInParts("zip"),
    BeEntityName.fromUniversalNameInParts("type"),
    BeEntityName.fromUniversalNameInParts("isinstance")
  )

  lazy val methodNames: List[BeEntityName] =
    TurtleFunctionality.turtleClass.methods.map(_.functionTypeInfo.displayName)

  val operatorNames: List[BeEntityName] = List(
    "+", "-", "*", "/", "//", "%", "**", "@",
    "<", "<=", ">", ">=", "==", "!=",
    "&", "|", "^", "<<", ">>", "~",
    "and", "or", "not", "is", "is not", "in", "not in"
  ).map(BeEntityName.fromLiteral)

  val variableNames: List[BeEntityName] = Nil

  lazy val allNames: List[BeEntityName] = classNames ++ functionNames ++ methodNames ++ operatorNames ++ variableNames

  private val aliases: Map[String, String] = Map(
    "&&" -> "and",
    "||" -> "or",
    "!" -> "not",
    "println" -> "print",
    "printf" -> "print",
    "double" -> "number",
    "long" -> "integer",
    "short" -> "integer",
    "byte" -> "integer",
    "char" -> "string"
  )

  private val supportedStyles = List(NamingStyle.SnakeCase, NamingStyle.CamelCase)
  private lazy val canonicalLookup: Map[String, BeEntityName] = allNames.flatMap { name =>
    AppLanguage.humanLanguages.flatMap { language =>
      supportedStyles.map(style => normalize(name.getNameIn(language, style)) -> name)
    }
  }.toMap

  private lazy val lookup: Map[String, BeEntityName] =
    canonicalLookup ++ aliases.flatMap { case (alias, canonical) =>
      canonicalLookup.get(normalize(canonical)).map(alias -> _)
    }

  /** The known name `name` means: a call the intrinsic registry reads by name (turtle commands, console output, with
    * their aliases), or else one of these names in any human language and naming style.
    */
  def byName(name: String): Option[BeEntityName] =
    IntrinsicSpellings.named(name).map(_.name).orElse(lookup.get(normalize(name)))

  private def normalize(name: String): String = name.trim.toLowerCase
}
