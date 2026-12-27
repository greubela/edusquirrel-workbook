package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.{LayoutStyle, ParsedAstElement, Phase, SourceLayout, SourceSpan, TokenKind}
import it.evadid.vm.conversion.layer.SourceLayout.{Lines, Tokens, capped, kept}

/** Python's formatting ([[SourceLayout]]): the whitespace between the tokens of a readable text ([[PythonTokens]]) laid
  * out in [[LayoutStyle.python]]. Line breaks mean statements in Python, so none is added or removed: blocks are
  * indented one level each, read from the columns as written the way Python reads them; lines within brackets and
  * after a `\` are indented by the continuation; a comment line keeps the level its column names. Blank lines are
  * capped. Spacing follows PEP 8, operators read from the syntax tree as written (`=` of a keyword argument or of a
  * default without annotation stands without spaces, a slice's `:` keeps its spacing).
  */
private[conversion] object PythonLayout {
  private val style = LayoutStyle.python
  // The words after which a space stands, soft keywords included: a layout rule, not the reserved words of
  // SourceNames.reservedWords that decide what is a name.
  private val keywords = Set("and", "as", "assert", "async", "await", "case", "del", "elif", "else", "except", "for", "from", "global", "if",
    "import", "in", "is", "lambda", "match", "nonlocal", "not", "or", "raise", "return", "while", "with", "yield")

  /** What the syntax tree tells about the tokens: operators between spaces, `=` without them, prefix operators and
    * the colons of slices.
    */
  private final case class Facts(spaced: Set[Int], tight: Set[Int], tightAfter: Set[Int], slices: Set[Int])

  /** A block's lines: the column they are written at and their indentation. */
  private final case class Level(column: Int, indent: Int)

  /** The indentation of each line so far, the blocks open (innermost first) and the token that starts the logical line. */
  private final case class Indents(lines: Map[Int, Int], levels: List[Level], logical: Int)

  /** `text`, read as `module`, laid out within `within` (the whole text without one), its library code
    * ([[PythonLibraryCode]]) as written; `None` where its indentation does not read as blocks.
    */
  def formatted(text: String, module: PythonModule[Phase.Parsed], within: Option[SourceSpan]): Option[String] = {
    val tokens = Tokens(text, PythonTokens.scan(text))
    val facts = this.facts(tokens, module)
    val editable = SourceLayout.editable(tokens, within, PythonLibraryCode.ranges(text))
    val breaks = (0 to tokens.size).toVector.map(index =>
      if index == 0 || index == tokens.size || !editable(index) then tokens.lineBreaks(index) else capped(tokens.lineBreaks(index), style.maxBlankLines))
    val lines = Lines(breaks)
    val open = (0 until tokens.size).scanLeft(List.empty[Int]) { (open, index) =>
      if tokens(index).kind == TokenKind.Open then index :: open
      else if tokens(index).kind == TokenKind.Close && tokens.matching.get(index).exists(open.contains) then open.dropWhile(!tokens.matching.get(index).contains(_)).tail
      else open
    }
    (0 until tokens.size).filter(lines.startsLine).foldLeft(Option(Indents(Map.empty, Nil, 0))) { (state, index) =>
      state.flatMap { current =>
        val column = tokens.column(index, PythonSourceText.tabWidth)

        def of(token: Int) = current.lines(lines.startOf(token))

        def at(indent: => Int) = if editable(index) then indent else column

        open(index) match {
          case opener :: _ => Some(current.copy(lines = current.lines.updated(index,
            at(of(opener) + (if tokens.matching.get(index).contains(opener) then 0 else style.continuation)))))
          case Nil if index > 0 && tokens(index - 1).kind == TokenKind.Continuation =>
            Some(current.copy(lines = current.lines.updated(index, at(of(current.logical) + style.continuation))))
          case Nil if tokens(index).kind == TokenKind.Comment =>
            val opensBlock = tokens.previousCode(index).exists(previous => tokens.is(previous, ":") && open(previous).isEmpty)
            Some(current.copy(lines = current.lines.updated(index, at(current.levels match {
              case Nil => 0
              case top :: _ if column > top.column && opensBlock => top.indent + style.indent
              case levels => levels.find(_.column <= column).getOrElse(levels.last).indent
            }))))
          case Nil =>
            val levels = current.levels match {
              case Nil => Some(List(Level(column, at(0))))
              case top :: _ if column > top.column => Some(Level(column, at(top.indent + style.indent)) :: current.levels)
              case levels => Some(levels.dropWhile(_.column > column)).filter(_.headOption.exists(_.column == column))
            }
            levels.map(found => Indents(current.lines.updated(index, at(found.head.indent)), found, index))
        }
      }
    }.map(indents => SourceLayout.written(tokens, editable, breaks, indents.lines, spacing(tokens, facts, _)))
  }

  private def facts(tokens: Tokens, module: PythonModule[Phase.Parsed]): Facts = {
    def symbols(from: Int, to: Int, spelled: String*): Seq[Int] =
      (tokens.at(from) until tokens.at(to)).filter(index => tokens(index).kind == TokenKind.Symbol && (spelled.isEmpty || tokens.is(index, spelled *)))

    def between(parts: Seq[ParsedAstElement], spelled: String*): Seq[Int] =
      parts.sliding(2).toSeq.flatMap { case Seq(left, right) => symbols(left.span.end, right.span.start, spelled *); case _ => Nil }

    def first(span: SourceSpan): Int = tokens.at(span.start)

    def defaultSign(node: PythonParameter[?]) = node.default.toSeq.flatMap(value => symbols(node.span.start, value.span.start, "="))

    // An f-string is one token: the fields within it are laid out as written.
    val all = module.subtree.toVector
    val strings = all.collect { case node: PythonFormattedText => node.span }
    val nodes = all.filterNot {
      case node: ParsedAstElement => strings.exists(string => string.start < node.span.start && node.span.end <= string.end)
      case _ => false
    }
    val spaced = nodes.flatMap {
      case node: PythonBinary[?] => symbols(node.left.span.end, node.right.span.start)
      case node: PythonComparison => between(node.first +: node.comparisons.map(_._2))
      case node: PythonAssignment[?] => node.value.toSeq.flatMap(value => symbols(node.target.span.end, value.span.start, "="))
      case node: PythonAugmentedAssignment => symbols(node.target.span.end, node.value.span.start)
      case node: PythonChainedAssignment[?] => between(node.targets :+ node.value, "=")
      case node: PythonNamedExpression[?] => symbols(node.span.start, node.value.span.start, ":=")
      case node: PythonParameter[?] if node.typeHint.nonEmpty => defaultSign(node)
      case _ => Nil
    }
    val tight = nodes.flatMap {
      case node: PythonParameter[?] if node.typeHint.isEmpty => defaultSign(node)
      case node: PythonKeywordArgument[?] => symbols(node.span.start, node.value.span.start, "=")
      case _ => Nil
    }
    val tightAfter = nodes.collect {
      case node: PythonUnary[?] => first(node.span)
      case node: PythonStarred[?] => first(node.span)
      case node: PythonParameter[?] => first(node.span)
    }.filter(index => tokens(index).kind == TokenKind.Symbol)
    val slices = nodes.flatMap { case node: PythonSlice[?] => tokens.within(node.span).filter(tokens.is(_, ":")); case _ => Nil }
    Facts(spaced.toSet, tight.toSet, tightAfter.toSet, slices.toSet)
  }

  /** The whitespace within a line before token `index`. */
  private def spacing(tokens: Tokens, facts: Facts, index: Int): String = {
    val before = index - 1

    def value(token: Int) = tokens(token).kind == TokenKind.Word || tokens(token).kind == TokenKind.Number || tokens(token).kind == TokenKind.Literal

    def keyword(token: Int) = tokens(token).kind == TokenKind.Word && keywords(tokens.text(token))

    def name(token: Int) = tokens(token).kind == TokenKind.Word && !keywords(tokens.text(token))

    val laidOut =
      if tokens(index).kind == TokenKind.Comment then " " * style.inlineCommentGap
      else if tokens(index).kind == TokenKind.Continuation then " "
      else if facts.spaced(before) || facts.spaced(index) then " "
      else if facts.tight(before) || facts.tight(index) then ""
      else if tokens.is(index, ",", ";") then ""
      else if tokens.is(before, ",") then (if tokens(index).kind == TokenKind.Close then "" else " ")
      else if tokens.is(before, ";") then " "
      else if tokens(before).kind == TokenKind.Open || tokens(index).kind == TokenKind.Close then ""
      else if facts.tightAfter(before) || tokens.is(before, ".") then ""
      else if tokens.is(index, ".") then (if name(before) || tokens(before).kind == TokenKind.Close || tokens(before).kind == TokenKind.Literal then ""
      else kept(tokens, index))
      else if tokens.is(index, "(", "[") then
        (if keyword(before) then " " else if name(before) || tokens(before).kind == TokenKind.Close || tokens(before).kind == TokenKind.Literal then ""
        else kept(tokens, index))
      else if tokens.is(index, "{") then (if keyword(before) then " " else kept(tokens, index))
      else if tokens.is(before, ":") || tokens.is(index, ":") then
        (if facts.slices(before) || facts.slices(index) then kept(tokens, index) else if tokens.is(index, ":") then "" else " ")
      else if tokens.is(before, "->") || tokens.is(index, "->") then " "
      else if tokens.is(before, "@") then ""
      else if value(before) && value(index) then " "
      else kept(tokens, index)
    // Two operators written together could read as one.
    if laidOut.isEmpty && tokens(before).kind == TokenKind.Symbol && tokens(index).kind == TokenKind.Symbol then kept(tokens, index) else laidOut
  }
}
