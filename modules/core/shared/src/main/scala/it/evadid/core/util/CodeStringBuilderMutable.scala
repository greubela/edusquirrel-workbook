package it.evadid.core.util

import scala.annotation.tailrec

case class CodeStringBuilderMutable(initStr: String = "") {

  private var curIntLevel = 0
  private val curString = new StringBuilder(initStr)

  def appendInLine(str: String): CodeStringBuilderMutable = {
    curString.append(str)
    this
  }

  def appendParameters(pars: List[String]): CodeStringBuilderMutable = {
    curString.append(pars.mkString("(", ",", ")"))
    this
  }

  @tailrec
  final def appendAllAsLines(multipleLineStrings: Seq[String]): CodeStringBuilderMutable = {
    if (multipleLineStrings.isEmpty) this
    else if (multipleLineStrings.size == 1) appendAsLines(multipleLineStrings.head)
    else this.appendAsLines(multipleLineStrings.head).appendAllAsLines(multipleLineStrings.tail)
  }

  /** Appends each line at the current level; a line that continues a multi-line string literal (`"""` or `\'\'\'`)
    * keeps its text, since indenting it would change the string's value.
    */
  def appendAsLines(multipleLineString: String) = {
    val lines = multipleLineString.split("\n").toIndexedSeq
    val continued = CodeStringBuilderMutable.continuesLiteral(lines)
    changeForEach(lines.indices, (sb, index) =>
      if continued(index) then sb.appendNextLineAsIs(lines(index)) else sb.appendNextLine(lines(index)))
  }

  def appendNextLine(str: String): CodeStringBuilderMutable = {
    if (curString.nonEmpty) {
      curString.append("\n")
    }
    curString.append("    " * curIntLevel)
    curString.append(str)
    this
  }

  private def appendNextLineAsIs(str: String): CodeStringBuilderMutable = {
    if (curString.nonEmpty) curString.append("\n")
    curString.append(str)
    this
  }

  def changeIntLevel(addLevel: Int): CodeStringBuilderMutable = {
    curIntLevel = curIntLevel + addLevel
    this
  }

  override def toString: String = curString.toString

  def setIntLevel(newLevel: Int): CodeStringBuilderMutable = {
    curIntLevel = newLevel
    this
  }

  def changeForEach[O](seq: Seq[O], func: (CodeStringBuilderMutable, O) => CodeStringBuilderMutable): CodeStringBuilderMutable = {
    var res = this
    seq.foreach(elem => res = func(res, elem))
    res
  }

}

object CodeStringBuilderMutable {
  /** For each line, whether it starts inside a string literal opened on an earlier line: a triple-quoted one, or one
    * whose line ends with an escaping backslash. Other literals end with their line; `#` and `//` start comments
    * outside literals.
    */
  def continuesLiteral(lines: Seq[String]): Seq[Boolean] =
    lines.scanLeft(Option.empty[String])((open, line) => openAfter(line, 0, open)).init.map(_.nonEmpty)

  /** The multi-line delimiter still open after `line`, read from `index` with `open` open before. */
  @tailrec
  private def openAfter(line: String, index: Int, open: Option[String]): Option[String] =
    if index >= line.length then open.filter(_.length == 3)
    else open match {
      case Some(delimiter) =>
        // A backslash at the line's end escapes the line break: any literal continues on the next line.
        if line.charAt(index) == '\\' then if index + 1 >= line.length then open else openAfter(line, index + 2, open)
        else if line.startsWith(delimiter, index) then openAfter(line, index + delimiter.length, None)
        else openAfter(line, index + 1, open)
      case None =>
        line.charAt(index) match {
          case '#' => None
          case '/' if line.startsWith("//", index) => None
          case quote @ ('"' | '\'') =>
            val delimiter = if line.startsWith(quote.toString * 3, index) then quote.toString * 3 else quote.toString
            openAfter(line, index + delimiter.length, Some(delimiter))
          case _ => openAfter(line, index + 1, None)
        }
    }
}
