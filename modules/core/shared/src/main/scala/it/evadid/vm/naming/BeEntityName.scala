package it.evadid.vm.naming

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMap
import upickle.default.*

sealed trait BeEntityName derives ReadWriter{

  def getNameIn(humanLanguage: HumanLanguage, namingStyle: NamingStyle): String

  def universalInterpretation(): String = getNameIn(English, NamingStyle.SnakeCase)

  /** The name as written in `humanLanguage`, before a naming style normalizes its case and separators. */
  def spelling(humanLanguage: HumanLanguage = English): String

  /** Every spelling this name has, in any human language. */
  def spellings: Seq[String]

  /** Whether `written` spells this name in some human language, whatever its naming style (`drawSquare`, `draw_square`). */
  def isSpelledAs(written: String): Boolean = {
    val parts = NamingStyle.fromAnyNotationToParts(written).map(_.toLowerCase)
    spellings.exists(spelling => NamingStyle.fromAnyNotationToParts(spelling).map(_.toLowerCase) == parts)
  }

  def asLanguageMap(namingStyle: NamingStyle): LanguageMap[HumanLanguage] = LanguageMap.mapBasedLanguageMap(
    AppLanguage.humanLanguages.map(language => language -> getNameIn(language, namingStyle)).toMap
  )

}

object BeEntityName {

  def fromCodeString(stringInCode: String): BeEntityName = fromUniversalNameInParts(stringInCode)

  def fromLiteral(literalName: String): BeEntityName = BeEntityNameLiteral(literalName)

  def fromUniversalNameInParts(universalNameInParts: String): BeEntityName = BeEntityNamePartsBased(LanguageMap.universalMap(universalNameInParts))

  def fromMapInCodeNotation(partsMap: LanguageMap[HumanLanguage]): BeEntityName = BeEntityNamePartsBased(partsMap)

  def fromMapInCodeNotation(partsMap: Map[HumanLanguage, String]): BeEntityName = BeEntityNamePartsBased(LanguageMap.mapBasedLanguageMap(partsMap))

  @upickle.implicits.key("BeEntityNamePartsBased")
  private case class BeEntityNamePartsBased(languageMapWithPartsString: LanguageMap[HumanLanguage]) extends BeEntityName derives upickle.default.ReadWriter {

    override def getNameIn(humanLanguage: HumanLanguage, namingStyle: NamingStyle): String = {
      val partsString: String = languageMapWithPartsString.getInLanguage(humanLanguage)
      val parts: List[String] = NamingStyle.fromAnyNotationToParts(partsString)
      namingStyle.applyStyle(parts)
    }

    override def spelling(humanLanguage: HumanLanguage): String = languageMapWithPartsString.getInLanguage(humanLanguage)

    override def spellings: Seq[String] = languageMapWithPartsString.entries.map(_.content.asString)
  }

  @upickle.implicits.key("BeEntityNameLiteral")
  private case class BeEntityNameLiteral(literalName: String) extends BeEntityName derives upickle.default.ReadWriter {
    override def getNameIn(humanLanguage: HumanLanguage, namingStyle: NamingStyle): String = literalName

    override def spelling(humanLanguage: HumanLanguage): String = literalName

    override def spellings: Seq[String] = Seq(literalName)
  }

}
