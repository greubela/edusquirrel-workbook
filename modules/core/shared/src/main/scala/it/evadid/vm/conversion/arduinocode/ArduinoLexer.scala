package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.cfamily.CFamilyLexer
import fastparse.*
import fastparse.NoWhitespace.*

/** Arduino C's lexical rules for its grammar ([[ArduinoGrammar]]): C's names, keywords, operators, literals and number
  * spellings, beside the rules it shares with Java ([[CFamilyLexer]]).
  */
private[conversion] object ArduinoLexer extends CFamilyLexer {
  override protected def nameStart(char: Char): Boolean = char.isLetter || char == '_'

  override protected def namePart(char: Char): Boolean = char.isLetterOrDigit || char == '_'

  /** The words no name may be. `String`, `HIGH` and the Arduino functions are names of the library, not keywords. */
  val keywords: Set[String] = Set(
    "auto", "bool", "boolean", "break", "byte", "case", "char", "const", "continue", "default", "do", "double", "else", "enum", "extern",
    "false", "float", "for", "goto", "if", "inline", "int", "long", "nullptr", "NULL", "register", "return", "short", "signed", "sizeof",
    "static", "struct", "switch", "true", "typedef", "union", "unsigned", "void", "volatile", "while"
  )

  override protected def reserved(name: String): Boolean = keywords(name)

  def operator[$: P](ops: String*): P[String] =
    P(StringIn(
      "<<=", ">>=", "<<", ">>", "==", ">=", "<=", "!=", "&&", "||", "++", "--",
      "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%=", "->",
      "=", ">", "<", "!", "~", "?", ":", "+", "-", "*", "/", "&", "|", "^", "%"
    ).!).filter(ops.contains)

  def STRING_LITERAL[$: P]: P[String] = P(quoted("\"")).!

  def CHAR_LITERAL[$: P]: P[String] = P(quoted("'")).!

  /** Any C number spelling: hexadecimal, binary, octal, exponents and the suffixes `u`, `l`, `f`. Only plain decimals
    * ([[isPlainNumber]]) have a shared form.
    */
  def NUMBER_LITERAL[$: P]: P[String] = P((
    "0" ~ CharIn("xX") ~ CharIn("0-9a-fA-F").rep(1) |
      "0" ~ CharIn("bB") ~ CharIn("01").rep(1) |
      (DIGITS ~ ("." ~ CharIn("0-9").rep).? | "." ~ DIGITS) ~ (CharIn("eE") ~ CharIn("+\\-").? ~ DIGITS).?
    ) ~ CharIn("uUlLfF").rep ~ !ID_CONTINUE).!

  private def DIGITS[$: P]: P[Unit] = P(CharIn("0-9").rep(1))
}
