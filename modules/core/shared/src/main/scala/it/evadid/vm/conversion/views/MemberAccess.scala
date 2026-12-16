package it.evadid.vm.conversion.views

import it.evadid.vm.conversion.layer.{SourceLayout, TokenKind}

import scala.annotation.tailrec

/** A member being written after a receiver and a dot: the receiver's steps from its first name, read from the tokens
  * before the cursor (`servers.a`, `self.items[0].na`, `s.getName().`); the member's name typed so far is not part of
  * it.
  */
private[conversion] final case class MemberAccess(receiver: Vector[MemberAccess.Step])

private[conversion] object MemberAccess {
  /** One step of a receiver: a name, a call of a name (`getName()`, `Server()`), or an index (`[0]`). */
  enum Step {
    case Name(name: String)
    case Call(name: String)
    case Index
  }

  /** The member access that the end of `before`, the tokens of a text up to the cursor, writes: a dot after a receiver,
    * then the start of a name or nothing; none elsewhere (after a literal, in a comment).
    */
  def of(before: SourceLayout.Tokens): Option[MemberAccess] = {
    val last = before.size - 1
    val typing = before.kind(last).contains(TokenKind.Word) && before(last).end == before.source.length
    val dot = if typing then last - 1 else last
    if before.is(dot, ".") then receiver(before, dot - 1, Nil).map(steps => MemberAccess(steps.toVector)) else None
  }

  /** Whether `offset` of a text, read as its `tokens`, is where a name is written without a receiver: after whitespace,
    * an operator or a bracket, or within a name being typed, but not after a dot (that is a [[MemberAccess]]) nor within
    * a comment (a line comment up to its line's end), a literal or a number.
    */
  def writesName(tokens: SourceLayout.Tokens, offset: Int): Boolean = {
    val touched = tokens.at(offset) - 1
    val within = touched >= 0 && offset <= tokens(touched).end
    val previous = if within && tokens.kind(touched).contains(TokenKind.Word) then touched - 1 else touched

    def lineComment = tokens.kind(previous).contains(TokenKind.Comment) && Seq("//", "#").exists(tokens.text(previous).startsWith) &&
      !tokens.source.substring(tokens(previous).end, offset).contains('\n')

    def inside = within && tokens.kind(touched).exists(Set(TokenKind.Literal, TokenKind.Number, TokenKind.Comment))

    !inside && !lineComment && !tokens.is(previous, ".")
  }

  /** The steps of the receiver that ends with the token `end`, before the steps `after` it. */
  @tailrec private def receiver(tokens: SourceLayout.Tokens, end: Int, after: List[Step]): Option[List[Step]] = {
    val read: Option[(Step, Int)] = tokens.kind(end) match {
      case Some(TokenKind.Word) => Some(Step.Name(tokens.text(end)) -> (end - 1))
      case Some(TokenKind.Close) if tokens.is(end, ")") => tokens.matching.get(end).filter(open => tokens.kind(open - 1).contains(TokenKind.Word))
        .map(open => Step.Call(tokens.text(open - 1)) -> (open - 2))
      case _ => None
    }
    read match {
      case Some((step, previous)) if tokens.is(previous, ".") => receiver(tokens, previous - 1, step :: after)
      case Some((step, _)) => Some(step :: after)
      case None if tokens.is(end, "]") => tokens.matching.get(end) match {
        case Some(open) => receiver(tokens, open - 1, Step.Index :: after)
        case None => None
      }
      case None => None
    }
  }
}
