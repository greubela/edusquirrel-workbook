package it.evadid.vm.parsing.java.clean

import fastparse.*
import fastparse.NoWhitespace.*

object JavaLexer {
  import it.evadid.vm.parsing.generic.CodeLexer.{
    LPAR, RPAR, LSQB, RSQB, LBRACE, RBRACE, DOT, COMMA, SEMI, LESS, GREATER, ASSIGN
  }

  def LINE_COMMENT[$: P]: P[Unit] = P("//" ~ CharsWhile(ch => ch != '\n' && ch != '\r', 0))
  def BLOCK_COMMENT[$: P]: P[Unit] = P("/*" ~ (!"*/" ~ AnyChar).rep ~ "*/".?)
  def WS[$: P]: P[Unit] = P(CharIn(" \t\r\n\f").rep(1))

  def ID_START[$: P]: P[Unit] = P(CharPred(c => c.isLetter || c == '_' || c == '$'))
  def ID_CONTINUE[$: P]: P[Unit] = P(CharPred(c => c.isLetterOrDigit || c == '_' || c == '$'))
  private def KEYWORD[$: P]: P[Unit] = P(StringIn(
    "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "continue", "default", "do", "double",
    "else", "enum", "extends", "final", "finally", "float", "for", "if", "implements", "import", "instanceof", "int", "interface",
    "long", "native", "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch",
    "synchronized", "this", "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null"
  ) ~ !ID_CONTINUE)
  def NAME[$: P]: P[String] = P(!KEYWORD ~ ID_START ~ ID_CONTINUE.rep).!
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

  /** Any Java number spelling: hexadecimal, binary, octal, underscores, exponents and the suffixes `L`, `f` and `d`
    * included ([[number]]).
    */
  def NUMBER_LITERAL[$: P]: P[String] = P((
    "0" ~ CharIn("xX") ~ CharIn("0-9a-fA-F_").rep(1) |
      "0" ~ CharIn("bB") ~ CharIn("01_").rep(1) |
      (DIGITS ~ ("." ~ CharIn("0-9_").rep).? | "." ~ DIGITS) ~ (CharIn("eE") ~ CharIn("+\\-").? ~ DIGITS).?
  ) ~ CharIn("lLfFdD").? ~ !ID_CONTINUE).!

  private def DIGITS[$: P]: P[Unit] = P(CharIn("0-9") ~ CharIn("0-9_").rep)

  /** A number literal in canonical form ([[it.evadid.vm.conversion.parsed.SourceLiterals.number]]) and whether it is
    * a decimal number (`double`): `0x1F` is `31`, `017` (octal) `15`, `10L` `10`, `2f` `2.0`.
    */
  def number(raw: String): Option[(String, Boolean)] = {
    val plain = raw.replace("_", "")
    val decimal = !plain.toLowerCase.startsWith("0x") && (plain.exists(c => ".eE".contains(c)) || plain.exists(c => "fFdD".contains(c)))
    val canonical = if !decimal && plain.matches("0[0-7]+[lL]?") then Some(BigInt(plain.stripSuffix("L").stripSuffix("l"), 8).toString)
      else if !decimal && plain.matches("0[0-9]+[lL]?") then None
      else it.evadid.vm.conversion.parsed.SourceLiterals.number(plain)
    canonical.map(value => (if decimal && !value.exists(c => ".eE".contains(c)) then value + ".0" else value) -> decimal)
  }
}
