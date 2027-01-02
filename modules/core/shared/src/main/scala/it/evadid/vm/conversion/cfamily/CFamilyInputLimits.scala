package it.evadid.vm.conversion.cfamily

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}

/** The input limits that keep the C-family grammars' recursion and work bounded (Java's and Arduino C's program
  * parsers): length, tokens, nesting and statement size. Exceeding one, or an unclosed comment or literal, makes the
  * source unreadable at the reported offset. It counts the tokens of the plain character scan ([[CFamilyTokens]]), not
  * the lexers' rules ([[CFamilyLexer]]): the grammars lex inline, and the input must be bounded before any grammar rule
  * runs.
  */
private[conversion] object CFamilyInputLimits {
  final case class Limit(reason: UnsupportedReason, offset: Int)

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
  def check(source: String): Either[Limit, Unit] = check(source, CFamilyTokens.scan)(_ => false)

  /** As [[check]], of the tokens another language's `scan` finds, where a segment also ends before each token
    * `endsSegment` tells among them (Scala's line breaks).
    */
  def check(source: String, scan: String => (Vector[SourceToken], Option[Limit]))(endsSegment: SourceToken => Boolean)
  : Either[Limit, Unit] =
    if source.length > MaxSourceCharacters then Left(Limit(UnsupportedReason.ProgramLength(MaxSourceCharacters), MaxSourceCharacters))
    else {
      val (tokens, unclosed) = scan(source)
      tokens.filter(_.kind != TokenKind.Comment).foldLeft[Either[Limit, Counts]](Right(Counts()))((counts, token) =>
        counts.flatMap(before => counted(source, token, if endsSegment(token) then before.copy(segmentTokens = 0) else before))).flatMap(_ => unclosed.toLeft(()))
    }

  /** `counts` after `token`, or the limit it exceeds. */
  private def counted(source: String, token: SourceToken, counts: Counts): Either[Limit, Counts] = {
    val char = source.charAt(token.start)
    val ifStatements = counts.ifStatements + (if token.text(source) == "if" then 1 else 0)
    val open = if "([{".contains(char) then char :: counts.open
    else if counts.open.headOption.exists(closers(_) == char) then counts.open.tail else counts.open
    val next = Counts(counts.tokens + 1, counts.segmentTokens + 1, ifStatements, open)
    if token.kind != TokenKind.Literal && token.end - token.start > MaxTokenCharacters then
      Left(Limit(UnsupportedReason.TokenLength(MaxTokenCharacters), token.start))
    else if next.tokens > MaxTokens then Left(Limit(UnsupportedReason.TokenCount(MaxTokens), token.start))
    else if next.segmentTokens > MaxSegmentTokens then
      Left(Limit(UnsupportedReason.SegmentLength(MaxSegmentTokens), token.start))
    else if next.ifStatements > MaxIfStatements then Left(Limit(UnsupportedReason.IfCount(MaxIfStatements), token.start))
    else if next.open.size > MaxNesting then Left(Limit(UnsupportedReason.NestingDepth(MaxNesting), token.start))
    // These boundaries end parser recursion; commas and comments do not.
    else Right(if char == ';' || char == '{' || char == '}' then next.copy(segmentTokens = 0) else next)
  }
}
