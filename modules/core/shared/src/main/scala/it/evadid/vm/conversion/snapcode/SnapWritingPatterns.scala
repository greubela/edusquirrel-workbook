package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.writing.WritingPattern

/** What Snap cannot hold as the shared tree has it, changed and reported before [[SnapWriter]] writes. */
private[conversion] object SnapWritingPatterns {
  /** Snap shows a comment on a block ([[it.evadid.vm.conversion.snapexpression.SnapExpressionSupport.holdsComments]]):
    * comments with none after them in their sequence (at its end, before uncalled code or the entry function's call)
    * are removed.
    */
  object CommentsWithoutBlock extends WritingPattern {
    override val id = "snap-comments-without-block"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Snap shows a comment on the block after it: comments without one are not converted.",
      "Snap zeigt einen Kommentar am Block nach ihm: Kommentare ohne einen solchen werden nicht übernommen.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val entryCall = expression match {
        case start: BeStartProgram if EntryFunction.of(start).nonEmpty => start.startSequence.flatMap(_.body.lastOption)
        case _ => None
      }
      val declaredInPlace = SnapExpressionSupport.declaredInPlace(expression)
      def holds(statement: BeExpression) = SnapExpressionSupport.holdsComments(statement, declaredInPlace) && !entryCall.exists(_ eq statement)
      /** The comments of `body` with no statement holding them after them. */
      def orphaned(body: Seq[BeExpression]): Seq[BeSingleLineComment] =
        body.foldRight((List.empty[BeSingleLineComment], false)) {
          case (comment: BeSingleLineComment, (found, held)) => (if held then found else comment :: found, held)
          case (statement, (found, _)) => (found, holds(statement))
        }._1
      val comments = expression.subtree.collect { case sequence: BeSequence => orphaned(sequence.body) }.flatten.toVector
      def removed(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
        case sequence: BeSequence if orphaned(sequence.body).nonEmpty =>
          val dropped = orphaned(sequence.body)
          removed(sequence.copy(body = sequence.body.filterNot(statement => dropped.exists(_ eq statement))))
      }
      WritingPattern.Rewritten(if comments.isEmpty then expression else removed(expression), comments.map { comment =>
        val text = comment.commentStr.getInLanguage(humanLanguage).trim
        val shown = if text.length > 40 then text.take(39) + "…" else text
        PipelineMessage(s"Snap shows a comment on the block after it: the comment \"$shown\" has none and is not converted.",
          s"Snap zeigt einen Kommentar am Block nach ihm: Der Kommentar „$shown“ hat keinen und wird nicht übernommen.")
      })
    }
  }

  /** Snap's patterns in the order the writer applies them. */
  val all: Vector[WritingPattern] = Vector(CommentsWithoutBlock)
}
