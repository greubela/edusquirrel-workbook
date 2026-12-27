package it.evadid.workbook.interactions.programming.feedbackdemo.rules

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}

/** The static rules' findings as the demo shows them: one hint per rule, each place of a code smell together. */
object RuleFindings {
  /** The findings by rule, in the order of each rule's first: all places of one code smell together, every other
    * diagnostic alone.
    */
  def perRule(found: Seq[Diagnostic]): Seq[Seq[Diagnostic]] =
    found.zipWithIndex.groupBy { case (diagnostic, index) =>
      diagnostic.kind match {
        case smell: DiagnosticKind.CodeSmell => Left(smell)
        case _ => Right(index)
      }
    }.values.toSeq.sortBy(_.head._2).map(_.map(_._1))

  /** One rule's findings in words, by `message`: their distinct messages, then the lines they are at, if any. */
  def describe(findings: Seq[Diagnostic], message: MessageText => String): String = {
    val said = findings.map(found => message(found.message)).distinct.mkString(" ")
    findings.flatMap(_.location.map(_.span.startLine)).distinct match {
      case Seq() => said
      case Seq(line) => s"$said (${message(Messages("FeedbackLine", Messages.number(line)))})"
      case lines => s"$said (${message(Messages("FeedbackLines", Messages.code(lines.mkString(", "))))})"
    }
  }
}
