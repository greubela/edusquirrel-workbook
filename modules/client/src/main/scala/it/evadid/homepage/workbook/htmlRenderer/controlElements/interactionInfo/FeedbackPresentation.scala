package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}

/** Labels, tones and icons belong to the browser; status decisions belong to reporters. */
private[interactionInfo] object FeedbackPresentation {
  /** A feedback icon, sized and animated by `feedback-icon` (the pending one turns). */
  def createFeedbackIcon(icon: UiIcon): HtmlElement =
    icon.element.amend(cls := s"feedback-icon feedback-icon--${icon.file.stripPrefix("feedback-")}")

  /** Visual tone shared by status chips, result rows and the CSS modifier `feedback-status--<tone>`. */
  enum Tone(val css: String, val icon: UiIcon, val label: LanguageMapContentId) {
    case Correct extends Tone("correct", UiIcon.FeedbackPassed, WorkbookLabel.GradingStatus("Correct"))
    /** Judged correct by an AI, which may be mistaken: a lighter green; the rail says so only in its tooltip and badge. */
    case CorrectByAi extends Tone("correct-ai", UiIcon.FeedbackPassed, WorkbookLabel.GradingStatus("CorrectByAi"))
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
    private def partial: Boolean = entry.result.exists(_.verdict.contains(Verdict.PartiallyCorrect))
    /** Partial results stay in the incorrect group but keep their own label and icon; an AI's correct ones its tone. */
    def tone: Tone =
      if partial then Tone.Partial
      else if entry.group == GradingSummary.Group.Correct && entry.byAi then Tone.CorrectByAi
      else entry.group.tone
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
      // As the strip's colour: yellow once every required test passed but an optional one did not, red before.
      case GradingSummary.Status.Assessed(GradingSummary.Level.Correct) => if summary.reliesOnLlm then Tone.CorrectByAi else Tone.Correct
      case GradingSummary.Status.Assessed(GradingSummary.Level.RequiredCorrect) => Tone.Partial
      case GradingSummary.Status.Assessed(GradingSummary.Level.PartiallyCorrect | GradingSummary.Level.Incorrect) => Tone.Incorrect
      case GradingSummary.Status.Pending => Tone.Pending
      case GradingSummary.Status.Error => Tone.Error
      case GradingSummary.Status.NotRequested => Tone.Neutral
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
