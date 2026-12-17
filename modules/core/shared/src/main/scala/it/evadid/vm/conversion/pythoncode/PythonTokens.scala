package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.javacode.JavaTokens
import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}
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
            Some(SourceToken(TokenKind.Comment, offset, JavaTokens.trimmedEnd(source, offset, end)))
          }
          else if char == '"' || char == '\'' then Some(SourceToken(TokenKind.Literal, offset, stringEnd(source, offset)))
          else if char.isDigit || (char == '.' && source.lift(offset + 1).exists(_.isDigit)) then
            Some(SourceToken(TokenKind.Number, offset, JavaTokens.numberEnd(source, offset)))
          else if JavaTokens.isNamePart(char) then {
            val end = Iterator.from(offset).find(index => index >= source.length || !JavaTokens.isNamePart(source.charAt(index))).get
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
