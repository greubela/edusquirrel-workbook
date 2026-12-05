package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.writing.WritingPattern

/** What Snap cannot hold as the shared tree has it, changed and reported before [[SnapWriter]] writes. */
private[conversion] object SnapWritingPatterns {
  /** Snap scripts have no comment statements: the program's comments are removed. */
  object CommentsDropped extends WritingPattern {
    override val id = "snap-comments-dropped"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Snap scripts have no comment statements: comments are not converted.",
      "Snap-Skripte haben keine Kommentaranweisungen: Kommentare werden nicht übernommen.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val comments = expression.subtree.collect { case comment: BeSingleLineComment => comment }.toVector
      def removed(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
        case sequence: BeSequence if sequence.body.exists(_.isInstanceOf[BeSingleLineComment]) =>
          removed(sequence.copy(body = sequence.body.filterNot(_.isInstanceOf[BeSingleLineComment])))
      }
      WritingPattern.Rewritten(if comments.isEmpty then expression else removed(expression), comments.map { comment =>
        val text = comment.commentStr.getInLanguage(humanLanguage).trim
        val shown = if text.length > 40 then text.take(39) + "…" else text
        PipelineMessage(s"Snap scripts have no comment statements: the comment \"$shown\" is not converted.",
          s"Snap-Skripte haben keine Kommentaranweisungen: Der Kommentar „$shown“ wird nicht übernommen.")
      })
    }
  }

  /** Snap's patterns in the order the writer applies them. */
  val all: Vector[WritingPattern] = Vector(CommentsDropped)
}
