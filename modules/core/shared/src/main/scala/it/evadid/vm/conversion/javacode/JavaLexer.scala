package it.evadid.vm.conversion.javacode

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.naming.SourceNames

private[conversion] object JavaLexer {

  import it.evadid.vm.conversion.layer.CodeLexer.DOT

  def LINE_COMMENT[$: P]: P[Unit] = P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0))

  def BLOCK_COMMENT[$: P]: P[Unit] = P("/*" ~ (!"*/" ~ AnyChar).rep ~ "*/".?)

  def WS[$: P]: P[Unit] = P(CharIn(" \t\r\n\f").rep(1))

  def ID_START[$: P]: P[Unit] = P(CharPred(SourceNames.nameStart))

  def ID_CONTINUE[$: P]: P[Unit] = P(CharPred(SourceNames.namePart))

  /** A name ([[SourceNames.nameStart]]) that is not one of Java's reserved words. */
  def NAME[$: P]: P[String] = P(ID_START ~ ID_CONTINUE.rep).!.filter(name => !SourceNames.reservedWords(Java)(name))

  def keyword[$: P](value: String): P[Unit] = P(value ~ !ID_CONTINUE)

  def modifier[$: P]: P[String] = P(StringIn("public", "private", "protected", "static", "final", "abstract").! ~ !ID_CONTINUE)

  def qualifiedName[$: P]: P[String] = P(NAME.rep(1, sep = DOT).map(_.mkString(".")))

  def operator[$: P](ops: String*): P[String] =
    P(StringIn(
      ">>>=", "<<=", ">>=", ">>>", "<<", ">>", "==", ">=", "<=", "!=", "&&", "||", "++", "--",
      "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%=", "->",
      "=", ">", "<", "!", "~", "?", ":", "+", "-", "*", "/", "&", "|", "^", "%"
    ).!).filter(ops.contains)

  def STRING_LITERAL[$: P]: P[String] = P(("\"" ~ (("\\" ~ AnyChar) | (!"\"" ~ AnyChar)).rep ~ "\"") | ("'" ~ (("\\" ~ AnyChar) | (!"'" ~ AnyChar)).rep ~ "'")).!

  /** A text block, `"""` up to the next unescaped `"""`. */
  def TEXT_BLOCK[$: P]: P[String] = P("\"\"\"" ~ (("\\" ~ AnyChar) | (!"\"\"\"" ~ AnyChar)).rep ~ "\"\"\"").!

  /** Any Java number spelling: hexadecimal, binary, underscores, exponents and the suffixes `L`, `f` and `d`
    * included. Only plain decimals ([[isPlainNumber]]) have a shared form.
    */
  def NUMBER_LITERAL[$: P]: P[String] = P((
    "0" ~ CharIn("xX") ~ CharIn("0-9a-fA-F_").rep(1) |
      "0" ~ CharIn("bB") ~ CharIn("01_").rep(1) |
      (DIGITS ~ ("." ~ CharIn("0-9_").rep).? | "." ~ DIGITS) ~ (CharIn("eE") ~ CharIn("+\\-").? ~ DIGITS).?
    ) ~ CharIn("lLfFdD").? ~ !ID_CONTINUE).!

  private def DIGITS[$: P]: P[Unit] = P(CharIn("0-9") ~ CharIn("0-9_").rep)

  /** `12` or `1.5`; `017` is octal in Java, so a leading zero is no plain number. */
  def isPlainNumber(raw: String): Boolean = raw.matches("(0|[1-9][0-9]*)(\\.[0-9]+)?")
}
