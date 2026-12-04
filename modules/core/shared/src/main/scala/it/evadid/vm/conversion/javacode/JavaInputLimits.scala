package it.evadid.vm.conversion.javacode

import scala.annotation.tailrec

/** The input limits that keep the Java grammar's recursion and work bounded ([[JavaProgramParser]]): length, tokens,
  * nesting and statement size. Exceeding one, or an unclosed comment or literal, makes the source unreadable at the
  * reported offset. It is a plain character scan, not the lexer's rules ([[JavaLexer]]): the grammar lexes inline, so
  * there is no token stream to reuse, and the scan must bound the input in constant stack before any grammar rule runs.
  */
private[conversion] object JavaInputLimits {
  final case class Limit(message: String, offset: Int)

  val MaxSourceCharacters = 32768
  val MaxTokens = 8192
  val MaxTokenCharacters = 128
  val MaxNesting = 16
  val MaxSegmentTokens = 128
  val MaxIfStatements = 32

  private val operators = Vector(
    ">>>=", "<<=", ">>=", ">>>", "<<", ">>", "==", ">=", "<=", "!=", "&&", "||", "++", "--",
    "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%=", "->",
    "=", ">", "<", "!", "~", "?", ":", "+", "-", "*", "/", "&", "|", "^", "%"
  )
  private val closers = Map('(' -> ')', '[' -> ']', '{' -> '}')

  private def isNamePart(char: Char): Boolean =
    (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z') || (char >= '0' && char <= '9') || char == '_' || char == '$'

  /** What the scan has counted so far; `open` are the unclosed delimiters, innermost first. */
  private final case class Counts(tokens: Int = 0, segmentTokens: Int = 0, ifStatements: Int = 0, open: List[Char] = Nil)

  def check(source: String): Either[Limit, Unit] =
    if source.length > MaxSourceCharacters then Left(Limit(s"Keep the program within $MaxSourceCharacters characters.", MaxSourceCharacters))
    else scan(source, 0, Counts())

  @tailrec
  private def scan(source: String, offset: Int, counts: Counts): Either[Limit, Unit] =
    if offset >= source.length then Right(())
    else {
      val char = source.charAt(offset)
      if " \t\r\n\f".contains(char) then scan(source, offset + 1, counts)
      else if source.startsWith("//", offset) then scan(source, lineEnd(source, offset + 2), counts)
      else if source.startsWith("/*", offset) then {
        val end = source.indexOf("*/", offset + 2)
        if end < 0 then Left(Limit("Close the block comment with */.", offset)) else scan(source, end + 2, counts)
      } else tokenEnd(source, offset, char) match {
        case Left(limit) => Left(limit)
        case Right(end) => counted(source, offset, end, char, counts) match {
          case Left(limit) => Left(limit)
          case Right(next) => scan(source, end, next)
        }
      }
    }

  private def lineEnd(source: String, from: Int): Int =
    Iterator.from(from).find(index => index >= source.length || source.charAt(index) == '\n' || source.charAt(index) == '\r').get

  /** Where the token at `start` ends: a literal, which must close on its line, a name or number, or an operator. */
  private def tokenEnd(source: String, start: Int, char: Char): Either[Limit, Int] =
    if source.startsWith("\"\"\"", start) then textBlockEnd(source, start + 3, start)
    else if char == '"' || char == '\'' then literalEnd(source, start + 1, char, start)
    else if isNamePart(char) then Right(Iterator.from(start).find(index => index >= source.length || !isNamePart(source.charAt(index))).get)
    else Right(start + operators.find(operator => source.startsWith(operator, start)).fold(1)(_.length))

  @tailrec
  private def literalEnd(source: String, offset: Int, quote: Char, start: Int): Either[Limit, Int] =
    if offset >= source.length then Left(Limit("Close this Java literal.", start))
    else source.charAt(offset) match {
      case '\\' if offset + 1 < source.length && "\r\n".contains(source.charAt(offset + 1)) =>
        Left(Limit("Close this Java literal on the same line.", start))
      case '\\' => literalEnd(source, (offset + 2).min(source.length), quote, start)
      case `quote` => Right(offset + 1)
      case '\n' | '\r' => Left(Limit("Close this Java literal on the same line.", start))
      case _ => literalEnd(source, offset + 1, quote, start)
    }

  /** A text block may span lines and ends at the next unescaped `"""`. */
  @tailrec
  private def textBlockEnd(source: String, offset: Int, start: Int): Either[Limit, Int] =
    if offset >= source.length then Left(Limit("Close this Java text block with \"\"\".", start))
    else if source.charAt(offset) == '\\' then textBlockEnd(source, offset + 2, start)
    else if source.startsWith("\"\"\"", offset) then Right(offset + 3)
    else textBlockEnd(source, offset + 1, start)

  /** `counts` after the token `source[start, end)`, or the limit it exceeds. */
  private def counted(source: String, start: Int, end: Int, char: Char, counts: Counts): Either[Limit, Counts] = {
    val literal = char == '"' || char == '\''
    val ifStatements = counts.ifStatements + (if source.substring(start, end) == "if" then 1 else 0)
    val open = if "([{".contains(char) then char :: counts.open
      else if counts.open.headOption.exists(closers(_) == char) then counts.open.tail else counts.open
    val next = Counts(counts.tokens + 1, counts.segmentTokens + 1, ifStatements, open)
    if !literal && end - start > MaxTokenCharacters then Left(Limit(s"Keep each name or number within $MaxTokenCharacters characters.", start))
    else if next.tokens > MaxTokens then Left(Limit(s"Use at most $MaxTokens tokens in a program.", start))
    else if next.segmentTokens > MaxSegmentTokens then
      Left(Limit(s"Split this section into smaller statements (at most $MaxSegmentTokens tokens).", start))
    else if next.ifStatements > MaxIfStatements then Left(Limit(s"Use at most $MaxIfStatements if statements in a program.", start))
    else if next.open.size > MaxNesting then Left(Limit(s"Use at most $MaxNesting nested delimiters.", start))
    // These boundaries end parser recursion; commas and comments do not.
    else Right(if char == ';' || char == '{' || char == '}' then next.copy(segmentTokens = 0) else next)
  }
}
