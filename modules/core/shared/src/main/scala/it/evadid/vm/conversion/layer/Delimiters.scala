package it.evadid.vm.conversion.layer

import fastparse.*
import fastparse.NoWhitespace.*

/** The delimiters every grammar reads alike: brackets, `.`, `:`, `,`, `;`, `<`, `>` and an `=` that is no `==`. */
private[conversion] object Delimiters {
  def LPAR[ctx: P]: P[Unit] = P("(")

  def RPAR[ctx: P]: P[Unit] = P(")")

  def LSQB[ctx: P]: P[Unit] = P("[")

  def RSQB[ctx: P]: P[Unit] = P("]")

  def LBRACE[ctx: P]: P[Unit] = P("{")

  def RBRACE[ctx: P]: P[Unit] = P("}")

  def DOT[ctx: P]: P[Unit] = P(".")

  def COLON[ctx: P]: P[Unit] = P(":")

  def COMMA[ctx: P]: P[Unit] = P(",")

  def SEMI[ctx: P]: P[Unit] = P(";")

  def LESS[ctx: P]: P[Unit] = P("<")

  def GREATER[ctx: P]: P[Unit] = P(">")

  def ASSIGN[ctx: P]: P[Unit] = P("=" ~ !"=")
}
