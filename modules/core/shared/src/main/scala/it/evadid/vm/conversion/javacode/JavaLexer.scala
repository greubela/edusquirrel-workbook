package it.evadid.vm.conversion.javacode

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.cfamily.CFamilyLexer
import it.evadid.vm.naming.SourceNames

/** Java's lexical rules for its grammar ([[JavaGrammar]]): names by [[SourceNames]], Java's operators, literals and
  * number spellings, beside the rules it shares with Arduino C ([[CFamilyLexer]]).
  */
private[conversion] object JavaLexer extends CFamilyLexer {

  import it.evadid.vm.conversion.layer.CodeLexer.DOT

  override protected def nameStart(char: Char): Boolean = SourceNames.nameStart(char)

  override protected def namePart(char: Char): Boolean = SourceNames.namePart(char)

  override protected def reserved(name: String): Boolean = SourceNames.reservedWords(Java)(name)

  def modifier[$: P]: P[String] = P(StringIn("public", "private", "protected", "static", "final", "abstract").! ~ !ID_CONTINUE)

  def qualifiedName[$: P]: P[String] = P(NAME.rep(1, sep = DOT).map(_.mkString(".")))

  def operator[$: P](ops: String*): P[String] =
    P(StringIn(
      ">>>=", "<<=", ">>=", ">>>", "<<", ">>", "==", ">=", "<=", "!=", "&&", "||", "++", "--",
      "+=", "-=", "*=", "/=", "&=", "|=", "^=", "%=", "->",
      "=", ">", "<", "!", "~", "?", ":", "+", "-", "*", "/", "&", "|", "^", "%"
    ).!).filter(ops.contains)

  /** A string or a character literal. */
  def STRING_LITERAL[$: P]: P[String] = P(quoted("\"") | quoted("'")).!

  /** A text block, `"""` up to the next unescaped `"""`. */
  def TEXT_BLOCK[$: P]: P[String] = P(quoted("\"\"\"")).!

  /** Any Java number spelling: hexadecimal, binary, underscores, exponents and the suffixes `L`, `f` and `d`
    * included. Only plain decimals ([[isPlainNumber]]) have a shared form.
    */
  def NUMBER_LITERAL[$: P]: P[String] = P((
    "0" ~ CharIn("xX") ~ CharIn("0-9a-fA-F_").rep(1) |
      "0" ~ CharIn("bB") ~ CharIn("01_").rep(1) |
      (DIGITS ~ ("." ~ CharIn("0-9_").rep).? | "." ~ DIGITS) ~ (CharIn("eE") ~ CharIn("+\\-").? ~ DIGITS).?
    ) ~ CharIn("lLfFdD").? ~ !ID_CONTINUE).!

  private def DIGITS[$: P]: P[Unit] = P(CharIn("0-9") ~ CharIn("0-9_").rep)
}
