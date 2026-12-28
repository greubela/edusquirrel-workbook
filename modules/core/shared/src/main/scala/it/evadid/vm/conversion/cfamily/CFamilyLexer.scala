package it.evadid.vm.conversion.cfamily

import fastparse.*
import fastparse.NoWhitespace.*

/** The lexical rules Java's and Arduino C's grammars share: comments, whitespace, names, keywords, quoted literals and
  * plain numbers. Each language names what a name may be ([[nameStart]], [[namePart]], [[reserved]]) and keeps its own
  * operators and number spellings, which differ (Java's `>>>` and `_` in numbers, C's `u` suffix and octal).
  */
private[conversion] trait CFamilyLexer {
  /** Whether a name may start with `char`. */
  protected def nameStart(char: Char): Boolean

  /** Whether a name may go on with `char`. */
  protected def namePart(char: Char): Boolean

  /** Whether `name` is a word no name may be. */
  protected def reserved(name: String): Boolean

  def LINE_COMMENT[$: P]: P[Unit] = P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0))

  def BLOCK_COMMENT[$: P]: P[Unit] = P("/*" ~ (!"*/" ~ AnyChar).rep ~ "*/".?)

  def WS[$: P]: P[Unit] = P(CharIn(" \t\r\n\f").rep(1))

  def ID_START[$: P]: P[Unit] = P(CharPred(nameStart))

  def ID_CONTINUE[$: P]: P[Unit] = P(CharPred(namePart))

  /** A name that is no reserved word. */
  def NAME[$: P]: P[String] = P(ID_START ~ ID_CONTINUE.rep).!.filter(name => !reserved(name))

  def keyword[$: P](value: String): P[Unit] = P(value ~ !ID_CONTINUE)

  /** A literal from `quote` to the next unescaped `quote`. */
  protected def quoted[$: P](quote: String): P[Unit] = P(quote ~ (("\\" ~ AnyChar) | (!quote ~ AnyChar)).rep ~ quote)

  /** `12` or `1.5`; `017` is octal in Java and C, so a leading zero is no plain number. */
  def isPlainNumber(raw: String): Boolean = raw.matches("(0|[1-9][0-9]*)(\\.[0-9]+)?")
}
