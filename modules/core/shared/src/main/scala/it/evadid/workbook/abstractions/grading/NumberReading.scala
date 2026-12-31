package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.number.{BaseUnit, MeasureUnit, NumberBound, NumberUnit, ReadNumber, SiPrefix}
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** How a field that accepts a number shows the learner the number it read ([[ReadNumber]]), in the learner's language:
  * „gelesen als: ca. 100 500,5 Tonnen“. The decimal mark, the bounds and the names of units and prefixes are entries
  * `NumberReading-…` of the `interactionEditor` map; a prefixed unit's name is its prefix's name followed by its own
  * (Kilo + wattstunden); a custom unit stands as the learner wrote it.
  */
object NumberReading {
  /** Digits are grouped by a narrow no-break space in every language: [[ReadNumber]] reads spaces as grouping, while a
    * `.` or `,` once in a number is its decimal mark, so a shown number typed back in reads the same.
    */
  private val groupSeparator = "\u202f"

  def text(read: ReadNumber, texts: LanguageTexts): String = {
    val number = (formatted(read.value, texts) +: read.unit.map {
      case NumberUnit.Measure(unit) => unitName(unit, texts)
      case NumberUnit.Custom(words) => words
    }.toList).mkString(" ")
    val shown = name(read.bound).fold(number)(bound => texts.text(bound, List(number)))
    texts.text(InteractionEditorLabel.NumberReading("ReadAs"), List(shown))
  }

  private def formatted(value: BigDecimal, texts: LanguageTexts): String = {
    val plain = value.bigDecimal.toPlainString
    val (sign, unsigned) = if plain.startsWith("-") then ("-", plain.drop(1)) else ("", plain)
    val (whole, fraction) = unsigned.split('.') match {
      case Array(w, f) => (w, Some(f))
      case parts => (parts.head, None)
    }
    val grouped = whole.reverse.grouped(3).map(_.reverse).toList.reverse.mkString(groupSeparator)
    sign + grouped + fraction.fold("")(texts.text(InteractionEditorLabel.NumberReading("DecimalMark")) + _)
  }

  private def unitName(unit: MeasureUnit, texts: LanguageTexts): String = {
    val own = texts.text(name(unit.base))
    unit.prefix.fold(own)(prefix => texts.text(name(prefix)) + own.take(1).toLowerCase + own.drop(1))
  }

  private def name(bound: NumberBound): Option[LanguageMapContentId] = bound match {
    case NumberBound.Exact => None
    case NumberBound.Approximately => Some(InteractionEditorLabel.NumberReading("Approximately"))
    case NumberBound.AtLeast => Some(InteractionEditorLabel.NumberReading("AtLeast"))
    case NumberBound.AtMost => Some(InteractionEditorLabel.NumberReading("AtMost"))
    case NumberBound.Above => Some(InteractionEditorLabel.NumberReading("Above"))
    case NumberBound.Below => Some(InteractionEditorLabel.NumberReading("Below"))
  }

  /** The name a reading shows for `unit`, from the language maps. The words a learner may write stay in [[BaseUnit]]:
    * reading must not depend on loaded texts and accepts every language's words at once. */
  private def name(unit: BaseUnit): LanguageMapContentId = unit match {
    case BaseUnit.Metre => InteractionEditorLabel.NumberReading("UnitMetre")
    case BaseUnit.Gram => InteractionEditorLabel.NumberReading("UnitGram")
    case BaseUnit.Tonne => InteractionEditorLabel.NumberReading("UnitTonne")
    case BaseUnit.Second => InteractionEditorLabel.NumberReading("UnitSecond")
    case BaseUnit.Minute => InteractionEditorLabel.NumberReading("UnitMinute")
    case BaseUnit.Hour => InteractionEditorLabel.NumberReading("UnitHour")
    case BaseUnit.Litre => InteractionEditorLabel.NumberReading("UnitLitre")
    case BaseUnit.Watt => InteractionEditorLabel.NumberReading("UnitWatt")
    case BaseUnit.WattHour => InteractionEditorLabel.NumberReading("UnitWattHour")
    case BaseUnit.Byte => InteractionEditorLabel.NumberReading("UnitByte")
    case BaseUnit.Percent => InteractionEditorLabel.NumberReading("UnitPercent")
    case BaseUnit.Euro => InteractionEditorLabel.NumberReading("UnitEuro")
  }

  private def name(prefix: SiPrefix): LanguageMapContentId = prefix match {
    case SiPrefix.Tera => InteractionEditorLabel.NumberReading("PrefixTera")
    case SiPrefix.Giga => InteractionEditorLabel.NumberReading("PrefixGiga")
    case SiPrefix.Mega => InteractionEditorLabel.NumberReading("PrefixMega")
    case SiPrefix.Kilo => InteractionEditorLabel.NumberReading("PrefixKilo")
    case SiPrefix.Centi => InteractionEditorLabel.NumberReading("PrefixCenti")
    case SiPrefix.Milli => InteractionEditorLabel.NumberReading("PrefixMilli")
  }
}
