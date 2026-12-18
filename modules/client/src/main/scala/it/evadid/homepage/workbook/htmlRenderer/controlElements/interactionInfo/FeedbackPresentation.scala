package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}

/** Labels, tones and icons belong to the browser; status decisions belong to reporters. */
private[interactionInfo] object FeedbackPresentation {
  /** Replaces `{name}` placeholders of a translated template, e.g. the list of a generated sort test. */
  def fill(template: String, arguments: Map[String, String]): String =
    arguments.foldLeft(template) { case (text, (name, value)) => text.replace(s"{$name}", value) }

  /** A feedback icon, sized and animated by `feedback-icon` (the pending one turns). */
  def createFeedbackIcon(icon: UiIcon): HtmlElement =
    icon.element.amend(cls := s"feedback-icon feedback-icon--${icon.file.stripPrefix("feedback-")}")

  /** Visual tone shared by status chips, result rows and the CSS modifier `feedback-status--<tone>`. */
  enum Tone(val css: String, val icon: UiIcon, val label: LanguageMapContentId) {
    case Correct extends Tone("correct", UiIcon.FeedbackPassed, WorkbookLabel.GradingStatus("Correct"))
    case Partial extends Tone("partial", UiIcon.FeedbackPartial, WorkbookLabel.GradingStatus("PartiallyCorrect"))
    case Incorrect extends Tone("incorrect", UiIcon.FeedbackFailed, WorkbookLabel.GradingStatus("Incorrect"))
    case Pending extends Tone("pending", UiIcon.FeedbackPending, WorkbookLabel.GradingStatus("Pending"))
    case Error extends Tone("error", UiIcon.FeedbackError, WorkbookLabel.GradingStatus("ExecutionError"))
    case Neutral extends Tone("neutral", UiIcon.FeedbackNotRun, WorkbookLabel.GradingStatus("NotRequested"))
  }

  extension (group: GradingSummary.Group) {
    def tone: Tone = group match {
      case GradingSummary.Group.Correct => Tone.Correct
      case GradingSummary.Group.Incorrect => Tone.Incorrect
      case GradingSummary.Group.Pending => Tone.Pending
      case GradingSummary.Group.Error => Tone.Error
      case GradingSummary.Group.NotRequested => Tone.Neutral
    }
  }

  extension (entry: GradingSummary.Entry) {
    private def partial: Boolean = entry.result.exists(_.gradingStatus == GradingStatus.PartiallyCorrect)
    /** Partial results stay in the incorrect group but keep their own label and icon. */
    def tone: Tone = if partial then Tone.Partial else entry.group.tone
    /** Student-facing status word of one result row. */
    def statusLabel: LanguageMapContentId = if partial then WorkbookLabel.GradingStatus("PartiallyCorrect") else entry.group match {
      case GradingSummary.Group.Correct => WorkbookLabel.GradingStatus("Correct")
      case GradingSummary.Group.Incorrect => WorkbookLabel.GradingStatus("Incorrect")
      case GradingSummary.Group.Pending => WorkbookLabel.GradingStatus("Loading")
      case GradingSummary.Group.Error => WorkbookLabel.GradingStatus("Error")
      case GradingSummary.Group.NotRequested => WorkbookLabel.GradingStatus("NotRun")
    }
  }

  extension (summary: GradingSummary) {
    /** Row tones in display order with their counts; partial results are counted separately. */
    def toneCounts: Seq[(Tone, Int)] = {
      val counts = summary.entries.groupMapReduce(_.tone)(_ => 1)(_ + _)
      Tone.values.toSeq.flatMap(tone => counts.get(tone).map(tone -> _))
    }
    def tone: Tone = summary.status match {
      case GradingStatus.Correct => Tone.Correct
      case GradingStatus.PartiallyCorrect => Tone.Partial
      // No fully correct result, but partial credit: not shown as a plain failure.
      case GradingStatus.Incorrect if summary.entries.exists(_.tone == Tone.Partial) => Tone.Partial
      case GradingStatus.Incorrect => Tone.Incorrect
      case GradingStatus.NotFinished => Tone.Pending
      case GradingStatus.TestError(_) => Tone.Error
      case GradingStatus.NotRequested => Tone.Neutral
    }
  }

  extension (status: ScaffoldingReport.Status) {
    def label: LanguageMapContentId = status match {
      case ScaffoldingReport.Status.NotRequested => WorkbookLabel.GradingStatus("NotRequested")
      case ScaffoldingReport.Status.Pending => WorkbookLabel.ScaffoldingStatus("Loading")
      case ScaffoldingReport.Status.Error => WorkbookLabel.GradingStatus("ExecutionError")
      case ScaffoldingReport.Status.Ready => WorkbookLabel.ScaffoldingStatus("Ready")
    }
    /** Explanatory text shown while no hint content exists. */
    def message: LanguageMapContentId = status match {
      case ScaffoldingReport.Status.NotRequested => WorkbookLabel.ScaffoldingStatus("RequestHint")
      case ScaffoldingReport.Status.Pending => WorkbookLabel.ScaffoldingStatus("Loading")
      case ScaffoldingReport.Status.Error => WorkbookLabel.ScaffoldingStatus("Error")
      case ScaffoldingReport.Status.Ready => WorkbookLabel.ScaffoldingStatus("Ready")
    }
    def tone: Tone = status match {
      case ScaffoldingReport.Status.NotRequested => Tone.Neutral
      case ScaffoldingReport.Status.Pending => Tone.Pending
      case ScaffoldingReport.Status.Error => Tone.Error
      case ScaffoldingReport.Status.Ready => Tone.Correct
    }
  }
}
