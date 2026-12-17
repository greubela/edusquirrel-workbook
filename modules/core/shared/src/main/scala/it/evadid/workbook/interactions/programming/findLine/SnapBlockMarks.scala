package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.conversion.layer.SourceIdentity
import it.evadid.core.util.Markup.escape
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.{Attribute, Document, Element, Node, SnapElement, Text, classify}

/** Snap's command blocks numbered in document order (1-based, a block before the blocks in its slots), which is how a
  * [[ChosenStatement]] names a block, as a line names a statement of a text.
  *
  * Snap's reading records no place of a block (its blocks have none in a text), so the numbers travel as comments: each
  * command block of a copy of the document gets a last comment line naming its number ([[marked]]). Reading keeps a
  * block's comment lines right before its statement, so the read tree names each block's statement ([[numbered]]), and
  * Snap's editor shows the comment on its block, which names the block under the pointer. The marks are no side channel:
  * they are an ordinary edit of a copy, read by the one Snap reading, and never saved.
  */
object SnapBlockMarks {
  private val Prefix = "eva-find-line-block "

  /** The comment line naming block `number`. */
  def mark(number: Int): String = Prefix + number

  /** The block number a comment's text names in its last line, if it is a mark. */
  def numberIn(comment: String): Option[Int] =
    comment.linesIterator.toSeq.lastOption.map(_.trim).filter(_.startsWith(Prefix.trim)).flatMap(_.stripPrefix(Prefix.trim).trim.toIntOption)

  /** A comment's text without its mark. */
  def withoutMark(comment: String): String =
    comment.linesIterator.toSeq.filterNot(line => numberIn(line).nonEmpty).mkString("\n")

  /** `document` with each command block marked by its number, and the number of blocks. Commands are the blocks a
    * script holds except hats, which only start scripts, and script variables, which declare.
    */
  def marked(document: Document): (Document, Int) = {
    def command(element: Element) = (element.tag == "block" || element.tag == "custom-block") &&
      !element.attribute("s").exists(selector => selector.startsWith("receive") || selector == "doDeclareVariables")

    def markedComment(block: Element, number: Int): Element = {
      val existing = block.children.collectFirst { case comment: SnapElement if comment.element.tag == "comment" => comment.element }
      val text = existing.map(_.text).filter(_.nonEmpty).fold(mark(number))(_ + "\n" + mark(number))
      existing.fold(Element("comment", Vector(Attribute("w", "90"), Attribute("collapsed", "false")), Vector(Text(escape(text)))))(
        _.copy(children = Vector(Text(escape(text))), selfClosing = false))
    }

    def visit(element: Element, next: Int): (Element, Int) = {
      val (children, after) = element.children.foldLeft((Vector.empty[Node], next)) { case ((done, number), child) => child match {
        case block: SnapElement if element.tag == "script" && command(block.element) =>
          val (inner, following) = visit(block.element, number + 1)
          val withMark = inner.children.filter {
            case comment: SnapElement => comment.element.tag != "comment"
            case _ => true
          } :+ classify(markedComment(block.element, number))
          (done :+ classify(inner.copy(children = withMark, selfClosing = false)), following)
        case nested: SnapElement =>
          val (inner, following) = visit(nested.element, number)
          (done :+ classify(inner), following)
        case other => (done :+ other, number)
      }
      }
      (element.copy(children = children), after)
    }

    val (nodes, after) = document.nodes.foldLeft((Vector.empty[Node], 1)) { case ((done, number), node) => node match {
      case root: SnapElement =>
        val (inner, following) = visit(root.element, number)
        (done :+ classify(inner), following)
      case other => (done :+ other, number)
    }
    }
    (Document(nodes), after - 1)
  }

  /** For each part of `program`, read from a [[marked]] document, the number of the innermost block whose statement
    * holds it.
    */
  def numbered(program: BeExpression): Map[SourceIdentity[BeExpression], Int] = {
    def numberOf(expression: BeExpression) = expression match {
      case comment: BeSingleLineComment => numberIn(comment.commentStr.getInLanguage(English))
      case _ => None
    }

    // Each mark names the statement after it in its sequence.
    val statements: Map[SourceIdentity[BeExpression], Int] = program.subtree.collect { case sequence: BeSequence => sequence.body }
      .flatMap(body => body.zip(body.drop(1)).flatMap((before, statement) => numberOf(before).map(SourceIdentity(statement) -> _)))
      .toMap

    def visit(expression: BeExpression, around: Option[Int]): Vector[(SourceIdentity[BeExpression], Int)] = {
      val own = statements.get(SourceIdentity(expression)).orElse(around)
      own.map(SourceIdentity(expression) -> _).toVector ++ expression.children.flatMap(visit(_, own))
    }

    visit(program, None).toMap
  }
}
