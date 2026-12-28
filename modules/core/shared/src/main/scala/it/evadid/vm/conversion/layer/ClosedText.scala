package it.evadid.vm.conversion.layer

import fastparse.*
import fastparse.NoWhitespace.*

/** Checks on text the grammars cannot read, by how its language writes comments and strings ([[TextStyle]]). */
private[conversion] object ClosedText {
  /** Brackets nested deeper than this count as unclosed, which keeps the check's stack bounded. */
  private val maxBracketDepth = 256

  /** Whether `text` closes all its brackets, strings and comments: Java's (`//`, `/* */`, `"…"`, `'…'`, text blocks)
    * or Python's (`#`, `"…"`, `'…'`, triple-quoted strings); a string in single quotes ends at its line. No closing
    * bracket may be left over.
    */
  def balanced(text: String, style: TextStyle): Boolean =
    fastparse.parse(text, closedText(style)(using _)).isSuccess

  private def closedText[ctx: P](style: TextStyle): P[Unit] = P(closedItem(style, 0).rep ~~ End)

  /** Whether `text` holds only whitespace and closed comments. */
  def trivia(text: String, style: TextStyle): Boolean =
    fastparse.parse(text, triviaText(style)(using _)).isSuccess

  private def triviaText[ctx: P](style: TextStyle): P[Unit] = P((CharsWhile(_.isWhitespace, 1) | closedComment(style)).repX ~~ End)

  private def closedItem[ctx: P](style: TextStyle, depth: Int): P[Unit] =
    P(closedComment(style) | closedString(style) | closedGroup(style, depth) |
      ((if style == TextStyle.Python then Pass else P(!"/*")) ~~ CharPred(c => !"()[]{}\"'".contains(c))))

  private def closedComment[ctx: P](style: TextStyle): P[Unit] =
    if style == TextStyle.Python then P("#" ~~ CharsWhile(c => c != '\n' && c != '\r', 0))
    else P("//" ~~ CharsWhile(c => c != '\n' && c != '\r', 0) | "/*" ~~/ (!"*/" ~~ AnyChar).repX ~~ "*/")

  private def closedString[ctx: P](style: TextStyle): P[Unit] = {
    def multiline(quote: String) = P(quote ~~/ (("\\" ~~ AnyChar) | (!quote ~~ AnyChar)).repX ~~ quote)

    def line(quote: String) = P(quote ~~/ (("\\" ~~ AnyChar) | (!quote ~~ CharPred(c => c != '\n' && c != '\r'))).repX ~~ quote)

    P(multiline("\"\"\"") | (if style == TextStyle.Python then multiline("'''") else P(Fail)) | line("\"") | line("'"))
  }

  private def closedGroup[ctx: P](style: TextStyle, depth: Int): P[Unit] =
    if depth >= maxBracketDepth then P(Fail)
    else P("(" ~~/ closedItem(style, depth + 1).repX ~~ ")" | "[" ~~/ closedItem(style, depth + 1).repX ~~ "]" |
      "{" ~~/ closedItem(style, depth + 1).repX ~~ "}")

  /** `text` without its comments, Java's (`//`, `/* */`) or Python's (`#`), its strings kept as written; a comment or
    * string not closed runs to the end.
    */
  def withoutComments(text: String, style: TextStyle): String =
    fastparse.parse(text, codeOnly(style)(using _)) match {
      case Parsed.Success(code, _) => code
      case _: Parsed.Failure => text
    }

  private def codeOnly[ctx: P](style: TextStyle): P[String] = P((comment(style).map(_ => "") | string(style).! | AnyChar.!).repX.map(_.mkString))

  /** A string as `style` writes it, closed or running to the end. */
  private def string[ctx: P](style: TextStyle): P[Unit] = {
    def quoted(quote: String) = P(quote ~~ (("\\" ~~ AnyChar) | (!quote ~~ AnyChar)).repX ~~ quote.?)

    P(quoted("\"\"\"") | (if style == TextStyle.Python then quoted("'''") else P(Fail)) | quoted("\"") | quoted("'"))
  }

  private def comment[ctx: P](style: TextStyle): P[Unit] =
    if style == TextStyle.Python then P("#" ~~ CharsWhile(c => c != '\n' && c != '\r', 0))
    else P("//" ~~ CharsWhile(c => c != '\n' && c != '\r', 0) | "/*" ~~ (!"*/" ~~ AnyChar).repX ~~ "*/".?)
}

/** How a language's text writes comments and strings, which [[ClosedText]]'s checks for text the grammars cannot read
  * follow: Python's (`#`, triple-quoted strings in either quote) or C's family (`//`, `/* */`, Java's text blocks),
  * Java's and Arduino C's.
  */
enum TextStyle {
  case Python, CFamily
}
