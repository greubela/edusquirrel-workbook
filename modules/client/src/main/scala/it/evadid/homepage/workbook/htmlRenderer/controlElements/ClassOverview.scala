package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, HtmlTabElement, HtmlTabbedElement, Stepper, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.AnswerPreview
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.homepage.workbook.htmlRenderer.controlElements.WorkbookJumpRail.Target
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.TestOverview
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookLevel}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.review.{InteractionReview, SharedAnswers}

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success, Try}

/** A confirmed teacher's overview of the open workbook's answers their class shared with them ([[SharedAnswers]],
  * docs/lookandfeel/class-overview.md), the content of its own page ([[it.evadid.homepage.control.startup.ClassOverviewStartup]]), which the user menu leads
  * to ([[DropdownMenuControl]]). It reads the answers once the user is a confirmed teacher and again only on
  * "Aktualisieren"; for anyone else it says who sees it. Two tabs: progress (each learner's name with the section
  * path's task points, [[SectionMenu.taskPoints]]; a point opens its task in the other tab) and tasks (one task at a
  * time, stepped through, with one tile per learner showing their answer's preview, [[AnswerPreview]]).
  */
final case class ClassOverview(fullInfo: FullInfo, workbook: Workbook) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  /** Whether the user is a confirmed teacher; the server reads a class's answers only for one. */
  private val teacher: Signal[Boolean] = fullInfo.signals.verifiedTeacher

  private def text(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  /** The class's answers; none while the first read runs. */
  private val answers = Var(Option.empty[Try[Seq[SharedAnswers]]])
  private val reading = Var(false)

  private def refresh(): Unit = if !reading.now() then {
    reading.set(true)
    fullInfo.workbookShares.classAnswers(workbook.workbookId, SharedAnswers.keys(workbook)).map(SharedAnswers.of(workbook, _))
      .onComplete { result =>
        reading.set(false)
        answers.set(Some(result))
      }
  }

  /** Every task of the workbook in reading order, as the points and the tasks tab go through them. */
  private val tasks: Seq[Target] = workbook.sections.flatMap(section => section.tasks.map(Target(section, _)))
  private val shownTask = Var(0)

  private enum Tab extends HtmlTabElement[Unit] {
    case Progress, Tasks

    def tabKey: String = toString

    def caption(context: Unit): Signal[String] = text(this match {
      case Progress => WorkbookLabel.ClassOverview("TabProgress")
      case Tasks => WorkbookLabel.ClassOverview("TabTasks")
    })

    def icon: UiIcon = this match {
      case Progress => UiIcon.Outline
      case Tasks => UiIcon.Task
    }

    def content(context: Unit): HtmlAppElement = HtmlAppElement(this match {
      case Progress => progress
      case Tasks => taskTiles
    })
  }

  private val tab = Var(Tab.Progress)

  private def open(target: Target): Unit = {
    shownTask.set(tasks.indexOf(target).max(0))
    tab.set(Tab.Tasks)
  }

  /** The class as `content` lays it out, or why there is nothing to show; while the saved login is restored
    * ([[it.evadid.homepage.control.change.UserSessionControl.autoLoginPending]]) or the answers are read, that it waits. */
  private def withClass(content: Seq[SharedAnswers] => Element): Signal[Element] =
    teacher.combineWith(fullInfo.userSessionControl.autoLoginPending, answers.signal).map {
    case (false, true, _) | (true, _, None) => p(cls := "settings-page__text", child.text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/statusPending")))
    case (false, false, _) => p(cls := "settings-page__text", child.text <-- text(WorkbookLabel.ClassOverview("TeachersOnly")))
    case (true, _, Some(Failure(_))) => p(cls := "settings-page__warning", role := "note", child.text <-- text(WorkbookLabel.ClassOverview("Failed")))
    case (true, _, Some(Success(Nil))) => p(cls := "settings-page__text", child.text <-- text(WorkbookLabel.ClassOverview("NoShares")))
    case (true, _, Some(Success(learners))) => content(learners)
  }

  /** One row per learner and one column per section, headed by the section's number as in the section menu. */
  private def progress: Element = div(cls := "class-overview__panel", child <-- withClass(learners => table(cls := "section-path class-overview__progress",
    thead(tr(td(), workbook.sections.map(section =>
      th(htmlAttr("scope", StringAsIsCodec) := "col", workbook.sectionNumbers(section.sectionId).toString)))),
    tbody(learners.map(learner => tr(
      th(htmlAttr("scope", StringAsIsCodec) := "row", learner.share.student.name),
      workbook.sections.map(section => td(div(cls := "section-path__oval framed-choice",
        SectionMenu.taskPoints(fullInfo, workbook, section, task => fullInfo.signals.level.map(learner.progress(task, _)), open))))
    )))
  )))

  private def taskTiles: Element = {
    val current = shownTask.signal.map(index => tasks.lift(index)).distinct
    div(cls := "class-overview__panel",
      Stepper(Val(tasks.size), shownTask.signal, shownTask.set,
        current.flatMapSwitch(_.fold(Val(""))(target => SectionMenu.taskName(fullInfo, workbook, target.section, target.element))),
        Stepper.Labels(text(WorkbookLabel.ClassOverview("PreviousTask")), text(WorkbookLabel.ClassOverview("NextTask")))),
      child <-- withClass(learners => div(cls := "class-overview__tiles",
        children <-- current.combineWith(fullInfo.signals.level).map((target, level) =>
          target.toSeq.flatMap(shown => learners.map(learner => tile(learner, GradedPart.in(shown.element, level), level, shown))))))
    )
  }

  /** A learner's tile: a card as the editors' categories have ([[ElementCard]]), named after the learner and framed by
    * their progress on the task. Per interaction they answered, the tests of its parts as the Test tab's overview shows
    * them ([[TestOverview]]) above its preview; or a note that they answered none.
    */
  private def tile(learner: SharedAnswers, parts: Seq[GradedPart[? <: InteractionFormat]], level: WorkbookLevel,
      target: Target): Element = {
    val answered = parts.map(_.interaction).distinctBy(_.elementId).map(learner.review(_)).filter(_.shown)
    val content: Seq[Element] =
      if answered.isEmpty then Seq(p(cls := "class-overview__empty", child.text <-- text(WorkbookLabel.ClassOverview("NotAnswered"))))
      else answered.map(review => div(cls := "class-overview__answer-views",
        parts.filter(_.interaction.elementId == review.interaction.elementId).flatMap(tests(learner, _)) :+ answerView(review)))
    div(cls := "class-overview__tile", cls(learner.progress(target.element, level).cssClass.toSeq),
      ElementCard(fullInfo, WorkbookContent.HardcodedContent(learner.share.student.name), content).getDomElement())
  }

  /** The learner's results of `part`'s visible tests; none for a part without such tests. */
  private def tests(learner: SharedAnswers, part: GradedPart[? <: InteractionFormat]): Option[Element] = {
    val grading = learner.report(part).grading
    Option.when(TestOverview.shown(part.interaction, grading).nonEmpty)(TestOverview(fullInfo, part.interaction, Val(grading), None))
  }

  /** A learner's answer as the workbook shows it, its editor opening on a copy above the overview; else, and where its
    * history could not be read, as text.
    */
  private def answerView[F <: InteractionFormat](review: InteractionReview[F]): Element =
    Option.when(review.history.isSuccess)(AnswerPreview.of(fullInfo, review.interaction, review.answer, editable = true)).flatten
      .getOrElse(pre(cls := "class-overview__answer", review.answerText.text))

  private val tabbed = new HtmlTabbedElement[Unit, Tab](Val(Tab.values.toSeq), (), tab.signal.map(Some(_)), tab.set, text(WorkbookLabel.ClassOverview("Title")))

  private val element: Element = div(cls := "settings-page class-overview",
    // On mount and whenever the user becomes a confirmed teacher (the page signs in after it is shown).
    teacher --> (isTeacher => if isTeacher then refresh()),
    div(cls := "modal-dialog__head",
      h2(cls := "settings-page__title", child.text <-- text(WorkbookLabel.ClassOverview("Title"))),
      HtmlButtonElement(reading.signal.map(busy => ButtonState(Some(UiIcon.SyncPartial), loading = busy)), _.element, None, _ => refresh(),
        cls := "feedback-action", span(cls := "feedback-button-label", child.text <-- text(WorkbookLabel.ClassOverview("Refresh")))).getDomElement()),
    tabbed.getDomElement())

  override def getDomElement(): Element = element
}
