package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.cfamily.CFamilyInputLimits.Limit
import it.evadid.vm.conversion.layer.TokenScan.{isWordPart, trimmedEnd}
import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}
import it.evadid.vm.diagnostics.UnsupportedReason

import scala.annotation.tailrec

/** The one scan of Scala text into tokens, a plain character scan in constant stack, like the C family's
  * ([[it.evadid.vm.conversion.cfamily.CFamilyTokens]]): it bounds the input before any grammar rule runs, and the blocks
  * written by indentation are read from it ([[ScalaBlocks]]). Scala differs in its texts (`"""` has no escapes, an
  * interpolated text holds expressions with texts of their own), its nested comments and its operators, any run of
  * operator characters.
  */
private[conversion] object ScalaTokens {
  private val operatorCharacters = "+-*/<>=!&|%^~?:#@\\"

  def isOperatorPart(char: Char): Boolean = operatorCharacters.indexOf(char) >= 0

  /** The tokens of `source` up to the first comment or text that does not close, and that one as a limit at its start. */
  def scan(source: String): (Vector[SourceToken], Option[Limit]) = {
    @tailrec
    def from(offset: Int, found: Vector[SourceToken]): (Vector[SourceToken], Option[Limit]) =
      if offset >= source.length then (found, None)
      else if " \t\r\n\f".contains(source.charAt(offset)) then from(offset + 1, found)
      else token(source, offset) match {
        case Left(limit) => (found, Some(limit))
        case Right(next) => from(next.end, found :+ next)
      }

    val (tokens, unclosed) = from(0, Vector.empty)
    // A comment's trailing spaces are not its own.
    tokens.map(token => if token.kind == TokenKind.Comment then token.copy(end = trimmedEnd(source, token.start, token.end)) else token) -> unclosed
  }

  private def first(from: Int, source: String)(stops: Int => Boolean): Int =
    Iterator.from(from).find(index => index >= source.length || stops(index)).get.min(source.length)

  private def token(source: String, start: Int): Either[Limit, SourceToken] = {
    val char = source.charAt(start)
    if source.startsWith("//", start) then Right(SourceToken(TokenKind.Comment, start, first(start, source)(index => "\r\n".contains(source.charAt(index)))))
    else if source.startsWith("/*", start) then commentEnd(source, start + 2, 1, start).map(SourceToken(TokenKind.Comment, start, _))
    else if char == '"' then textEnd(source, start, interpolated = false).map(SourceToken(TokenKind.Literal, start, _))
    else if isCharacterLiteral(source, start) then
      Right(SourceToken(TokenKind.Literal, start, if source.charAt(start + 1) == '\\' then source.indexOf('\'', start + 3) + 1 else start + 3))
    else if char.isDigit then Right(SourceToken(TokenKind.Number, start, numberEnd(source, start)))
    else if char == '`' then Right(SourceToken(TokenKind.Word, start, (first(start + 1, source)(index => "`\r\n".contains(source.charAt(index))) + 1).min(source.length)))
    else if isWordPart(char) then {
      val end = first(start, source)(index => !isWordPart(source.charAt(index)))
      if source.startsWith("\"", end) then textEnd(source, end, interpolated = true).map(SourceToken(TokenKind.Literal, start, _))
      else Right(SourceToken(TokenKind.Word, start, end))
    } else if "([{".contains(char) then Right(SourceToken(TokenKind.Open, start, start + 1))
    else if ")]}".contains(char) then Right(SourceToken(TokenKind.Close, start, start + 1))
    else if isOperatorPart(char) then Right(SourceToken(TokenKind.Symbol, start, operatorEnd(source, start)))
    else Right(SourceToken(TokenKind.Symbol, start, start + 1))
  }

  /** Where the operator at `start` ends: before the first other character or comment. */
  def operatorEnd(source: String, start: Int): Int =
    first(start + 1, source)(index => !isOperatorPart(source.charAt(index)) || source.startsWith("//", index) || source.startsWith("/*", index))

  /** `'a'`, `'\n'` or `'\u0041'`. */
  private def isCharacterLiteral(source: String, start: Int): Boolean = source.charAt(start) == '\'' &&
    (source.startsWith("\\", start + 1) && source.indexOf('\'', start + 3) > 0 || source.startsWith("'", start + 2))

  /** Where a number ends; a point belongs to it only before a digit (`1.5`, but `1.max(2)`). */
  def numberEnd(source: String, start: Int): Int = first(start + 1, source) { index =>
    val char = source.charAt(index)
    val hex = source.startsWith("0x", start) || source.startsWith("0X", start)
    !(isWordPart(char) || char == '.' && source.lift(index + 1).exists(_.isDigit) || "+-".contains(char) && "eE".contains(source.charAt(index - 1)) && !hex)
  }

  @tailrec
  private def commentEnd(source: String, offset: Int, depth: Int, start: Int): Either[Limit, Int] =
    if offset >= source.length then Left(Limit(UnsupportedReason.BlockCommentOpen, start))
    else if source.startsWith("*/", offset) then if depth == 1 then Right(offset + 2) else commentEnd(source, offset + 2, depth - 1, start)
    else commentEnd(source, offset + (if source.startsWith("/*", offset) then 2 else 1), if source.startsWith("/*", offset) then depth + 1 else depth, start)

  /** Where the text whose quotes start at `quote` ends. In an interpolated one `${` opens an expression, whose own texts
    * and braces are skipped: `open` counts its braces, outermost text last.
    */
  private def textEnd(source: String, quote: Int, interpolated: Boolean): Either[Limit, Int] = {
    final case class Text(raw: Boolean, interpolated: Boolean, braces: Int)

    def opening(at: Int, interpolated: Boolean) = Text(source.startsWith("\"\"\"", at), interpolated, 0)

    def width(text: Text) = if text.raw then 3 else 1

    def unclosed(text: Text) = Left(Limit(if text.raw then UnsupportedReason.TextBlockOpen else UnsupportedReason.LiteralOpen, quote))

    @tailrec
    def from(offset: Int, open: List[Text]): Either[Limit, Int] = open match {
      case Nil => Right(offset)
      case text :: outer =>
        if offset >= source.length then unclosed(open.last)
        else {
          val char = source.charAt(offset)
          if text.braces > 0 then char match {
            case '"' =>
              val inner = opening(offset, offset > 0 && isWordPart(source.charAt(offset - 1)))
              from(offset + width(inner), inner :: open)
            case '{' => from(offset + 1, text.copy(braces = text.braces + 1) :: outer)
            case '}' => from(offset + 1, text.copy(braces = text.braces - 1) :: outer)
            case _ => from(offset + 1, open)
          }
          else if text.interpolated && source.startsWith("$$", offset) then from(offset + 2, open)
          else if text.interpolated && source.startsWith("${", offset) then from(offset + 2, text.copy(braces = 1) :: outer)
          else if text.raw then
            if source.startsWith("\"\"\"", offset) then from(first(offset + 3, source)(index => source.charAt(index) != '"'), outer) else from(offset + 1, open)
          else if char == '\\' && !source.lift(offset + 1).exists("\r\n".contains(_)) then from(offset + 2, open)
          else if char == '"' then from(offset + 1, outer)
          else if "\r\n".contains(char) then Left(Limit(UnsupportedReason.LiteralLineBreak, quote))
          else from(offset + 1, open)
        }
    }

    // `""` is the empty text.
    val text = opening(quote, interpolated)
    from(quote + width(text), List(text))
  }
}
