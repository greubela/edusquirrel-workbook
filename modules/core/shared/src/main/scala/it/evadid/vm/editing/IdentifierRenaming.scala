package it.evadid.vm.editing

import scala.annotation.tailrec

/** Renames an identifier in source text: every whole-word occurrence outside string literals and comments.
  * Java and Python class editors use it to rename a class together with its uses and constructors.
  */
object IdentifierRenaming {

  /** The comment syntax of a language: its line comment marker and whether it has `/* … */` block comments. */
  final case class Syntax(lineComment: String, blockComments: Boolean)

  val python: Syntax = Syntax("#", blockComments = false)
  val java: Syntax = Syntax("//", blockComments = true)

  private def identifierPart(char: Char) = char.isLetterOrDigit || char == '_' || char == '$'

  def renamed(code: String, from: String, to: String, syntax: Syntax): String = {
    def endOf(found: Int, length: Int): Int = if found < 0 then code.length else found + length

    /** Where the string literal starting at `start` with `quote` ends, after its closing quote. */
    @tailrec def literalEnd(position: Int, quote: String): Int =
      if position >= code.length then code.length
      else if code.startsWith(quote, position) then position + quote.length
      else literalEnd(position + (if code.charAt(position) == '\\' then 2 else 1), quote)

    @tailrec def identifierEnd(position: Int): Int =
      if position < code.length && identifierPart(code.charAt(position)) then identifierEnd(position + 1) else position

    @tailrec def scan(index: Int, done: Vector[String]): Vector[String] =
      if index >= code.length then done
      else {
        val char = code.charAt(index)
        val end =
          if code.startsWith(syntax.lineComment, index) then endOf(code.indexOf('\n', index), 0)
          else if syntax.blockComments && code.startsWith("/*", index) then endOf(code.indexOf("*/", index + 2), 2)
          else if char == '"' || char == '\'' then {
            val quote = if code.startsWith(s"$char$char$char", index) then s"$char$char$char" else char.toString
            literalEnd(index + quote.length, quote)
          } else if identifierPart(char) then identifierEnd(index)
          else index + 1
        val part = code.substring(index, end)
        scan(end, done :+ (if identifierPart(char) && part == from then to else part))
      }

    scan(0, Vector.empty).mkString
  }
}
