package it.evadid.vm.conversion.parsed

/** Literals as the shared expression keeps them, whatever the language wrote: a text is double-quoted with JSON's
  * escapes (`"it's\n"`), which Python and Java read alike, and a whole number is decimal (`31` for `0x1F`, `1_000` and
  * Java's `31L`). Readers decode their language's spelling, so printers write one form.
  */
object SourceLiterals {
  /** The text in canonical form. */
  def quoted(text: String): String = ujson.write(ujson.Str(text))

  /** The value of a canonical text literal. */
  def unquoted(literal: String): Option[String] =
    Option.when(literal.startsWith("\"") && literal.endsWith("\"") && literal.length >= 2)(literal)
      .flatMap(text => scala.util.Try(ujson.read(text).str).toOption)

  /** The value of a Python text literal: single, double or triple quotes and Python's escapes; `None` for prefixed
    * literals (f, r, b), which have no shared form.
    */
  def python(raw: String): Option[String] = {
    val trimmed = raw.trim
    val quote = Seq("\"\"\"", "'''", "\"", "'").find(q => trimmed.startsWith(q) && trimmed.endsWith(q) && trimmed.length >= 2 * q.length)
    quote.flatMap(q => escapes(trimmed.substring(q.length, trimmed.length - q.length), python = true))
  }

  /** The value of a Java text literal, a text block included. */
  def java(raw: String): Option[String] = {
    val trimmed = raw.trim
    if trimmed.startsWith("\"\"\"") && trimmed.endsWith("\"\"\"") && trimmed.length >= 6 then {
      // A text block starts after its opening line and loses the indentation its lines share.
      val body = trimmed.substring(3, trimmed.length - 3).dropWhile(_ != '\n').drop(1)
      val lines = body.split("\n", -1).toVector
      val indent = lines.filter(_.trim.nonEmpty).map(_.takeWhile(_ == ' ').length).minOption.getOrElse(0)
      escapes(lines.map(_.drop(indent).replaceAll("\\s+$", "")).mkString("\n"), python = false)
    } else if trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2 then escapes(trimmed.substring(1, trimmed.length - 1), python = false)
    else None
  }

  private def escapes(body: String, python: Boolean): Option[String] = {
    val out = new StringBuilder
    def hex(from: Int, digits: Int): Option[Int] =
      Option.when(from + digits <= body.length)(body.substring(from, from + digits)).flatMap(text => scala.util.Try(Integer.parseInt(text, 16)).toOption)
    @annotation.tailrec
    def loop(index: Int): Option[String] =
      if index >= body.length then Some(out.result())
      else if body(index) != '\\' then { out += body(index); loop(index + 1) }
      else if index + 1 >= body.length then None
      else body(index + 1) match {
        case 'n' => out += '\n'; loop(index + 2)
        case 't' => out += '\t'; loop(index + 2)
        case 'r' => out += '\r'; loop(index + 2)
        case 'b' => out += '\b'; loop(index + 2)
        case 'f' => out += '\f'; loop(index + 2)
        case '0' if !body.lift(index + 2).exists(_.isDigit) => out += '\u0000'; loop(index + 2)
        case '\\' => out += '\\'; loop(index + 2)
        case '\'' => out += '\''; loop(index + 2)
        case '"' => out += '"'; loop(index + 2)
        case '\n' if python => loop(index + 2)
        case 'x' if python => hex(index + 2, 2) match {
          case Some(code) => out += code.toChar; loop(index + 4)
          case None => None
        }
        case 'u' => hex(index + 2, 4) match {
          case Some(code) => out += code.toChar; loop(index + 6)
          case None => None
        }
        case _ => None
      }
    loop(0)
  }

  /** The canonical spelling of a number literal: whole numbers in decimal, without underscores or a `long` suffix;
    * fractional numbers without underscores or a `d`/`f` suffix. `None` when it is no number.
    */
  def number(raw: String): Option[String] = {
    val plain = raw.trim.replace("_", "")
    val negative = plain.startsWith("-")
    val magnitude = plain.stripPrefix("-")
    def signed(value: BigInt) = (if negative then -value else value).toString
    def radix(prefixes: Seq[String], base: Int) = prefixes.find(prefix => magnitude.toLowerCase.startsWith(prefix))
      .flatMap(prefix => scala.util.Try(BigInt(magnitude.drop(prefix.length).stripSuffix("L").stripSuffix("l"), base)).toOption).map(signed)
    radix(Seq("0x"), 16).orElse(radix(Seq("0b"), 2)).orElse(radix(Seq("0o"), 8))
      .orElse(Option.when(magnitude.matches("[0-9]+[lL]?"))(signed(BigInt(magnitude.stripSuffix("L").stripSuffix("l")))))
      .orElse(Option.when(magnitude.matches("([0-9]+\\.?[0-9]*|\\.[0-9]+)([eE][+-]?[0-9]+)?[dDfF]?") && magnitude.exists(_.isDigit))(
        (if negative then "-" else "") + normalizedFraction(magnitude.stripSuffix("d").stripSuffix("D").stripSuffix("f").stripSuffix("F"))))
  }

  /** A fractional literal keeps its digits; `2.` becomes `2.0` and `.5` becomes `0.5`, which both languages read. */
  private def normalizedFraction(text: String): String = {
    val (mantissa, exponent) = text.span(c => c != 'e' && c != 'E')
    val fixed = if mantissa.startsWith(".") then "0" + mantissa else if mantissa.endsWith(".") then mantissa + "0" else mantissa
    fixed + exponent
  }
}
