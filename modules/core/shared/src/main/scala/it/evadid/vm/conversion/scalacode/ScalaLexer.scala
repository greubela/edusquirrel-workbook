package it.evadid.vm.conversion.scalacode

import fastparse.*
import fastparse.NoWhitespace.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Scala}
import it.evadid.vm.conversion.cfamily.CFamilyLexer

/** Scala's lexical rules for its grammar ([[ScalaGrammar]]), beside those it shares with Java ([[CFamilyLexer]]): any run of
  * operator characters is an operator, comments nest, and a name may stand in backticks.
  */
private[scalacode] object ScalaLexer extends CFamilyLexer {
  override protected val language: ProgrammingLanguage = Scala

  /** The operators with a meaning of their own in the grammar. */
  private val punctuation = Set("=", "=>", "<-", ":", "@", "#", "?=>", "<:", ">:")

  private val comparisons = Set("==", "!=", "<=", ">=", "===", "!==")

  def NESTED_COMMENT[$: P]: P[Unit] = P("/*" ~ (NESTED_COMMENT | !"*/" ~ AnyChar).rep ~ "*/".?)

  def STRING_LITERAL[$: P]: P[String] = P(quoted("\"")).!

  /** A name that is no reserved word, or any in backticks, without them. */
  def name[$: P]: P[String] = P(NAME.filter(_ != "_") | "`" ~ CharsWhile(!"`\r\n".contains(_)).! ~ "`")

  /** A run of operator characters up to a comment. */
  private def run[$: P]: P[String] = P((!"//" ~ !"/*" ~ CharPred(ScalaTokens.isOperatorPart)).rep(1)).!

  def symbol[$: P](value: String): P[Unit] = P(run.filter(_ == value)).map(_ => ())

  /** An operator between two values. */
  def infixOperator[$: P]: P[String] = P(run.filter(text => !punctuation(text) && !assigns(text)))

  /** `=` as an empty text, or the operator of `op=`. */
  def assignmentOperator[$: P]: P[String] = P(run.filter(text => text == "=" || assigns(text))).map(_.dropRight(1))

  private def assigns(operator: String): Boolean =
    operator.length > 1 && operator.endsWith("=") && !operator.startsWith("=") && !comparisons(operator)

  def prefixOperator[$: P]: P[String] = P(run.filter(Set("-", "+", "!", "~")))

  /** How tightly Scala binds an infix operator, by its first character; a method's name binds loosest. */
  def precedence(operator: String): Int = operator.head match {
    case '|' => 1
    case '^' => 2
    case '&' => 3
    case '=' | '!' => 4
    case '<' | '>' => 5
    case ':' => 6
    case '+' | '-' => 7
    case '*' | '/' | '%' => 8
    case char if ScalaTokens.isOperatorPart(char) => 9
    case _ => 0
  }
}
