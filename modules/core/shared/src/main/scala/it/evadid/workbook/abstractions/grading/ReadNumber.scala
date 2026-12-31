package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.number.DecimalText
import upickle.default.ReadWriter

/** What a unit measures; numbers of one quantity convert into each other, numbers of different ones do not. */
enum Quantity {
  case Length, Mass, Time, Volume, Power, Energy, Data, Ratio, Money
}

/** A unit a learner may write after a number: its `symbol`, what it measures, its size in the quantity's base unit and
  * the `words` naming it in the workbooks' languages (German, English, Danish, French), lower case, singular and
  * plural. `prefixed` units take the SI prefixes ([[SiPrefix]]): `km`, `kWh`, `Mt`, `Kilowattstunden`.
  * The words a learner may write live here, apart from the names a reading shows ([[NumberReading]],
  * language maps): reading must not depend on loaded texts, as in tests and on the server, and accepts every language's
  * words at once, while a reading names a unit once, in the learner's language.
  */
enum BaseUnit(val symbol: String, val quantity: Quantity, val factor: BigDecimal, val prefixed: Boolean, val words: Seq[String]) {
  case Metre extends BaseUnit("m", Quantity.Length, 1, true, Seq("meter", "metre", "meters", "metres", "mètre", "mètres"))
  case Gram extends BaseUnit("g", Quantity.Mass, 1, true, Seq("gramm", "gram", "grams", "gramme", "grammes"))
  case Tonne extends BaseUnit("t", Quantity.Mass, BigDecimal(1000000), true, Seq("tonne", "tonnen", "tonnes", "ton", "tons"))
  case Second extends BaseUnit("s", Quantity.Time, 1, true, Seq("sekunde", "sekunden", "second", "seconds", "sekund", "sekunder", "seconde", "secondes"))
  case Minute extends BaseUnit("min", Quantity.Time, 60, false, Seq("minute", "minuten", "minutes", "minut", "minutter"))
  case Hour extends BaseUnit("h", Quantity.Time, 3600, false, Seq("stunde", "stunden", "hour", "hours", "time", "timer", "heure", "heures"))
  case Litre extends BaseUnit("l", Quantity.Volume, 1, true, Seq("liter", "litre", "liters", "litres"))
  case Watt extends BaseUnit("W", Quantity.Power, 1, true, Seq("watt", "watts"))
  case WattHour extends BaseUnit("Wh", Quantity.Energy, 1, true, Seq("wattstunde", "wattstunden", "watthour", "watthours", "watttime", "watttimer"))
  case Byte extends BaseUnit("B", Quantity.Data, 1, true, Seq("byte", "bytes", "octet", "octets"))
  case Percent extends BaseUnit("%", Quantity.Ratio, 1, false, Seq("prozent", "percent", "procent", "pourcent"))
  case Euro extends BaseUnit("€", Quantity.Money, 1, false, Seq("euro", "euros"))
}

/** An SI prefix: its `symbol`, its factor and its `word` as it starts a unit's name (`Kilo`gramm, `centi`metre). */
enum SiPrefix(val symbol: String, val factor: BigDecimal, val words: Seq[String]) {
  case Tera extends SiPrefix("T", BigDecimal("1e12"), Seq("tera"))
  case Giga extends SiPrefix("G", BigDecimal("1e9"), Seq("giga"))
  case Mega extends SiPrefix("M", BigDecimal("1e6"), Seq("mega"))
  case Kilo extends SiPrefix("k", BigDecimal(1000), Seq("kilo"))
  case Centi extends SiPrefix("c", BigDecimal("0.01"), Seq("zenti", "centi"))
  case Milli extends SiPrefix("m", BigDecimal("0.001"), Seq("milli"))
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

  /** The unit `written` names: its symbol ([[parse]]) or its name in a workbook language, ignoring letter case and the
    * spaces and hyphens within it (`Tonnen`, `kilowatt-hours`). */
  def named(written: String): Option[MeasureUnit] = parse(written).orElse {
    val word = written.toLowerCase.filterNot(c => c.isWhitespace || c == '-')
    all.find(unit => unit.base.words.exists(name => unit.prefix.fold(Seq(name))(_.words.map(_ + name)).contains(word)))
  }
}

/** The unit after a number: a known one, or any other words the learner wrote (`Äpfel`). */
enum NumberUnit {
  case Measure(unit: MeasureUnit)
  case Custom(words: String)
}

object NumberUnit {
  /** The unit `written` after a number: a known unit by symbol or name, else the words as written. */
  def of(written: String): NumberUnit = MeasureUnit.named(written).fold(Custom(written))(Measure(_))
}

/** How a number is meant: exactly, approximately (`ca.`, `~`), or as a bound (`≥`, `<`, `mindestens`). */
enum NumberBound {
  case Exact, Approximately, AtLeast, AtMost, Above, Below

  /** Whether this bounds the number instead of naming it, so only an answer asking for the same bound accepts it. */
  def isComparison: Boolean = this match {
    case Exact | Approximately => false
    case _ => true
  }
}

/** Where in a text something stands: from `start` up to `end` (exclusive). */
final case class TextSpan(start: Int, end: Int)

/** A number as a learner wrote it, read in the one way every check and display reads it ([[ReadNumber.parse]]): its
  * value, how it is meant (`bound`) and the unit after it. `expression` is the number part as Algebrite reads it, which
  * stands at `number` in the text; `ignored` are the parts of the text that fit no part of a number.
  */
final case class ReadNumber(value: BigDecimal, bound: NumberBound, unit: Option[NumberUnit], expression: String, number: TextSpan,
    ignored: Seq[TextSpan]) {
  /** The value in `expected`'s unit: converted from a unit of the same quantity; a missing unit, a custom one or one of
    * another quantity is ignored, so the value counts as written in `expected`. */
  def in(expected: MeasureUnit): BigDecimal = unit.collect { case NumberUnit.Measure(own) if own.base.quantity == expected.base.quantity => own }
    .fold(value)(own => value * own.factor / expected.factor)
}

/** How a number field reads its numbers: as decimals, or as whole numbers, without their decimals; its spinner steps by `step`. */
enum NumberMode derives ReadWriter {
  case Integer, Decimal

  def step: BigDecimal = this match {
    case Integer => BigDecimal(1)
    case Decimal => BigDecimal("0.1")
  }

  /** `text` with its number one `step` up or down, as the field's spinner changes it; the mark before the number and the
    * unit after it stay. A whole number steps from the value read (`sin(0) + 0.5 t` up is `1 t`); a decimal one stays
    * the expression it is, as simple as [[SymbolicMath]] writes it with the step (`3sin(2)+4` up is `41/10+3*sin(2)`),
    * or steps from its value where that is not available. Text without a number becomes the step itself. */
  def stepped(text: String, up: Boolean): String = {
    val delta = if up then step else -step
    def next(number: ReadNumber): String = {
      val symbolic = this match {
        case Integer => None
        case Decimal => SymbolicMath.simplify(s"${number.expression}+(${ReadNumber.exact(delta)})")
      }
      symbolic.fold((number.value + delta).bigDecimal.toPlainString)(ReadNumber.written)
    }
    read(text).fold(delta.bigDecimal.toPlainString)(number =>
      text.substring(0, number.number.start) + next(number) + text.substring(number.number.end))
  }

  /** The number `text` holds ([[ReadNumber.parse]]), in integer mode without its decimals (`4.9` is 4, `-4.1` is -4): what the
    * field shows as read, checks and steps from. */
  def read(text: String): Option[ReadNumber] = ReadNumber.parse(text).map(number => this match {
    case Integer => number.copy(value = number.value.setScale(0, BigDecimal.RoundingMode.DOWN))
    case Decimal => number
  })
}

object ReadNumber {
  /** Marks before the number, longest first, so `ca.` is not read as `c`: the words of approximation and of bounds. */
  private val prefixes: Seq[(String, NumberBound)] = (
    Seq("ca", "circa", "cirka", "etwa", "ungefähr", "approx", "approximately", "approximate", "about", "omkring", "environ", "~", "≈")
      .map(_ -> NumberBound.Approximately) ++
    Seq(">=", "≥", "=>", "mindestens", "at least", "mindst", "au moins").map(_ -> NumberBound.AtLeast) ++
    Seq("<=", "≤", "=<", "höchstens", "at most", "højst", "au plus").map(_ -> NumberBound.AtMost) ++
    Seq(">", "mehr als", "more than", "mere end", "plus de").map(_ -> NumberBound.Above) ++
    Seq("<", "weniger als", "less than", "mindre end", "moins de").map(_ -> NumberBound.Below)
  ).sortBy(-_._1.length)

  /** Spaces (also no-break and narrow ones, as the field shows numbers) and apostrophes group digits. */
  private val groupMarks = Set(' ', '\u00a0', '\u202f', '\'', '’')
  private val literal = """\d(?:[\d.,'’ \u00a0\u202f]*\d)?(?:[eE][+-]?\d+)?""".r
  private val functions = Set("sin", "cos", "tan", "sqrt", "log", "ln", "exp", "abs")
  private val constants = Map("pi" -> math.Pi, "π" -> math.Pi, "e" -> math.E)
  private val operators = Map('+' -> '+', '-' -> '-', '−' -> '-', '*' -> '*', '·' -> '*', '×' -> '*', '/' -> '/', ':' -> '/',
    '÷' -> '/', '^' -> '^', '(' -> '(', ')' -> ')')

  private enum Token(val span: TextSpan) {
    case Literal(value: BigDecimal, at: TextSpan) extends Token(at)
    case Operator(symbol: Char, at: TextSpan) extends Token(at)
    case Function(name: String, at: TextSpan) extends Token(at)
    case Constant(name: String, at: TextSpan) extends Token(at)
    case Word(at: TextSpan) extends Token(at)
    case Other(at: TextSpan) extends Token(at)

    /** Whether this can be part of the number; words and other signs within it are ignored. */
    def partOfNumber: Boolean = this match {
      case _: Word | _: Other => false
      case _ => true
    }

    /** Whether the number can end with this token, so words after it may be its unit. */
    def endsNumber: Boolean = this match {
      case _: Literal | _: Constant => true
      case Operator(')', _) => true
      case _ => false
    }
  }

  /** The number `text` holds, if it holds one: an optional mark before it ([[prefixes]], any letter case, then an
    * optional `.` and spaces), the number, and an optional unit after it ([[NumberUnit.of]]). The number is a sum,
    * product or power of literals, constants (`pi`, `e`) and functions (`sqrt(2)`), in brackets as needed, multiplied
    * implicitly before a bracket, constant or function (`3sin(2)`). In a literal, spaces and apostrophes group digits;
    * where both `.` and `,` occur, the later one is the decimal mark; one that occurs several times groups digits
    * (`1.000.000`), one that occurs once is the decimal mark (`65.536` is 65,536): one reading in every language,
    * which the field shows so that a learner sees how it was read. An exponent follows `e` (`1.5e3`). Whatever fits no
    * part of this is ignored and reported (`- 3 * 10 ^ d5 Äpfel` is -300 000 Äpfel, ignoring `d`).
    * The value is the exact one [[SymbolicMath]] finds (`sqrt(3)^2` is 3); where it finds none (`sin(2)`) or is not
    * available, it is calculated here ([[withoutTinyErrors]]).
    */
  def parse(text: String): Option[ReadNumber] = {
    val (bound, start) = prefix(text)
    val tokens = lex(text, start)
    val (body, trailing) = tokens.splitAt(tokens.lastIndexWhere(_.endsNumber) + 1)
    val words = trailing.collect { case word: Token.Word => word.span }
    val unitSpan = words.headOption.zip(words.lastOption).map((first, last) => TextSpan(first.start, last.end))
    val (usable, skipped) = body.partition(_.partOfNumber)
    for {
      (term, next) <- sum(usable.toVector, 0)
      calculated <- term.value
      value = SymbolicMath.simplify(term.expression).flatMap(rational).flatMap(calculate(_, '/', _)).getOrElse(withoutTinyErrors(calculated))
      used = usable.take(next)
      first <- used.headOption
      last <- used.lastOption
    } yield {
      val outsideUnit = trailing.filterNot(token => unitSpan.exists(span => token.span.start >= span.start && token.span.end <= span.end))
      ReadNumber(value, bound, unitSpan.map(span => NumberUnit.of(text.substring(span.start, span.end))), term.expression,
        TextSpan(first.span.start, last.span.end), (skipped ++ usable.drop(next) ++ outsideUnit).map(_.span).sortBy(_.start))
    }
  }

  /** The parts of `text` a number field marks as ignored: those [[parse]] ignores, or all of it where no number reads. */
  def ignoredIn(text: String): Seq[TextSpan] = parse(text).fold(
    Option.when(text.trim.nonEmpty)(TextSpan(text.indexWhere(!_.isWhitespace), text.lastIndexWhere(!_.isWhitespace) + 1)).toList)(_.ignored)

  /** Digits up to which floating point functions calculate reliably. */
  private val reliableDigits = java.math.MathContext(15)

  /** `calculated` without the errors of floating point functions, which would cost a whole number one: `sqrt(3)^2` is
    * 2.9999999999999996, meant is 3. */
  private def withoutTinyErrors(calculated: BigDecimal): BigDecimal = if calculated.isWhole then calculated else calculated.round(reliableDigits)

  /** `text` in consecutive pieces, each with whether reading ignores it ([[ignoredIn]]). */
  def pieces(text: String): Seq[(String, Boolean)] = {
    val ignored = ignoredIn(text)
    val ends = (0 +: ignored.flatMap(span => Seq(span.start, span.end)) :+ text.length).distinct
    ends.zip(ends.drop(1)).filter(_ < _).map((start, end) => text.substring(start, end) -> ignored.contains(TextSpan(start, end)))
  }

  /** `value` as Algebrite reads it exactly: a whole number, or a fraction in brackets (`(25/10)`), since Algebrite
    * calculates decimals as floating point numbers and writes `0.300000...` for 0.2 + 0.1. */
  def exact(value: BigDecimal): String =
    if value.scale <= 0 || value.isWhole then value.toBigInt.toString
    else s"(${value.bigDecimal.unscaledValue}/${BigInt(10).pow(value.scale)})"

  /** An exact result of Algebrite as a learner writes it: a fraction with a finite decimal as that decimal (`3/10` is
    * 0.3, `7/3` stays), any other result as Algebrite wrote it. */
  def written(result: String): String = rational(result).collect {
    case (numerator, denominator) if terminates(denominator.toBigInt) => DecimalText(numerator / denominator)
  }.getOrElse(result.trim)

  /** Numerator and denominator of a result of Algebrite that is a whole number or a fraction. */
  private def rational(result: String): Option[(BigDecimal, BigDecimal)] =
    """(-?\d+)(?:/(\d+))?""".r.findFirstMatchIn(result.trim).filter(_.matched == result.trim)
      .map(found => (exactly(found.group(1)), Option(found.group(2)).fold(BigDecimal(1))(exactly)))

  private def exactly(digits: String): BigDecimal = BigDecimal(BigInt(digits), java.math.MathContext.UNLIMITED)

  private def terminates(denominator: BigInt): Boolean =
    if denominator % 2 == 0 then terminates(denominator / 2) else if denominator % 5 == 0 then terminates(denominator / 5) else denominator == 1

  /** The mark at the start of `text` and where the rest begins. */
  private def prefix(text: String): (NumberBound, Int) = {
    val leading = text.indexWhere(!_.isWhitespace) max 0
    val rest = text.substring(leading).toLowerCase
    prefixes.find((mark, _) => rest.startsWith(mark) && !(mark.last.isLetter && rest.drop(mark.length).headOption.exists(_.isLetter)))
      .fold((NumberBound.Exact, leading)) { (mark, bound) =>
        val after = leading + mark.length
        val dotted = if text.lift(after).contains('.') then after + 1 else after
        (bound, dotted)
      }
  }

  private def lex(text: String, from: Int): List[Token] =
    if from >= text.length then Nil
    else {
      val c = text(from)
      if c.isWhitespace then lex(text, from + 1)
      else literal.findPrefixMatchOf(text.substring(from)) match {
        case Some(found) =>
          val written = found.matched.reverse.dropWhile(groupMarks.contains).reverse
          val at = TextSpan(from, from + written.length)
          decimal(written).fold[Token](Token.Other(at))(Token.Literal(_, at)) :: lex(text, at.end)
        case None if operators.contains(c) => Token.Operator(operators(c), TextSpan(from, from + 1)) :: lex(text, from + 1)
        case None if c.isLetter || c == '%' || c == '€' =>
          val end = if c.isLetter then text.indexWhere(!_.isLetter, from) match { case -1 => text.length; case i => i } else from + 1
          val word = text.substring(from, end).toLowerCase
          val at = TextSpan(from, end)
          (if functions.contains(word) then Token.Function(word, at) else if constants.contains(word) then Token.Constant(word, at)
          else Token.Word(at)) :: lex(text, end)
        case None => Token.Other(TextSpan(from, from + 1)) :: lex(text, from + 1)
      }
    }

  private def decimal(written: String): Option[BigDecimal] = {
    val exponentAt = written.indexWhere(c => c == 'e' || c == 'E')
    val (digits, exponent) = if exponentAt < 0 then (written, "") else written.splitAt(exponentAt)
    val plainDigits = digits.filterNot(groupMarks.contains)
    val separators = plainDigits.filter(c => c == '.' || c == ',')
    val point = separators.lastOption.filter(last => separators.count(_ == last) == 1)
    val grouping = separators.distinct.filterNot(point.contains)
    val plain = plainDigits.filterNot(grouping.contains(_)).map(c => if point.contains(c) then '.' else c)
    Option.when(plain.forall(c => c.isDigit || c == '.') && plain.count(_ == '.') <= 1)(BigDecimal(plain + exponent))
  }

  /** A part of the number: its value, if it has one (no division by zero, no root of a negative), and as Algebrite
    * writes it. */
  private final case class Term(value: Option[BigDecimal], expression: String)

  private type Parsed = Option[(Term, Int)]

  private def combine(left: Term, symbol: Char, right: Term): Term = {
    val value = for (a <- left.value; b <- right.value; result <- calculate(a, symbol, b)) yield result
    Term(value, s"${left.expression}$symbol${right.expression}")
  }

  private def calculate(a: BigDecimal, symbol: Char, b: BigDecimal): Option[BigDecimal] = symbol match {
    case '+' => Some(a + b)
    case '-' => Some(a - b)
    case '*' => Some(a * b)
    case '/' => Option.when(b != 0)(BigDecimal(a.bigDecimal.divide(b.bigDecimal, java.math.MathContext.DECIMAL128)))
    case _ =>
      if b.isWhole && b.abs <= 1000 then Option.when(!(a == 0 && b < 0))(if b >= 0 then a.pow(b.toInt)
        else BigDecimal(1).bigDecimal.divide(a.pow(-b.toInt).bigDecimal, java.math.MathContext.DECIMAL128))
      else double(math.pow(a.toDouble, b.toDouble))
  }

  private def double(value: Double): Option[BigDecimal] = Option.when(!value.isNaN && !value.isInfinite)(BigDecimal(value))

  private def operator(tokens: Vector[Token], at: Int, symbols: Set[Char]): Option[Char] =
    tokens.lift(at).collect { case Token.Operator(symbol, _) if symbols.contains(symbol) => symbol }

  /** Terms joined by `+` and `-`; an operator without a term after it is left unread. */
  private def sum(tokens: Vector[Token], at: Int): Parsed = {
    def more(left: Term, next: Int): Parsed = operator(tokens, next, Set('+', '-'))
      .flatMap(symbol => product(tokens, next + 1).map((right, after) => (combine(left, symbol, right), after)))
      .fold(Some((left, next)))((term, after) => more(term, after))
    product(tokens, at).flatMap(more)
  }

  /** Factors joined by `*` and `/`, or written next to each other before a bracket, constant or function. */
  private def product(tokens: Vector[Token], at: Int): Parsed = {
    def more(left: Term, next: Int): Parsed = {
      val explicit = operator(tokens, next, Set('*', '/')).flatMap(symbol => power(tokens, next + 1).map((right, after) => (combine(left, symbol, right), after)))
      val implicitly = tokens.lift(next).collect { case _: Token.Constant | _: Token.Function | Token.Operator('(', _) => () }
        .flatMap(_ => power(tokens, next).map((right, after) => (combine(left, '*', right), after)))
      explicit.orElse(implicitly).fold(Some((left, next)))((term, after) => more(term, after))
    }
    power(tokens, at).flatMap(more)
  }

  /** A signed base, raised to a power that may itself be a power (`2^3^2` is 2^9); `-2^2` is -4. */
  private def power(tokens: Vector[Token], at: Int): Parsed = operator(tokens, at, Set('-', '+')) match {
    case Some(sign) => power(tokens, at + 1).map((term, after) =>
      if sign == '-' then (Term(term.value.map(-_), s"-(${term.expression})"), after) else (term, after))
    case None => atom(tokens, at).map { (base, next) =>
      operator(tokens, next, Set('^')).flatMap(_ => power(tokens, next + 1)).fold((base, next))((exponent, after) =>
        (Term(combine(base, '^', exponent).value, s"(${base.expression})^(${exponent.expression})"), after))
    }
  }

  /** A literal, a constant, a function of its argument, or a sum in brackets; a bracket left open at the end closes. A
    * bracketed argument ends with its bracket (`sin(2)^2` is the square of sin(2)). */
  private def atom(tokens: Vector[Token], at: Int): Parsed = tokens.lift(at).flatMap {
    case Token.Literal(value, _) => Some((Term(Some(value), exact(value)), at + 1))
    case Token.Constant(name, _) => Some((Term(constants.get(name).flatMap(double), if name == "π" then "pi" else name), at + 1))
    case Token.Function(name, _) => operator(tokens, at + 1, Set('(')).fold(power(tokens, at + 1))(_ => atom(tokens, at + 1)).map((argument, after) =>
      (Term(argument.value.flatMap(value => function(name, value)), s"${if name == "ln" then "log" else name}(${argument.expression})"), after))
    case Token.Operator('(', _) => sum(tokens, at + 1).map((inner, after) =>
      (Term(inner.value, s"(${inner.expression})"), if operator(tokens, after, Set(')')).nonEmpty then after + 1 else after))
    case _ => None
  }

  private def function(name: String, x: BigDecimal): Option[BigDecimal] = name match {
    case "sin" => double(math.sin(x.toDouble))
    case "cos" => double(math.cos(x.toDouble))
    case "tan" => double(math.tan(x.toDouble))
    case "sqrt" => if x >= 0 then double(math.sqrt(x.toDouble)) else None
    case "log" | "ln" => if x > 0 then double(math.log(x.toDouble)) else None
    case "exp" => double(math.exp(x.toDouble))
    case _ => Some(x.abs)
  }
}
