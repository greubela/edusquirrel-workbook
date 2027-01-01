package it.evadid.homepage.workbook.htmlRenderer.structureRenderer

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{PreviewTurns, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.controlElements.SectionMenu
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.{HtmlRenderFactory, HtmlWorkbookElement}
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.structure.ExerciseSelection
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.workbook.sync.UpdateImportance

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** An exercise selection ([[ExerciseSelection]], docs/architecture/exercise-selection.md): the box's title with its number, the goal
  * line and a gallery of cards, one per exercise. A card shows the exercise's preview
  * ([[ExerciseSelection.Choice.preview]]), its title and its progress; a click opens the exercise in Eva beside its
  * task and checks, as its own Edit button would. The goal line counts solved exercises against the required ones,
  * from the same progresses as the section menu's point ([[SectionMenu.partProgresses]]).
  */
object HtmlExerciseSelectionRenderer extends HtmlRenderFactory[ExerciseSelection] {

  private def label(fullInfo: FullInfo, id: LanguageMapContentId, values: Signal[Seq[String]] = Val(Nil)): Signal[String] =
    fullInfo.signals.textSignal(id, values)

  /** "Solve at least X of Y", X rings filling with solved exercises, and how far the learner has got. */
  private def goalLine(fullInfo: FullInfo, selection: ExerciseSelection, progresses: Signal[Seq[InteractionProgress]]): Element = {
    val solved = progresses.map(_.count(_.correct)).distinct
    val total = selection.choices.size.toString
    if selection.optional then div(cls := "exercise-selection__goal exercise-selection__goal--optional",
      strong(child.text <-- label(fullInfo, WorkbookLabel.ExerciseSelection("Optional"))),
      span(child.text <-- label(fullInfo, WorkbookLabel.ExerciseSelection("OptionalHint"))),
      span(cls := "exercise-selection__count", child.text <-- label(fullInfo, WorkbookLabel.ExerciseSelection("Solved"), solved.map(count => Seq(count.toString, total)))))
    else {
      val reached = solved.map(_ >= selection.required).distinct
      div(cls := "exercise-selection__goal", cls("exercise-selection__goal--reached") <-- reached,
        strong(child.text <-- label(fullInfo, WorkbookLabel.ExerciseSelection("Goal"), Val(Seq(selection.required.toString, total)))),
        span(cls := "exercise-selection__rings", aria.hidden := true,
          (0 until selection.required).map(index => span(cls := "exercise-selection__ring",
            cls("exercise-selection__ring--done") <-- solved.map(_ > index)))),
        span(cls := "exercise-selection__count", role := "status", child.text <-- reached.flatMapSwitch(done =>
          if done then label(fullInfo, WorkbookLabel.ExerciseSelection("Reached"), solved.map(count => Seq(count.toString)))
          else label(fullInfo, WorkbookLabel.ExerciseSelection("Progress"), solved.map(count => Seq(count.toString, selection.required.toString))))))
    }
  }

  /** The preview of `choice`, made in idle time while its card is in sight ([[PreviewTurns.idleTurnFor]]): a sample
    * solution runs for it on the page's one shared worker, where the runs of a whole gallery would delay the previews in
    * sight and the checks of an opened exercise.
    */
  private def preview(fullInfo: FullInfo, choice: ExerciseSelection.Choice, name: Signal[String]): Element = {
    val exercise = choice.exercise
    val itsTurn = Var(false)
    // Only the card takes clicks: its inert preview stays an image and off the keyboard's path.
    div(cls := "exercise-selection__preview", htmlAttr("inert", BooleanAsAttrPresenceCodec) := true,
      onMountCallback(context => PreviewTurns.idleTurnFor(context.thisNode.ref, context.owner).foreach(_ => itsTurn.set(true))),
      child.maybe <-- itsTurn.signal.map(if _ then choice.preview.map(content => DerivedContentView(
        DerivedContentView.Sources(fullInfo, Some(exercise -> fullInfo.interactions.answerSignal(exercise))), content.view, name)) else None))
  }

  /** The card of `choice`: its preview and, below, a button with its title and progress; anywhere on it opens Eva. */
  private def card(fullInfo: FullInfo, choice: ExerciseSelection.Choice, progress: Signal[InteractionProgress]): Element = {
    val exercise = choice.exercise
    val name = fullInfo.signals.messageSignal(choice.title)
    val open = () => fullInfo.displayControl.setFullscreen(
      HtmlProgrammingExerciseRenderer.editor(fullInfo, exercise, fullInfo.interactions.boundVar(exercise, UpdateImportance.MAJOR)))
    div(cls := "exercise-selection__card", cls <-- progress.map(_.cssClass.toSeq), dataAttr("element-id") := exercise.elementId.text,
      preview(fullInfo, choice, name),
      button(typ := "button", cls := "exercise-selection__open",
        title <-- label(fullInfo, WorkbookLabel.ExerciseSelection("Open")),
        span(cls := "exercise-selection__title", child.text <-- name),
        child.maybe <-- progress.map {
          case solved if solved.correct =>
            Some(span(cls := "exercise-selection__status", aria.label <-- label(fullInfo, WorkbookLabel.ExerciseSelection("SolvedOne")), UiIcon.GradingCorrect.element))
          case InteractionProgress.NotInteracted => None
          case _ =>
            Some(span(cls := "exercise-selection__status exercise-selection__status--tried", child.text <-- label(fullInfo, WorkbookLabel.ExerciseSelection("Tried"))))
        }),
      onClick --> (_ => open()))
  }

  private def createDomElement(fullInfo: FullInfo, selection: ExerciseSelection): Element = {
    val progresses = fullInfo.signals.level.flatMapSwitch(SectionMenu.partProgresses(fullInfo, selection, _))
    div(cls := "container-exercise style-vbox container-level-1 exercise-selection",
      cls("exercise-selection--optional") := selection.optional,
      dataAttr("element-id") := selection.elementId.text,
      AtomarLineRendering.taskTitleLine(fullInfo, selection, selection.title).render,
      goalLine(fullInfo, selection, progresses),
      div(cls := "exercise-selection__cards",
        selection.choices.zipWithIndex.map((choice, index) => card(fullInfo, choice, progresses.map(_(index)).distinct))),
      TaskSurveyView(fullInfo, selection))
  }

  override def renderAppElement(fullInfo: FullInfo, selection: ExerciseSelection): HtmlWorkbookElement[ExerciseSelection, HtmlAppElement] =
    HtmlWorkbookElement[ExerciseSelection, HtmlAppElement](selection, HtmlAppElement(createDomElement(fullInfo, selection)))
}
