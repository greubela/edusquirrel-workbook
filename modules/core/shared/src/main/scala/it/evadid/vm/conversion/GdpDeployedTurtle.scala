package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.cfamily.CFamilyTokens
import it.evadid.vm.conversion.layer.{SourceText, SourceToken, TokenKind}
import it.evadid.vm.conversion.pythoncode.PythonTokens
import it.evadid.vm.execution.turtle.{TurtleOperation, TurtleOperations}

/** The turtle calls of an answer written by the version deployed for the GdP course
  * ([[it.evadid.vm.state.ProgrammingState.LegacyProgrammingState]]) as programs write them now. That version read a turtle
  * command without an import (Python's `forward(10)`) or its class (Java's `forward(10)`), in any notation and by a few
  * names no library has ([[withdrawn]]). It works on the tokens, so that an answer left unfinished is read alike.
  */
private[conversion] object GdpDeployedTurtle {
  /** The names of operations no library has now, as [[key]]s. */
  private val withdrawn: Map[String, String] =
    Map("turn" -> "right", "gotoxy" -> "goto", "setxposition" -> "setx", "setyposition" -> "sety", "clearscreen" -> "clear")

  /** A name in any notation: `turn_left`, `turnLeft` and `turnleft` are one. */
  private def key(name: String): String = name.toLowerCase.filterNot(_ == '_')

  private val operations: Map[String, TurtleOperation] = {
    val named = TurtleOperations.operations.flatMap(operation => operation.writtenNames.map(key(_) -> operation)).toMap
    named ++ withdrawn.flatMap((old, name) => named.get(name).map(old -> _))
  }

  /** Whether the word before a name and its parenthesis declares it in Python: `def forward(`. */
  private val declaresInPython: Set[String] = Set("def", "class")

  /** Whether the word before a name and its parenthesis declares it in Java, its type or modifier does: `void forward(`. */
  private val declaresInJava: String => Boolean = word => !Set("return", "else", "do")(word)

  /** `text` in `language` with each turtle call by its full name (`turtle.forward`, `Turtle.forward`) and the import it
    * needs. A name the language still has keeps its spelling; names the program declares are its own. Other names of that
    * version (`println` alone) stay as they are, as the course's programs only draw.
    */
  def current(text: String, language: ProgrammingLanguage): String = language match {
    case Python =>
      val (rewritten, called) = calls(text, PythonTokens.scan(text), "turtle", _.pythonNames, declaresInPython)
      if called then s"import turtle\n$rewritten" else rewritten
    case Java => calls(text, CFamilyTokens.scan(text)._1, "Turtle", _.javaNames, declaresInJava)._1
    case _ => text
  }

  /** `text` with its turtle calls named in full after `owner`, and whether one stands there without `owner` being imported.
    * A name is the program's own where a word on its line before it `declares` it.
    */
  private def calls(text: String, tokens: Vector[SourceToken], owner: String, names: TurtleOperation => Seq[String], declares: String => Boolean): (String, Boolean) = {
    def word(index: Int): Option[String] = tokens.lift(index).map(_.text(text))

    val called = tokens.indices.filter(index => tokens(index).kind == TokenKind.Word && word(index + 1).contains("("))
    val declared = called.filter(index => tokens.lift(index - 1).exists(before =>
      before.kind == TokenKind.Word && declares(before.text(text)) && !text.substring(before.end, tokens(index).start).contains('\n'))).flatMap(word).toSet
    // `from turtle import *`: its names stand alone.
    val namesImported = tokens.indices.exists(index => word(index).contains("from") && word(index + 1).contains(owner))
    // Each call with the index its name starts at: the owner's, or its own.
    val found = called.flatMap { index =>
      val start = if !word(index - 1).contains(".") then Option.when(word(index).forall(!declared(_)))(index)
      else Option.when(word(index - 2).contains(owner) && !word(index - 3).contains("."))(index - 2)
      start.flatMap(from => word(index).flatMap(name => operations.get(key(name)).map { operation =>
        val current = if names(operation).contains(name) then name else names(operation).head
        (tokens(from).start, tokens(index).end, if from == index && namesImported then current else s"$owner.$current")
      }))
    }
    val imported = tokens.indices.exists(index => word(index).contains(owner) && word(index - 1).contains("import"))
    (SourceText.replaced(text, found), found.nonEmpty && !imported && !namesImported)
  }
}
