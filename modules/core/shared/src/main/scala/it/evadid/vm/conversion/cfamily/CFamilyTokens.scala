package it.evadid.vm.conversion.cfamily

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.cfamily.CFamilyInputLimits.Limit
import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}
import it.evadid.vm.conversion.layer.TokenScan.{isNamePart, numberEnd, trimmedEnd}
import scala.annotation.tailrec

/** The one scan of C-family text, Java's and Arduino C's, into tokens: names, numbers, literals (Java's text blocks
  * included), comments, brackets and operators. A plain character scan in constant stack, as it bounds the input before
  * any grammar rule runs ([[CFamilyInputLimits]]); formatting lays out the whitespace between its tokens
  * ([[it.evadid.vm.conversion.javacode.JavaLayout]]). Arduino C's tokens are a subset of Java's, so one scan reads both.
  */
private[conversion] object CFamilyTokens {
  private val operators = Vector(
    ">>>=", "<<=", ">>=", ">>>", "...", "<<", ">>", "==", ">=", "<=", "!=", "&&", "||", "++", "--",
    "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%=", "->", "::",
    "=", ">", "<", "!", "~", "?", ":", "+", "-", "*", "/", "&", "|", "^", "%"
  )

  /** The tokens of `source` up to the first comment or literal that does not close, and that one as a limit at its
    * start.
    */
  def scan(source: String): (Vector[SourceToken], Option[Limit]) = {
    @tailrec
    def from(offset: Int, found: Vector[SourceToken]): (Vector[SourceToken], Option[Limit]) =
      if offset >= source.length then (found, None)
      else {
        val char = source.charAt(offset)
        if " \t\r\n\f".contains(char) then from(offset + 1, found)
        else if source.startsWith("//", offset) then {
          val end = lineEnd(source, offset + 2)
          from(end, found :+ SourceToken(TokenKind.Comment, offset, trimmedEnd(source, offset, end)))
        } else if source.startsWith("/*", offset) then {
          val end = source.indexOf("*/", offset + 2)
          if end < 0 then (found, Some(Limit(UnsupportedReason.BlockCommentOpen, offset)))
          else from(end + 2, found :+ SourceToken(TokenKind.Comment, offset, end + 2))
        } else token(source, offset, char) match {
          case Left(limit) => (found, Some(limit))
          case Right(next) => from(next.end, found :+ next)
        }
      }

    from(0, Vector.empty)
  }

  private def lineEnd(source: String, from: Int): Int =
    Iterator.from(from).find(index => index >= source.length || source.charAt(index) == '\n' || source.charAt(index) == '\r').get

  /** The token at `start`: a literal, which must close on its line, a name, a number or an operator. */
  private def token(source: String, start: Int, char: Char): Either[Limit, SourceToken] =
    if source.startsWith("\"\"\"", start) then textBlockEnd(source, start + 3, start).map(SourceToken(TokenKind.Literal, start, _))
    else if char == '"' || char == '\'' then literalEnd(source, start + 1, char, start).map(SourceToken(TokenKind.Literal, start, _))
    else if char.isDigit || (char == '.' && source.lift(start + 1).exists(_.isDigit)) then Right(SourceToken(TokenKind.Number, start, numberEnd(source, start)))
    else if isNamePart(char) then Right(SourceToken(TokenKind.Word, start, Iterator.from(start).find(index => index >= source.length || !isNamePart(source.charAt(index))).get))
    else if "([{".contains(char) then Right(SourceToken(TokenKind.Open, start, start + 1))
    else if ")]}".contains(char) then Right(SourceToken(TokenKind.Close, start, start + 1))
    else Right(SourceToken(TokenKind.Symbol, start, start + operators.find(operator => source.startsWith(operator, start)).fold(1)(_.length)))

  @tailrec
  private def literalEnd(source: String, offset: Int, quote: Char, start: Int): Either[Limit, Int] =
    if offset >= source.length then Left(Limit(UnsupportedReason.LiteralOpen, start))
    else source.charAt(offset) match {
      case '\\' if offset + 1 < source.length && "\r\n".contains(source.charAt(offset + 1)) =>
        Left(Limit(UnsupportedReason.LiteralLineBreak, start))
      case '\\' => literalEnd(source, (offset + 2).min(source.length), quote, start)
      case `quote` => Right(offset + 1)
      case '\n' | '\r' => Left(Limit(UnsupportedReason.LiteralLineBreak, start))
      case _ => literalEnd(source, offset + 1, quote, start)
    }

  /** A text block may span lines and ends at the next unescaped `"""`. */
  @tailrec
  private def textBlockEnd(source: String, offset: Int, start: Int): Either[Limit, Int] =
    if offset >= source.length then Left(Limit(UnsupportedReason.TextBlockOpen, start))
    else if source.charAt(offset) == '\\' then textBlockEnd(source, offset + 2, start)
    else if source.startsWith("\"\"\"", offset) then Right(offset + 3)
    else textBlockEnd(source, offset + 1, start)
}
