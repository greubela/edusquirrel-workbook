package it.evadid.vm.conversion.arduinocode

import fastparse.*
import fastparse.NoWhitespace.*

/** Arduino C's lexical rules for its grammar ([[ArduinoGrammar]]). */
private[conversion] object ArduinoLexer {
  def LINE_COMMENT[$: P]: P[Unit] = P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0))

  def BLOCK_COMMENT[$: P]: P[Unit] = P("/*" ~ (!"*/" ~ AnyChar).rep ~ "*/".?)

  def WS[$: P]: P[Unit] = P(CharIn(" \t\r\n\f").rep(1))

  def ID_START[$: P]: P[Unit] = P(CharPred(c => c.isLetter || c == '_'))

  def ID_CONTINUE[$: P]: P[Unit] = P(CharPred(c => c.isLetterOrDigit || c == '_'))

  /** The words no name may be. `String`, `HIGH` and the Arduino functions are names of the library, not keywords. */
  val keywords: Set[String] = Set(
    "auto", "bool", "boolean", "break", "byte", "case", "char", "const", "continue", "default", "do", "double", "else", "enum", "extern",
    "false", "float", "for", "goto", "if", "inline", "int", "long", "nullptr", "NULL", "register", "return", "short", "signed", "sizeof",
    "static", "struct", "switch", "true", "typedef", "union", "unsigned", "void", "volatile", "while"
  )

  def NAME[$: P]: P[String] = P(ID_START ~ ID_CONTINUE.rep).!.filter(!keywords(_))

  def keyword[$: P](value: String): P[Unit] = P(value ~ !ID_CONTINUE)

  def operator[$: P](ops: String*): P[String] =
    P(StringIn(
      "<<=", ">>=", "<<", ">>", "==", ">=", "<=", "!=", "&&", "||", "++", "--",
      "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%=", "->",
      "=", ">", "<", "!", "~", "?", ":", "+", "-", "*", "/", "&", "|", "^", "%"
    ).!).filter(ops.contains)

  def STRING_LITERAL[$: P]: P[String] = P("\"" ~ (("\\" ~ AnyChar) | (!"\"" ~ AnyChar)).rep ~ "\"").!

  def CHAR_LITERAL[$: P]: P[String] = P("'" ~ (("\\" ~ AnyChar) | (!"'" ~ AnyChar)).rep ~ "'").!

  /** Any C number spelling: hexadecimal, binary, octal, exponents and the suffixes `u`, `l`, `f`. Only plain decimals
    * ([[isPlainNumber]]) have a shared form.
    */
  def NUMBER_LITERAL[$: P]: P[String] = P((
    "0" ~ CharIn("xX") ~ CharIn("0-9a-fA-F").rep(1) |
      "0" ~ CharIn("bB") ~ CharIn("01").rep(1) |
      (DIGITS ~ ("." ~ CharIn("0-9").rep).? | "." ~ DIGITS) ~ (CharIn("eE") ~ CharIn("+\\-").? ~ DIGITS).?
    ) ~ CharIn("uUlLfF").rep ~ !ID_CONTINUE).!

  private def DIGITS[$: P]: P[Unit] = P(CharIn("0-9").rep(1))

  /** `12` or `1.5`; `017` is octal in C, so a leading zero is no plain number. */
  def isPlainNumber(raw: String): Boolean = raw.matches("(0|[1-9][0-9]*)(\\.[0-9]+)?")
}
