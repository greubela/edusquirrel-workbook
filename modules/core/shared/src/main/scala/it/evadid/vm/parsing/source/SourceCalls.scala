package it.evadid.vm.parsing.source

import it.evadid.vm.parsing.source.SourceTokens.*
import it.evadid.vm.pipeline.ControllerPipelines

/** The calls written in Java or Python text, read from its tokens: unfinished or uncompilable source still
  * yields the calls it contains. A call is a dotted name directly followed by `(…)`, e.g. `System.out.println(x)`.
  */
object SourceCalls {
  /** A call of the written `path` (`Seq("System", "out", "println")`) with `arity` arguments. */
  final case class Call(path: Seq[String], arity: Int)

  def of(source: String, python: Boolean): Seq[Call] =
    (if python then ControllerPipelines.pythonTokens(source) else ControllerPipelines.javaTokens(source)).toOption.fold(Seq.empty[Call])(read => callsIn(read.tokens))

  /** The modules a Python text imports (`import turtle`, `from math import sqrt`). */
  def pythonImports(source: String): Seq[String] =
    source.linesIterator.flatMap(line => importLine.findPrefixMatchOf(line))
      .map(found => Option(found.group(1)).getOrElse(found.group(2))).toSeq.distinct

  // Read per line: Scala.js regular expressions have no multiline flag.
  private val importLine = """[ \t]*(?:import[ \t]+([A-Za-z_][\w.]*)|from[ \t]+([A-Za-z_][\w.]*)[ \t]+import\b)""".r

  private def callsIn(tokens: Seq[Token]): Seq[Call] = {
    val code = significant(tokens).filter {
      case Opaque(_, _, true, _) => false
      case _ => true
    }.toVector
    val here = code.indices.collect { case index @ (_ : Int) if isCall(code, index) => Call(pathEndingAt(code, index - 1), arity(code(index))) }
    here ++ code.collect { case group: Group => callsIn(group.children) }.flatten
  }

  private def isCall(code: Vector[Token], index: Int): Boolean = code(index) match {
    case group: Group => group.open == '(' && code.lift(index - 1).exists(_.isInstanceOf[Word])
    case _ => false
  }

  /** The dotted name whose last word is at `last`. */
  private def pathEndingAt(code: Vector[Token], last: Int): Seq[String] = {
    @scala.annotation.tailrec
    def collect(index: Int, path: List[String]): List[String] = code(index) match {
      case Word(_, _, word) if index >= 2 && (code(index - 1) match { case Symbol(_, _, ".") => true; case _ => false }) &&
          code(index - 2).isInstanceOf[Word] => collect(index - 2, word :: path)
      case Word(_, _, word) => word :: path
      case _ => path
    }
    collect(last, Nil)
  }

  private def arity(group: Token): Int = group match {
    case Group(_, _, _, children, _) =>
      val code = significant(children).filter { case Opaque(_, _, true, _) => false; case _ => true }
      if code.isEmpty then 0 else code.count { case Symbol(_, _, ",") => true; case _ => false } + 1
    case _ => 0
  }
}
