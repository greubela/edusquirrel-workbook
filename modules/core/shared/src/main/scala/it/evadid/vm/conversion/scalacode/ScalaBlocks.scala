package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.layer.{SourceToken, TokenKind}

import scala.annotation.tailrec

/** Where Scala's statements and blocks start and end, as line breaks and indentation say it: the one place for both, so the
  * grammar ([[ScalaGrammar]]) knows only blocks and statements. A token's `depth` counts the brackets and blocks around it.
  *
  * @param blocks the blocks written by indentation: where each starts and where its last token ends.
  */
private[scalacode] final class ScalaBlocks private(source: String, tokens: Vector[SourceToken], depths: Map[Int, Int], starts: Set[Int], val blocks: Map[Int, Int],
    brackets: Map[Int, Int]) {
  private val code: Vector[SourceToken] = tokens.filter(_.kind != TokenKind.Comment)


  /** Whether a statement starts at `offset`, after a line break that ends the one before. */
  def startsStatement(offset: Int): Boolean = starts(offset)

  def depth(offset: Int): Option[Int] = depths.get(offset)

  /** How deeply the source nests brackets and blocks. */
  def deepest: Int = depths.values.maxOption.getOrElse(0)

  /** Where the bracket that opens at `offset` is closed, after its closing one; the source's end if it is not. */
  def closes(offset: Int): Int = brackets.getOrElse(offset, source.length)

  /** Where the first token at or after `offset` starts, comments apart; the source's end without one. */
  def next(offset: Int): Int = {
    @tailrec
    def search(from: Int, to: Int): Int =
      if from >= to then from
      else {
        val middle = (from + to) / 2
        if code(middle).start < offset then search(middle + 1, to) else search(from, middle)
      }

    code.lift(search(0, code.size)).fold(source.length)(_.start)
  }

  /** The words that follow the last statement of a body written on its line. */
  private val following = Set(";", "}", "else", "catch", "finally", "case")

  /** Whether the statement that starts at `start` may end at `end`: what follows belongs to another one. */
  def ends(start: Int, end: Int): Boolean = {
    val after = next(end)
    after >= source.length || starts(after) || depths(after) < depths.getOrElse(start, 0) ||
      following(code.find(_.start == after).fold("")(_.text(source)))
  }

  private lazy val index: Map[Int, Int] = tokens.zipWithIndex.map((token, index) => token.start -> index).toMap

  /** Where the statement whose first token is at `start` ends: before the next statement, `;` or the end of its block. */
  def statementEnd(start: Int): Int = index.get(start).fold(source.length) { first =>
    val level = depths(start)
    val end = tokens.indices.drop(first + 1).find { at =>
      val token = tokens(at)
      depths(token.start) < level || depths(token.start) == level && (starts(token.start) || token.kind == TokenKind.Comment || token.text(source) == ";")
    }
    tokens(end.fold(tokens.size)(identity) - 1).end
  }
}

private[scalacode] object ScalaBlocks {
  /** What is open around a token: a bracket, or an indented block that started at `start`. */
  private enum Region(val width: Int) {
    case Bracket(close: Char, lines: Int) extends Region(lines)
    case Indented(start: Int, column: Int) extends Region(column)
  }

  /** The words after which a deeper line starts a block. */
  private val blockOpeners = Set("=", "=>", "then", "else", "do", "try", "catch", "finally", "yield", "match", ":")

  /** The words that cannot end a statement: a line break after one continues it. */
  private val unfinished = Set("if", "else", "then", "do", "while", "for", "yield", "match", "class", "def", "val", "var", "object", "trait", "enum", "case",
    "extends", "with", "new", "import", "package", "try", "catch", "finally", "throw", "type", "derives") ++ ScalaModifier.words

  /** The words that cannot start a statement: a line break before one continues it. */
  private val continuing = Set("else", "catch", "finally", "then", "do", "extends", "with", "yield", "match", "derives")

  private val closing = Map('(' -> ')', '[' -> ']', '{' -> '}')

  private final case class State(open: List[Region] = Nil, depths: Map[Int, Int] = Map.empty, starts: Set[Int] = Set.empty, blocks: Map[Int, Int] = Map.empty,
      previous: Option[SourceToken] = None, comments: Vector[SourceToken] = Vector.empty)

  def read(source: String, tokens: Vector[SourceToken]): ScalaBlocks = {
    def column(offset: Int): Int = offset - (source.lastIndexOf('\n', offset - 1) + 1)

    def lineIndent(offset: Int): Int = {
      val start = source.lastIndexOf('\n', offset - 1) + 1
      Iterator.from(start).takeWhile(index => index < source.length && " \t".contains(source.charAt(index))).size
    }

    def breaks(from: Int, to: Int): Int = source.substring(from, to).count(_ == '\n')

    val brackets = tokens.foldLeft((Map.empty[Int, Int], List.empty[Int])) {
      case ((pairs, open), token) if token.kind == TokenKind.Open => (pairs, token.start :: open)
      case ((pairs, start :: outer), token) if token.kind == TokenKind.Close => (pairs.updated(token.start, start), outer)
      case (done, _) => done
    }._1
    val before = tokens.filter(_.kind != TokenKind.Comment).sliding(2).collect { case Seq(first, second) => second.start -> first.text(source) }.toMap

    /** Whether `token` closes the condition of an `if`, `while` or `for` in brackets, whose body may follow on its own line. */
    def closesCondition(token: SourceToken) = token.kind == TokenKind.Close && brackets.get(token.start).flatMap(before.get).exists(Set("if", "while", "for"))

    def continues(token: SourceToken, next: SourceToken): Boolean = {
      val text = token.text(source)
      // An operator with a space after it stands between its values (`+ b`), one without before its only one (`-b`).
      val infix = token.kind == TokenKind.Symbol && ScalaTokens.isOperatorPart(text.head) && text.head != '@' &&
        source.lift(token.end).forall(_.isWhitespace)
      continuing(text) || infix || Set(".", ",", ")", "]", "}", ";")(text) || (text == "{" && breaks(next.end, token.start) < 2)
    }

    def unended(token: SourceToken): Boolean = {
      val text = token.text(source)
      // `end if` is complete.
      unfinished(text) && !before.get(token.start).contains("end") || before.get(token.start).contains("@") || token.kind == TokenKind.Open || token.kind == TokenKind.Symbol || closesCondition(token)
    }

    /** The blocks open at `state` closed down to `kept` regions, each ending with its last token or comment. */
    def closed(state: State, kept: Int): State = state.open.take(state.open.size - kept).foldLeft(state) {
      case (current, Region.Indented(start, width)) =>
        val own = current.comments.takeWhile(comment => current.previous.exists(last => breaks(last.end, comment.start) == 0) || column(comment.start) >= width)
        val end = (current.previous.toVector ++ own).map(_.end).max
        current.copy(open = current.open.tail, blocks = current.blocks.updated(start, end), comments = current.comments.drop(own.size),
          depths = current.depths ++ own.map(_.start -> current.open.size))
      case (current, _) => current.copy(open = current.open.tail)
    }

    def placed(state: State): State =
      state.copy(depths = state.depths ++ state.comments.map(_.start -> state.open.size), comments = Vector.empty)

    val read = tokens.foldLeft(State()) { (state, token) =>
      if token.kind == TokenKind.Comment then state.copy(comments = state.comments :+ token)
      else {
        val newLine = state.previous.forall(last => breaks(last.end, token.start) > 0)
        val at = column(token.start)
        val text = token.text(source)
        // A closing bracket ends the blocks inside it, a line further left the blocks it has left.
        val kept =
          if token.kind == TokenKind.Close then {
            val inner = state.open.takeWhile { case Region.Bracket(close, _) => close != text.head; case _ => true }
            if inner.size < state.open.size then state.open.size - inner.size else state.open.size
          } else if newLine then state.open.size - state.open.takeWhile { case Region.Indented(_, width) => at < width; case _ => false }.size
          else if text == "," then state.open.size - state.open.takeWhile(_.isInstanceOf[Region.Indented]).size
          else state.open.size
        val outside = closed(state, if text == "," && !state.open.exists(_.isInstanceOf[Region.Bracket]) then state.open.size else kept)
        val width = outside.open.headOption.fold(0)(_.width)
        val opener = outside.previous.exists(last => blockOpeners(last.text(source)) || closesCondition(last)) &&
          !Set("then", "do")(text) && token.kind != TokenKind.Close
        val opens = newLine && opener && at > width
        // A block starts with the comments before its first statement.
        val start = outside.comments.headOption.filter(_ => opens).getOrElse(token).start
        val entered = placed(if opens then outside.copy(open = Region.Indented(start, at) :: outside.open) else outside)
        val inBrackets = entered.open.headOption.exists { case Region.Bracket(close, _) => close != '}'; case _ => false }
        val begins = newLine && !inBrackets && (opens || !outside.previous.exists(unended) && !outside.previous.exists(last => continues(token, last)))
        val closes = token.kind == TokenKind.Close && entered.open.headOption.exists { case Region.Bracket(close, _) => close == text.head; case _ => false }
        val depth = entered.open.size - (if closes then 1 else 0)
        val open = if token.kind == TokenKind.Open then Region.Bracket(closing(text.head), lineIndent(token.start)) :: entered.open
        else entered.open.drop(if closes then 1 else 0)
        entered.copy(open = open, depths = entered.depths.updated(token.start, depth),
          starts = if begins then entered.starts + token.start else entered.starts, previous = Some(token))
      }
    }
    val all = placed(closed(read, 0))
    new ScalaBlocks(source, tokens, all.depths, all.starts, all.blocks, brackets.map((close, open) => open -> (close + 1)))
  }
}
