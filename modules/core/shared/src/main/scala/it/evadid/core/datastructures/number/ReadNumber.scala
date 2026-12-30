package it.evadid.core.datastructures.number

/** What a unit measures; numbers of one quantity convert into each other, numbers of different ones do not. */
enum Quantity {
  case Length, Mass, Time, Volume, Power, Energy, Data, Ratio, Money
}

/** A unit a learner may write after a number: its `symbol`, what it measures and its size in the quantity's base unit.
  * `prefixed` units take the SI prefixes ([[SiPrefix]]): `km`, `kWh`, `Mt`.
  */
enum BaseUnit(val symbol: String, val quantity: Quantity, val factor: BigDecimal, val prefixed: Boolean) {
  case Metre extends BaseUnit("m", Quantity.Length, 1, true)
  case Gram extends BaseUnit("g", Quantity.Mass, 1, true)
  case Tonne extends BaseUnit("t", Quantity.Mass, BigDecimal(1000000), true)
  case Second extends BaseUnit("s", Quantity.Time, 1, true)
  case Minute extends BaseUnit("min", Quantity.Time, 60, false)
  case Hour extends BaseUnit("h", Quantity.Time, 3600, false)
  case Litre extends BaseUnit("l", Quantity.Volume, 1, true)
  case Watt extends BaseUnit("W", Quantity.Power, 1, true)
  case WattHour extends BaseUnit("Wh", Quantity.Energy, 1, true)
  case Byte extends BaseUnit("B", Quantity.Data, 1, true)
  case Percent extends BaseUnit("%", Quantity.Ratio, 1, false)
  case Euro extends BaseUnit("€", Quantity.Money, 1, false)
}

enum SiPrefix(val symbol: String, val factor: BigDecimal) {
  case Tera extends SiPrefix("T", BigDecimal("1e12"))
  case Giga extends SiPrefix("G", BigDecimal("1e9"))
  case Mega extends SiPrefix("M", BigDecimal("1e6"))
  case Kilo extends SiPrefix("k", BigDecimal(1000))
  case Centi extends SiPrefix("c", BigDecimal("0.01"))
  case Milli extends SiPrefix("m", BigDecimal("0.001"))
}

/** A unit as written: a base unit, optionally with a prefix. */
final case class MeasureUnit(prefix: Option[SiPrefix], base: BaseUnit) {
  def symbol: String = prefix.fold("")(_.symbol) + base.symbol

  /** The size of this unit in its quantity's base unit. */
  def factor: BigDecimal = prefix.fold(BigDecimal(1))(_.factor) * base.factor
}

object MeasureUnit {
  val all: Seq[MeasureUnit] = BaseUnit.values.toSeq.flatMap(base =>
    MeasureUnit(None, base) +: (if base.prefixed then SiPrefix.values.toSeq.map(prefix => MeasureUnit(Some(prefix), base)) else Nil))

  /** The unit `symbol` names: written exactly so, or else the only unit it names regardless of letter case (`kwh`, not
    * `mwh`, which could be milli- or megawatt hours). */
  def parse(symbol: String): Option[MeasureUnit] =
    all.find(_.symbol == symbol).orElse(all.filter(_.symbol.equalsIgnoreCase(symbol)) match {
      case Seq(only) => Some(only)
      case _ => None
    })
}

/** A number as a learner wrote it, read in the one way every check and display reads it ([[ReadNumber.parse]]):
  * its value, whether it was marked as approximate and the unit after it, if a known one.
  */
final case class ReadNumber(value: BigDecimal, approximate: Boolean, unit: Option[MeasureUnit]) {
  /** The value in `expected`'s unit: converted from a unit of the same quantity; a missing unit or one of another
    * quantity is ignored, so the value counts as written in `expected`. */
  def in(expected: MeasureUnit): BigDecimal = unit.filter(_.base.quantity == expected.base.quantity)
    .fold(value)(own => value * own.factor / expected.factor)
}

object ReadNumber {
  private val approximateMarks = List("ca.", "ca", "circa", "approx.", "approx", "≈", "~")
  /** Spaces (also no-break and narrow ones, as the field shows numbers) and apostrophes group digits. */
  private val groupMarks = Set(' ', '\u00a0', '\u202f', '\'', '’')
  private val digitMarks = groupMarks ++ Set('.', ',')

  /** The number `text` holds, if it is one: an optional mark of approximation (`ca.`, `≈`, `~`, `approx.`), the number
    * and an optional word or unit after it. Spaces and apostrophes group digits. Where both `.` and `,` occur, the
    * later one is the decimal mark; one that occurs several times groups digits (`1.000.000`), one that occurs once is
    * the decimal mark (`65.536` is 65,536): one reading in every language, which the field shows so that a learner sees
    * how it was read. A word that is no known unit (`2,4 Blöcke`) is read as no unit.
    */
  def parse(text: String): Option[ReadNumber] = {
    val trimmed = text.trim
    val mark = approximateMarks.find(m => trimmed.toLowerCase.startsWith(m) && !trimmed.drop(m.length).headOption.exists(_.isLetter))
    val rest = mark.fold(trimmed)(m => trimmed.drop(m.length).trim)
    val (sign, unsigned) = rest.headOption.filter(c => c == '+' || c == '-').fold(("", rest))(c => (c.toString, rest.drop(1)))
    val run = unsigned.takeWhile(c => c.isDigit || digitMarks.contains(c))
    val digits = run.take(run.lastIndexWhere(_.isDigit) + 1)
    val after = unsigned.drop(digits.length).trim
    if digits.headOption.exists(_.isDigit) && after.forall(c => c.isLetter || c == '%' || c == '€') then
      decimal(digits.filterNot(groupMarks.contains)).map(value =>
        ReadNumber(if sign == "-" then -value else value, mark.nonEmpty, Option(after).filter(_.nonEmpty).flatMap(MeasureUnit.parse)))
    else None
  }

  private def decimal(digits: String): Option[BigDecimal] = {
    val separators = digits.filter(c => c == '.' || c == ',')
    val point = separators.lastOption.filter(last => separators.count(_ == last) == 1)
    val grouping = separators.distinct.filterNot(point.contains)
    val plain = digits.filterNot(grouping.contains(_)).map(c => if point.contains(c) then '.' else c)
    Option.when(plain.forall(c => c.isDigit || c == '.'))(BigDecimal(plain))
  }
}
