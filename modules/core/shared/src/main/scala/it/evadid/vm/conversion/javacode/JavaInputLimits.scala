package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}

/** The input limits that keep the Java grammar's recursion and work bounded ([[JavaProgramParser]]): length, tokens,
  * nesting and statement size. Exceeding one, or an unclosed comment or literal, makes the source unreadable at the
  * reported offset. It counts the tokens of the plain character scan ([[JavaTokens]]), not the lexer's rules
  * ([[JavaLexer]]): the grammar lexes inline, and the input must be bounded before any grammar rule runs.
  */
private[conversion] object JavaInputLimits {
  final case class Limit(message: String, offset: Int)

  val MaxSourceCharacters = 32768
  val MaxTokens = 8192
  val MaxTokenCharacters = 128
  val MaxNesting = 16
  val MaxSegmentTokens = 128
  val MaxIfStatements = 32

  private val closers = Map('(' -> ')', '[' -> ']', '{' -> '}')

  /** What has been counted so far; `open` are the unclosed delimiters, innermost first. */
  private final case class Counts(tokens: Int = 0, segmentTokens: Int = 0, ifStatements: Int = 0, open: List[Char] = Nil)

  /** The first limit `source` exceeds, in source order; comments do not count. */
  def check(source: String): Either[Limit, Unit] =
    if source.length > MaxSourceCharacters then Left(Limit(s"Keep the program within $MaxSourceCharacters characters.", MaxSourceCharacters))
    else {
      val (tokens, unclosed) = JavaTokens.scan(source)
      tokens.filter(_.kind != TokenKind.Comment).foldLeft[Either[Limit, Counts]](Right(Counts()))((counts, token) =>
        counts.flatMap(counted(source, token, _))).flatMap(_ => unclosed.toLeft(()))
    }

  /** `counts` after `token`, or the limit it exceeds. */
  private def counted(source: String, token: SourceToken, counts: Counts): Either[Limit, Counts] = {
    val char = source.charAt(token.start)
    val ifStatements = counts.ifStatements + (if token.text(source) == "if" then 1 else 0)
    val open = if "([{".contains(char) then char :: counts.open
      else if counts.open.headOption.exists(closers(_) == char) then counts.open.tail else counts.open
    val next = Counts(counts.tokens + 1, counts.segmentTokens + 1, ifStatements, open)
    if token.kind != TokenKind.Literal && token.end - token.start > MaxTokenCharacters then
      Left(Limit(s"Keep each name or number within $MaxTokenCharacters characters.", token.start))
    else if next.tokens > MaxTokens then Left(Limit(s"Use at most $MaxTokens tokens in a program.", token.start))
    else if next.segmentTokens > MaxSegmentTokens then
      Left(Limit(s"Split this section into smaller statements (at most $MaxSegmentTokens tokens).", token.start))
    else if next.ifStatements > MaxIfStatements then Left(Limit(s"Use at most $MaxIfStatements if statements in a program.", token.start))
    else if next.open.size > MaxNesting then Left(Limit(s"Use at most $MaxNesting nested delimiters.", token.start))
    // These boundaries end parser recursion; commas and comments do not.
    else Right(if char == ';' || char == '{' || char == '}' then next.copy(segmentTokens = 0) else next)
  }
}
