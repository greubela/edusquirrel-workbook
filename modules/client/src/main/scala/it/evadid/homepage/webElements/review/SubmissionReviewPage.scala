package it.evadid.homepage.webElements.review

import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.review.SubmissionReviewState.Labels
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.review.{InteractionReview, ReviewCriterion, ReviewDecisions, ReviewPosition, ReviewSheet, ReviewedSubmission}

/** The grading page for teachers ([[SubmissionReviewState]]): load session files or ZIP archives of them, step through
  * submissions (left) and criteria (right) or jump to the next criterion nobody decided yet, read the answers a
  * criterion shows, mark it met or not, and download the table.
  */
final class SubmissionReviewPage(fullInfo: FullInfo) extends HtmlAppElement {
  private val state = new SubmissionReviewState(fullInfo)
  private val logger = fullInfo.loggerSystemInfo.contentControlLogger

  private def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private def label(id: LanguageMapContentId, values: Signal[Seq[String]]): Signal[String] = fullInfo.signals.textSignal(id, values)

  private val currentSubmission: Signal[Option[ReviewedSubmission]] =
    Signal.combine(state.submissions.signal, state.position.signal).map((all, at) => all.lift(at.submission))
  private val currentCriterion: Signal[Option[ReviewCriterion]] =
    Signal.combine(state.criteria, state.position.signal).map((all, at) => all.lift(at.criterion))

  private def actionButton(text: Signal[String], onAction: () => Unit, enabled: Signal[Boolean], mods: Modifier[Button]*): Element =
    HtmlButtonElement.withLabel(text, _ => onAction(), enabled.map(e => ButtonState(enabled = e)), cls := "submission-review-button", mods).getDomElement()

  // ---- header

  private val uploadInput = laminarHelper(fullInfo).fileUploadInput(logger, ".zip,.eva,application/zip,application/json", multiple = true,
    files => state.load(files))

  private def busy(id: LanguageMapContentId, count: Signal[Int]): Modifier[HtmlElement] =
    child.maybe <-- count.map(n => Option.when(n > 0)(span(cls := "submission-review-busy", text <-- label(id, Signal.fromValue(Seq(n.toString))))))

  private val header = div(
    cls := "submission-review-header",
    div(cls := "submission-review-title", h1(text <-- label(Labels.Title)), LanguageSelectionLine(fullInfo).getDomElement()),
    p(text <-- label(Labels.Introduction)),
    div(
      cls := "submission-review-actions",
      uploadInput,
      actionButton(label(Labels.LoadFiles), () => uploadInput.ref.click(), Val(true)),
      actionButton(label(Labels.DownloadOds), () => state.download(ods = true), state.submissions.signal.map(_.nonEmpty)),
      actionButton(label(Labels.DownloadCsv), () => state.download(ods = false), state.submissions.signal.map(_.nonEmpty)),
      actionButton(label(Labels.SaveReview), () => state.save(), state.submissions.signal.map(_.nonEmpty)),
      busy(Labels.Reading, state.reading.signal),
      busy(Labels.Regrading, state.regrading.signal.map(_.size))
    ),
    child.maybe <-- state.problems.signal.map(problems => Option.when(problems.nonEmpty)(div(
      cls := "submission-review-problems",
      h2(text <-- label(Labels.Problems)),
      ul(problems.map(problem => li(problem.fileName, ": ", text <-- label(problem.reason, Signal.fromValue(Seq(problem.detail))))))
    )))
  )

  // ---- navigation

  private def picker(caption: LanguageMapContentId, move: Int => Unit, options: Signal[Seq[(String, Boolean)]], choose: Int => Unit): Div = div(
    cls := "submission-review-picker",
    span(cls := "submission-review-picker-caption", text <-- label(caption)),
    actionButton(label(Labels.Previous), () => move(-1), Val(true)),
    select(
      children <-- options.map(_.zipWithIndex.map { case ((name, chosen), index) => option(value := index.toString, selected := chosen, name) }),
      onChange.mapToValue.map(_.toIntOption) --> (_.foreach(choose))
    ),
    actionButton(label(Labels.Next), () => move(1), Val(true))
  )

  private val navigation = div(
    cls := "submission-review-navigation",
    picker(Labels.Submission, state.moveSubmission,
      Signal.combine(state.submissions.signal, state.position.signal).map((all, at) =>
        all.zipWithIndex.map((reviewed, index) => (reviewed.submission.session.userInfo.name + " (" + reviewed.key + ")", index == at.submission))),
      index => state.position.update(_.copy(submission = index))),
    button(
      cls := "submission-review-button submission-review-next-open", typ := "button",
      text <-- state.open.flatMapSwitch(open =>
        if open.isEmpty then label(Labels.NoneOpen) else label(Labels.NextOpen, Signal.fromValue(Seq(open.size.toString)))),
      disabled <-- state.open.map(_.isEmpty),
      onClick.compose(_.sample(state.open)) --> state.toNextOpen
    ),
    picker(Labels.Criterion, state.moveCriterion,
      Signal.combine(state.criteria, state.position.signal, fullInfo.signals.texts).map((all, at, text) =>
        all.zipWithIndex.map((criterion, index) => (text.text(criterion.label), index == at.criterion))),
      index => state.position.update(_.copy(criterion = index)))
  )

  // ---- the current submission and criterion

  private def decision(met: Option[Boolean]): LanguageMapContentId = met.fold(Labels.Undecided)(if _ then Labels.Met else Labels.NotMet)

  private def interaction(reviewed: Signal[Option[ReviewedSubmission]], key: String, id: ElementId): Div = div(
    cls := "submission-review-interaction",
    h3(id.text),
    child <-- Signal.combine(reviewed, state.regrading.signal.map(_.contains(key -> id))).map { (reviewed, regrading) =>
      reviewed.flatMap(current => current.submission.interaction(id).map(current -> _)).fold(emptyNode) { (current, answer) =>
        div(
          cls := "submission-review-facts",
          // An unreadable history tells neither: the facts below would describe the default answer.
          Option.when(answer.history.isSuccess)(Seq(
            span(text <-- label(if answer.finished then Labels.Finished else Labels.NotFinished)),
            span(text <-- label(Labels.FailedChecks, Signal.fromValue(Seq(answer.failedChecks.toString)))))).getOrElse(Seq.empty[Span]),
          if regrading then span(text <-- label(Labels.GradingAgain))
          else current.facts.regraded.get(id).fold(emptyNode)(summary =>
            span(text <-- label(Labels.GradedAgain, Signal.fromValue(Seq(summary.score))))),
          answer.history.failed.toOption.fold(emptyNode)(error =>
            span(text <-- label(Labels.UnreadableHistory, Signal.fromValue(Seq(String.valueOf(error.getMessage))))))
        )
      }
    },
    // The answer itself changes only with the submission, so its previews are not built again while it is regraded.
    child <-- reviewed.map(_.flatMap(_.submission.interaction(id))).distinct.map {
      case Some(answer) if answer.shown => div(
        cls := "submission-review-answer-views",
        pre(cls := "submission-review-answer", answer.answerText.text),
        preview(answer).fold(emptyNode)(views => div(cls := "submission-review-preview", views))
      )
      case _ => div(text <-- label(Labels.NotAnswered))
    }
  )

  /** The answer as the workbook's overview shows it, where that needs no answer state of the page: programs that
    * could be read. Other answers are only read as text.
    */
  private def preview(answer: InteractionReview[?]): Option[Seq[Element]] = (answer.interaction, answer.answer) match {
    case (exercise: ProgrammingExercise, program: ProgrammingState) if answer.history.isSuccess && !exercise.editorConfig.readOnly =>
      Some(HtmlProgrammingExerciseRenderer.answerPreview(fullInfo, exercise, Val(program)))
    case _ => None
  }

  private def details(key: String, criterion: ReviewCriterion): Div = {
    val reviewed = state.submissions.signal.map(_.find(_.key == key))
    val marked = state.decisions.signal.map(_.mark(key, criterion.id))

    def markButton(text: LanguageMapContentId, met: Option[Boolean], mods: Modifier[Button]*) =
      actionButton(label(text), () => state.mark(key, criterion.id, met), Val(true), (cls("submission-review-chosen") <-- marked.map(_ == met)) +: mods *)

    div(
      cls := "submission-review-details",
      div(
        cls := "submission-review-decision",
        h2(text <-- label(criterion.label), " (", text <-- label(Labels.Points, Signal.fromValue(Seq(criterion.points.toString))), ")"),
        span(text <-- label(Labels.Automatic, reviewed.flatMapSwitch(current =>
          label(decision(current.flatMap(_.automatic(criterion.id)))).map(Seq(_))))),
        markButton(Labels.MarkMet, Some(true)),
        markButton(Labels.MarkNotMet, Some(false)),
        markButton(Labels.MarkAutomatic, None, title <-- label(Labels.MarkAutomaticHint)),
        L.label(
          cls := "submission-review-advance",
          input(typ := "checkbox", controlled(checked <-- state.toNextOpenAfterMarking.signal, onClick.mapToChecked --> state.toNextOpenAfterMarking.writer)),
          span(text <-- label(Labels.NextOpenAfterMarking))
        )
      ),
      L.label(span(text <-- label(Labels.Note)), textArea(
        cls := "submission-review-note",
        controlled(value <-- state.decisions.signal.map(_.note(key)), onInput.mapToValue --> (state.note(key, _)))
      )),
      criterion.shows.map(interaction(reviewed, key, _))
    )
  }

  private val current = div(
    cls := "submission-review-current",
    child <-- Signal.combine(currentSubmission.map(_.map(_.key)), currentCriterion).distinct.map {
      case (Some(key), Some(criterion)) => details(key, criterion)
      case _ => div(text <-- label(Labels.NoSubmissions))
    }
  )

  // ---- overview

  private def overview(all: Vector[ReviewedSubmission], criteria: Vector[ReviewCriterion],
      decisions: ReviewDecisions, at: ReviewPosition): HtmlElement = table(
    cls := "submission-review-overview",
    thead(tr(th(), criteria.map(criterion => th(text <-- label(criterion.label))), th(text <-- label(ReviewSheet.Labels.Total)))),
    tbody(all.zipWithIndex.map { (reviewed, row) =>
      tr(
        th(reviewed.submission.session.userInfo.name),
        criteria.zipWithIndex.map { (criterion, column) =>
          val met = reviewed.met(criterion, decisions)
          td(
            cls := (Seq("submission-review-cell", met.fold("submission-review-open")(if _ then "submission-review-met" else "submission-review-not-met")) ++
              Option.when(decisions.mark(reviewed.key, criterion.id).isDefined)("submission-review-marked") ++
              Option.when(at == ReviewPosition(row, column))("submission-review-selected")).mkString(" "),
            met.fold("?")(if _ then "✓" else "✗"),
            onClick --> (_ => state.select(ReviewPosition(row, column)))
          )
        },
        td(reviewed.total(decisions).toString + " / " + reviewed.scheme.points)
      )
    })
  )

  private val domElement = div(
    cls := "submission-review",
    header,
    navigation,
    current,
    child <-- Signal.combine(state.submissions.signal, state.criteria, state.decisions.signal, state.position.signal).map(overview)
  )

  override def getDomElement(): L.Element = domElement
}
