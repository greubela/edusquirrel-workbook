package it.evadid.vm.parsing.source

import it.evadid.vm.pipeline.javacode.JavaComment
import it.evadid.vm.pipeline.layer.Phase.Parsed
import it.evadid.vm.pipeline.parsed.ParsedAstElement
import it.evadid.vm.pipeline.pythoncode.PythonComment

/** What a syntax tree tells about the text between and around its nodes, for Java and Python alike. */
private[source] object SyntaxTrivia {
  /** Whether `[start, end)` of the text `root` reads holds only whitespace and comments besides the disjoint `spans`
    * within it: no node other than a comment starts or ends there. Every character the grammar reads or cannot read
    * belongs to a node, so what no node covers is trivia.
    */
  def onlyTriviaAround(root: ParsedAstElement, start: Int, end: Int, spans: Seq[SourceSpan]): Boolean = {
    val pieces = (start +: spans.sortBy(_.start).flatMap(span => Seq(span.start, span.end)) :+ end).grouped(2)
      .collect { case Seq(from, to) if from < to => (from, to) }.toVector
    !root.subtree.drop(1).exists {
      case _: JavaComment[?] | _: PythonComment[?] => false
      case node: ParsedAstElement => pieces.exists((from, to) =>
        from <= node.span.start && node.span.start < to || from < node.span.end && node.span.end <= to)
      case _ => false
    }
  }

  /** Whether a text closes its brackets, strings and comments: what the grammar reads is closed, so this holds when the
    * text it cannot read (`unreadable`, in source order) closes them.
    */
  def balanced(source: String, unreadable: Seq[ParsedAstElement], python: Boolean): Boolean =
    {
      val text = unreadable.map(_.span.text(source)).mkString("\n")
      val tokens = if python then it.evadid.vm.pipeline.ControllerPipelines.pythonTokens(text) else it.evadid.vm.pipeline.ControllerPipelines.javaTokens(text)
      tokens.toOption.forall(read => SourceTokens.balanced(read.tokens))
    }
}
