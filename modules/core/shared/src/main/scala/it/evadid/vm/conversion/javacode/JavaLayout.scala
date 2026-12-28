package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.cfamily.CFamilyTokens
import it.evadid.vm.conversion.layer.{LayoutStyle, Phase, SourceLayout, SourceSpan, TokenKind}
import it.evadid.vm.conversion.layer.SourceLayout.{Lines, Tokens, capped, kept}

/** Java's formatting ([[SourceLayout]]): the whitespace between the tokens of a readable text ([[CFamilyTokens]]) laid out
  * in [[LayoutStyle.java]], read from its syntax tree as written. Braces open blocks on their header's line and close
  * them on a line of their own, with `else`, `catch`, `finally` and a do loop's `while` after them; a block's statements
  * stand one per line, indented one level per block (a body without braces too), and a statement continued on another
  * line is indented by the continuation. Line breaks within a statement stay where they are, blank lines are capped and
  * dropped at a block's edges. Operators the tree reads as binary or assigning stand between spaces, unary ones at their
  * operand; what the tree cannot tell apart (`<` of a type) keeps its spacing.
  */
private[conversion] object JavaLayout {
  private val style = LayoutStyle.java
  // The words after which a space stands, soft keywords included: a layout rule, not the reserved words of
  // SourceNames.reservedWords that decide what is a name.
  private val keywords = Set("if", "for", "while", "switch", "catch", "synchronized", "try", "return", "throw", "assert", "yield", "case")

  /** A body without braces: its tokens and the token whose line it is indented from. */
  private final case class Body(first: Int, last: Int, opener: Int)

  /** What the syntax tree tells about the tokens: operators between spaces or at their operand, the braces of blocks
    * (a block's `{` with its `}`), bodies without braces, the colons that end a case label, the ends of annotations
    * and the `}` of do loops.
    */
  private final case class Facts(spaced: Set[Int], tightAfter: Set[Int], tightBefore: Set[Int], blocks: Map[Int, Int], bodies: Vector[Body],
      labels: Set[Int], annotationEnds: Set[Int], doBodyEnds: Set[Int]) {
    val blockCloses: Set[Int] = blocks.values.toSet
  }

  private enum FrameKind {
    case Bracket, Block, Inline, Body
  }

  /** An open bracket, brace or body without braces, from the token `opener`; a body ends after its token `last`. */
  private final case class Frame(opener: Int, kind: FrameKind, last: Int = -1)

  /** `text`, read as `unit`, laid out within `within` (the whole text without one). */
  def formatted(text: String, unit: JavaCompilationUnit[Phase.Parsed], within: Option[SourceSpan]): String = {
    val tokens = Tokens(text, CFamilyTokens.scan(text)._1)
    val facts = this.facts(tokens, unit)
    val frames = framesAt(tokens, facts)
    val editable = SourceLayout.editable(tokens, within)
    val breaks = (0 to tokens.size).toVector.map(index =>
      if index == 0 || index == tokens.size || !editable(index) then tokens.lineBreaks(index) else lineBreaks(tokens, facts, frames, index))
    val lines = Lines(breaks)
    val indents = (0 until tokens.size).filter(lines.startsLine).foldLeft(Map.empty[Int, Int]) { (indents, index) =>
      def of(token: Int) = indents(lines.startOf(token))

      indents.updated(index, if index == 0 then (if editable(0) then 0 else tokens.column(0))
      else if !editable(index) then tokens.column(index) else indent(tokens, facts, frames(index), index, of))
    }
    SourceLayout.written(tokens, editable, breaks, indents, spacing(tokens, facts, _))
  }

  private def facts(tokens: Tokens, unit: JavaCompilationUnit[Phase.Parsed]): Facts = {
    def symbols(from: Int, to: Int, spelled: String*): Seq[Int] =
      (tokens.at(from) until tokens.at(to)).filter(index => tokens(index).kind == TokenKind.Symbol && (spelled.isEmpty || tokens.is(index, spelled *)))

    def first(span: SourceSpan): Int = tokens.at(span.start)

    def last(span: SourceSpan): Int = tokens.at(span.end) - 1

    val nodes = unit.subtree.toVector
    val spaced = nodes.flatMap {
      case node: JavaBinary[?] => symbols(node.left.span.end, node.right.span.start)
      case node: JavaAssignment[?] => symbols(node.target.span.end, node.value.span.start)
      case node: JavaAssignmentExpression[?] => symbols(node.target.span.end, node.value.span.start)
      case node: JavaCompoundAssignment => symbols(node.target.span.end, node.value.span.start)
      case node: JavaCompoundAssignmentExpression => symbols(node.target.span.end, node.value.span.start)
      case node: JavaVariableDeclaration[?] => node.value.toSeq.flatMap(value => symbols(node.nameSpan.end, value.span.start, "="))
      case node: JavaConditional[?] => symbols(node.condition.span.end, node.whenTrue.span.start) ++ symbols(node.whenTrue.span.end, node.whenFalse.span.start)
      case node: JavaLambda[?] => symbols(node.span.start, node.body.span.start, "->")
      case node: JavaForEach[?] => symbols(node.variable.span.end, node.iterable.span.start, ":")
      case node: JavaBlock[?] => Seq(first(node.span)).filter(tokens.is(_, "->"))
      case _ => Nil
    }
    val tightAfter = nodes.collect {
      case node: JavaUnary[?] => first(node.span)
      case node: JavaUpdate[?] if node.prefix => first(node.span)
    }
    val tightBefore = nodes.collect { case node: JavaUpdate[?] if !node.prefix => tokens.at(node.operand.span.end) }
    val blocks = nodes.flatMap {
      case node: JavaBlock[?] => Seq(first(node.span)).filter(open => tokens.is(open, "{") && tokens(open).start == node.span.start)
      case node: JavaSwitch[?] => (tokens.at(node.selector.span.end) until last(node.span)).find(tokens.is(_, "{")).toSeq
      case node: JavaSwitchExpression[?] => (tokens.at(node.selector.span.end) until last(node.span)).find(tokens.is(_, "{")).toSeq
      case _ => Nil
    }.flatMap(open => tokens.matching.get(open).map(open -> _)).toMap
    val braceless = nodes.collect { case node: JavaBlock[?] if !blocks.contains(first(node.span)) => tokens.within(node.span) }.filter(_.nonEmpty)
    val bodies = braceless.flatMap { inside =>
      val start = if tokens.is(inside.head, ":", "->") then inside.head + 1 else inside.head
      Option.when(start <= inside.last) {
        val before = start - 1
        Body(start, inside.last, if tokens.is(before, ")") then tokens.matching.getOrElse(before, before) else before)
      }
    }
    Facts(spaced.toSet, tightAfter.toSet, tightBefore.toSet, blocks, bodies,
      braceless.map(_.head).filter(tokens.is(_, ":")).toSet,
      nodes.collect { case node: JavaAnnotation[?] => last(node.span) }.toSet,
      nodes.collect { case node: JavaDoWhile[?] => last(node.body.span) }.filter(tokens.is(_, "}")).toSet)
  }

  /** The frames open at each token, before it: brackets and braces from the tokens, bodies without braces from the tree. */
  private def framesAt(tokens: Tokens, facts: Facts): Vector[List[Frame]] = {
    val starting = facts.bodies.groupBy(_.first).view.mapValues(_.sortBy(-_.last)).toMap
    (0 until tokens.size).foldLeft((List.empty[Frame], Vector.empty[List[Frame]])) { case ((open, found), index) =>
      val before = starting.getOrElse(index, Vector.empty).foldLeft(open)((stack, body) => Frame(body.opener, FrameKind.Body, body.last) :: stack)
      val after = tokens(index).kind match {
        case TokenKind.Open => Frame(index, if tokens.is(index, "{") then (if facts.blocks.contains(index) then FrameKind.Block else FrameKind.Inline)
        else FrameKind.Bracket) :: before
        case TokenKind.Close => tokens.matching.get(index).fold(before)(opener =>
          if before.exists(frame => frame.opener == opener && frame.kind != FrameKind.Body) then
            before.dropWhile(frame => frame.opener != opener || frame.kind == FrameKind.Body).tail
          else before)
        case _ => before
      }
      (after.dropWhile(frame => frame.kind == FrameKind.Body && frame.last == index), found :+ before)
    }._2
  }

  /** Whether `frames` hold statements: a block's, a body's or the text's own, not a bracket's or an initializer's. */
  private def holdsStatements(frames: List[Frame]): Boolean = frames.headOption.forall(frame => frame.kind == FrameKind.Block || frame.kind == FrameKind.Body)

  /** The line breaks of the editable gap before token `index`. */
  private def lineBreaks(tokens: Tokens, facts: Facts, frames: Vector[List[Frame]], index: Int): Int = {
    val before = index - 1
    val written = tokens.lineBreaks(index)
    val trailingComment = tokens(index).kind == TokenKind.Comment && written == 0
    val joined =
      (facts.blocks.contains(index) && (tokens(before).kind == TokenKind.Word || tokens.is(before, ")", "->", ">"))) ||
        (facts.blockCloses(before) && (tokens.is(index, "else", "catch", "finally") || (tokens.is(index, "while") && facts.doBodyEnds(before))))
    val broken = !trailingComment && (
      facts.blocks.get(before).exists(_ != index) ||
        (facts.blockCloses(index) && !facts.blocks.get(before).contains(index)) ||
        (tokens.is(before, ";") && holdsStatements(frames(before))) ||
        facts.labels(before) ||
        (facts.blockCloses(before) && !tokens.is(index, ")", ",", ";", ".")))
    val lines =
      if tokens(before).kind == TokenKind.Comment && tokens.text(before).startsWith("//") then written.max(1)
      else if joined then 0
      else if broken then written.max(1)
      else written
    capped(lines, if facts.blocks.contains(before) || facts.blockCloses(index) then 0 else style.maxBlankLines)
  }

  /** The indentation of the line that token `index` starts, from the lines of the tokens that opened its `frames`. */
  private def indent(tokens: Tokens, facts: Facts, frames: List[Frame], index: Int, lineOf: Int => Int): Int = {
    val closes = tokens(index).kind == TokenKind.Close && frames.headOption.exists(frame => tokens.matching.get(index).contains(frame.opener))
    frames.headOption match {
      case Some(frame) if closes => lineOf(frame.opener)
      case Some(Frame(opener, FrameKind.Bracket, _)) => lineOf(opener) + style.continuation
      case Some(frame) => lineOf(frame.opener) + style.indent + (if startsStatement(tokens, facts, frames, index) then 0 else style.continuation)
      case None => if startsStatement(tokens, facts, frames, index) then 0 else style.continuation
    }
  }

  /** Whether token `index`, which starts a line, starts a statement, a member or a comment rather than continuing one. */
  private def startsStatement(tokens: Tokens, facts: Facts, frames: List[Frame], index: Int): Boolean =
    tokens(index).kind == TokenKind.Comment || facts.bodies.exists(_.first == index) || tokens.previousCode(index).forall { previous =>
      tokens.is(previous, ";", "{", "}") || facts.annotationEnds(previous) || (tokens.is(previous, ":") && !facts.spaced(previous)) ||
        (tokens.is(previous, ",") && frames.headOption.exists(frame => frame.kind == FrameKind.Inline || frame.kind == FrameKind.Block))
    }

  /** The whitespace within a line before token `index`. */
  private def spacing(tokens: Tokens, facts: Facts, index: Int): String = {
    val before = index - 1

    def value(token: Int) = tokens(token).kind == TokenKind.Word || tokens(token).kind == TokenKind.Number || tokens(token).kind == TokenKind.Literal

    val laidOut =
      if tokens(index).kind == TokenKind.Comment then " " * style.inlineCommentGap
      else if tokens(before).kind == TokenKind.Comment then " "
      else if facts.spaced(before) || facts.spaced(index) then " "
      else if tokens.is(index, ",", ";") then ""
      else if tokens.is(before, ",") then " "
      else if tokens.is(before, ";") then (if tokens.is(index, ")", ";") then "" else " ")
      else if tokens.is(before, "(", "[") || tokens.is(index, ")", "]") then ""
      else if facts.tightAfter(before) || facts.tightBefore(index) then ""
      else if tokens.is(before, ".", "::", "@") || tokens.is(index, ".", "::") then ""
      else if tokens.is(index, "(") then
        (if tokens(before).kind == TokenKind.Word then (if keywords(tokens.text(before)) then " " else "") else kept(tokens, index))
      else if tokens.is(index, "[") then (if tokens(before).kind == TokenKind.Word || tokens.is(before, ")", "]") then "" else kept(tokens, index))
      else if tokens.is(index, "{") then (if tokens.is(before, "{") then kept(tokens, index) else " ")
      else if tokens.is(before, "{") || tokens.is(index, "}") then ""
      else if tokens.is(before, "}") then (if tokens(index).kind == TokenKind.Word then " " else kept(tokens, index))
      else if tokens.is(before, "->") || tokens.is(index, "->") then " "
      else if value(before) && value(index) then " "
      else if tokens.is(index, ":") then ""
      else if tokens.is(before, ":") then " "
      else if tokens.is(before, ")") && value(index) then " "
      else kept(tokens, index)
    // Two operators written together could read as one.
    if laidOut.isEmpty && tokens(before).kind == TokenKind.Symbol && tokens(index).kind == TokenKind.Symbol then kept(tokens, index) else laidOut
  }
}
