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

  /** The name as the Snap project it was read from spells it, where Snap's spelling is no naming style's (`my var`). */
  def snapName: Option[String]

  /** This name, read from a Snap project that spells it `written`. Names other than in a naming style keep it. */
  def readFromSnap(written: String): BeEntityName

  /** The name as Snap writes it: its Snap spelling, else its snake_case spelling in `humanLanguage`. */
  def snapNameIn(humanLanguage: HumanLanguage): String = snapName.getOrElse(getNameIn(humanLanguage, NamingStyle.SnakeCase))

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

  /** A name of parts per human language. Its Snap spelling is presentation only: names equal by their parts. */
  @upickle.implicits.key("BeEntityNamePartsBased")
  private case class BeEntityNamePartsBased(languageMapWithPartsString: LanguageMap[HumanLanguage], snapName: Option[String] = None)
      extends BeEntityName derives upickle.default.ReadWriter {

    override def readFromSnap(written: String): BeEntityName =
      if written == universalInterpretation() then copy(snapName = None) else copy(snapName = Some(written))

    override def equals(other: Any): Boolean = other match {
      case name: BeEntityNamePartsBased => name.languageMapWithPartsString == languageMapWithPartsString
      case _ => false
    }

    override def hashCode(): Int = languageMapWithPartsString.hashCode()

    // Printed without the Snap spelling, as equality ignores it; the GdP deployed version's fingerprints of block
    // programs printed names so (GdpDeployedData).
    override def toString: String = s"BeEntityNamePartsBased($languageMapWithPartsString)"

    /** A constant's spelling (`DEFAULT`, `MAX_SIZE`, [[NamingStyle.isConstant]]) is kept in every naming style. */
    override def getNameIn(humanLanguage: HumanLanguage, namingStyle: NamingStyle): String = {
      val partsString: String = languageMapWithPartsString.getInLanguage(humanLanguage)
      if NamingStyle.isConstant(partsString) then partsString
      else namingStyle.applyStyle(NamingStyle.fromAnyNotationToParts(partsString))
    }

    override def spelling(humanLanguage: HumanLanguage): String = languageMapWithPartsString.getInLanguage(humanLanguage)

    override def spellings: Seq[String] = languageMapWithPartsString.entries.map(_.content.asString)
  }

  @upickle.implicits.key("BeEntityNameLiteral")
  private case class BeEntityNameLiteral(literalName: String) extends BeEntityName derives upickle.default.ReadWriter {
    override def snapName: Option[String] = None

    override def readFromSnap(written: String): BeEntityName = this
    override def getNameIn(humanLanguage: HumanLanguage, namingStyle: NamingStyle): String = literalName

    override def spelling(humanLanguage: HumanLanguage): String = literalName

    override def spellings: Seq[String] = Seq(literalName)
  }

}
