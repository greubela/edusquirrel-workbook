package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.{SourceToken, TokenKind, TokenScan}
import scala.annotation.tailrec

/** The one scan of Python text into tokens: names, numbers, strings (with their prefix), `#` comments, brackets,
  * operators and the `\` that continues a line. Unclosed strings and comments end the text. [[PythonSourceText]] joins
  * lines by its brackets and continuations; formatting lays out the whitespace between its tokens ([[PythonLayout]]).
  */
private[conversion] object PythonTokens {
  private val operators = Vector(
    "**=", "//=", ">>=", "<<=", "...", "->", ":=", "**", "//", "==", "!=", "<=", ">=", "<<", ">>",
    "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "@="
  )
  private val stringPrefixes = Set("r", "u", "b", "f", "br", "rb", "fr", "rf")

  def scan(source: String): Vector[SourceToken] = {
    @tailrec
    def from(offset: Int, found: Vector[SourceToken]): Vector[SourceToken] =
      if offset >= source.length then found
      else {
        val char = source.charAt(offset)
        val next =
          if char.isWhitespace then None
          else if char == '#' then {
            val end = Iterator.from(offset).find(index => index >= source.length || source.charAt(index) == '\n').get
            Some(SourceToken(TokenKind.Comment, offset, TokenScan.trimmedEnd(source, offset, end)))
          }
          else if char == '"' || char == '\'' then Some(SourceToken(TokenKind.Literal, offset, stringEnd(source, offset)))
          else if char.isDigit || (char == '.' && source.lift(offset + 1).exists(_.isDigit)) then
            Some(SourceToken(TokenKind.Number, offset, TokenScan.numberEnd(source, offset)))
          else if TokenScan.isWordPart(char) then {
            val end = Iterator.from(offset).find(index => index >= source.length || !TokenScan.isWordPart(source.charAt(index))).get
            val quoted = source.lift(end).exists(quote => quote == '"' || quote == '\'')
            Some(if quoted && stringPrefixes(source.substring(offset, end).toLowerCase) then SourceToken(TokenKind.Literal, offset, stringEnd(source, end))
            else SourceToken(TokenKind.Word, offset, end))
          }
          else if "([{".contains(char) then Some(SourceToken(TokenKind.Open, offset, offset + 1))
          else if ")]}".contains(char) then Some(SourceToken(TokenKind.Close, offset, offset + 1))
          else if char == '\\' && source.lift(offset + 1).contains('\n') then Some(SourceToken(TokenKind.Continuation, offset, offset + 1))
          else Some(SourceToken(TokenKind.Symbol, offset, offset + operators.find(source.startsWith(_, offset)).fold(1)(_.length)))
        next match {
          case Some(token) => from(token.end, found :+ token)
          case None => from(offset + 1, found)
        }
      }

    from(0, Vector.empty)
  }

  /** A name as `text` writes it, with the words or symbols beside it. */
  final case class Word(name: String, before: Option[String], after: Option[String])

  /** The names `text` writes other than after a dot, those in the fields of its f-strings included. */
  def words(text: String): Vector[Word] = {
    val tokens = scan(text)
    tokens.indices.toVector.flatMap { index =>
      val token = tokens(index)
      val before = tokens.lift(index - 1).map(_.text(text))
      if token.kind == TokenKind.Literal then fields(token.text(text)).flatMap(words)
      else Option.when(token.kind == TokenKind.Word && !before.contains("."))(Word(token.text(text), before, tokens.lift(index + 1).map(_.text(text))))
    }
  }

  /** The expressions in the replacement fields of an f-string as written, without conversion and format but with the
    * fields in those (`f"{total:{width}.2f}"` has `total` and `width`); none for other strings.
    */
  def fields(raw: String): Vector[String] = {
    @tailrec
    def from(offset: Int, found: Vector[String]): Vector[String] = raw.indexOf('{', offset) match {
      case -1 => found
      case open if raw.startsWith("{{", open) => from(open + 2, found)
      case open =>
        val rest = raw.substring(open + 1)
        val end = fieldEnd(rest)
        from(open + 1 + end, found :+ rest.substring(0, end))
    }

    if raw.takeWhile(_.isLetter).toLowerCase.contains('f') then from(0, Vector.empty) else Vector.empty
  }

  /** Where the expression `text` starts with ends: at the `}`, `!` or `:` outside its own brackets. */
  private def fieldEnd(text: String): Int = {
    @tailrec
    def from(tokens: Vector[SourceToken], depth: Int): Int = tokens.headOption match {
      case None => text.length
      case Some(token) if depth == 0 && (token.kind == TokenKind.Close || Set("!", ":", ":=")(token.text(text))) => token.start
      case Some(token) => from(tokens.tail, depth + (if token.kind == TokenKind.Open then 1 else if token.kind == TokenKind.Close then -1 else 0))
    }

    from(scan(text), 0)
  }

  /** Where the string whose quote is at `quote` ends: after its closing delimiter, at the line break that ends an
    * unclosed one-line string, or at the end of the text. A backslash escapes the next character.
    */
  private def stringEnd(source: String, quote: Int): Int = {
    val char = source.charAt(quote)
    val delimiter = if source.startsWith(char.toString * 3, quote) && quote + 2 < source.length then char.toString * 3 else char.toString

    @tailrec
    def from(index: Int): Int =
      if index >= source.length then source.length
      else if source.charAt(index) == '\\' then from(index + 2)
      else if source.startsWith(delimiter, index) then index + delimiter.length
      else if source.charAt(index) == '\n' && delimiter.length == 1 then index
      else from(index + 1)

    from(quote + delimiter.length).min(source.length)
  }
}
