package it.evadid.homepage.webElements.download

import it.evadid.vm.execution.ModuleInputs
import com.raquo.laminar.api.L.*
import it.evadid.vm.conversion.{LanguageProfile, ProgramDownload}
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.basic.{AvailabilityMarks, UiIcon}
import it.evadid.homepage.webElements.editor.code.eva.program.ProgrammingExecutionLabels
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleImageFormat
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.browser.DownloadToDisc

import it.evadid.core.util.time.InfoUtil

import java.time.Instant
import java.util.UUID
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Downloads the committed program in the format of a language ([[ProjectDownload]]), named like every
  * download ([[InfoUtil.downloadName]], such as `2026-11-27_13-05-09_exercise-id.py`), marked with what downloading changes ([[AvailabilityMarks]]); why nothing was saved is shown
  * next to the button, resolved by `messages`. Eva offers one button in the language it shows ([[apply]]), a programming
  * exercise's line one per language ([[perLanguage]]).
  */
object ProjectDownloadButton {
  /** Eva's button: `download` receives the language Eva shows and saves the program in it ([[save]]); marked with what
    * downloading changes (`availability`, [[AvailabilityMarks]]).
    */
  def apply(language: Signal[ProgrammingLanguage], labels: ProgrammingExecutionLabels, availability: Signal[Availability],
      download: Observer[ProgrammingLanguage]): Element =
    button(typ := "button", cls := "eva-editor__download", aria.label <-- labels.download, title <-- unexplained(labels.download, availability),
      disabled <-- language.map(!ProgramDownload.supports(_)),
      aria.disabled <-- availability.map(_.disabled),
      UiIcon.Download.element, span(child.text <-- labels.download),
      AvailabilityMarks(s"download-${UUID.randomUUID()}", availability),
      onClick.compose(_.sample(language, availability).filterNot(_._2.disabled).map(_._1)) --> download)

  /** A group of buttons, one per language of `languages` that has a download format, each its language's icon after a
    * single download icon, the group named `label`; `downloadAs` names a button (a template filled with the language's name). A button shows its
    * language's `availability`: warned when the download changes the program, disabled with the reason where it cannot be
    * written. While the program draws
    * something (`drawing`), the drawing's files follow after a line ([[DrawingDownload]]).
    */
  def perLanguage(source: Signal[ProgrammingState], languages: Seq[ProgrammingLanguage], availability: ProgrammingLanguage => Signal[Availability],
      label: Signal[String], downloadAs: Signal[String], messages: Signal[MessageText => String], projectName: String, drawing: Signal[Option[TurtleScene]] = Val(None),
      downloader: DownloadTo = DownloadToDisc.instance, now: () => Instant = () => Instant.now(), inputs: ModuleInputs = ModuleInputs.none): Element = {
    val failure = Var(Option.empty[MessageText])
    val group = UUID.randomUUID().toString
    span(cls := "project-downloads", role := "group", aria.label <-- label,
      source.changes --> (_ => failure.set(None)),
      UiIcon.Download.element.amend(cls := "project-downloads__icon"),
      languages.filter(ProgramDownload.supports).map { language =>
        val state = availability(language)
        val name = downloadAs.map(_.filledIn(Seq(LanguageProfile.displayName(language))))
        button(typ := "button", cls := "project-downloads__language", aria.label <-- name,
          title <-- unexplained(name, state),
          aria.disabled <-- state.map(_.disabled),
          UiIcon.of(language).element,
          AvailabilityMarks(s"download-$group-${language.name}", state),
          onClick.compose(_.sample(source, state).filterNot(_._2.disabled)) --> { (current, _) =>
            failure.set(save(current, language, projectName, downloader, now, inputs))
          })
      },
      child.maybe <-- drawing.map(_.nonEmpty).distinct.map(Option.when(_)(span(cls := "project-downloads__drawing",
        TurtleImageFormat.values.toSeq.map { format =>
          val name = downloadAs.map(_.filledIn(Seq(format.displayName)))
          button(typ := "button", cls := "project-downloads__format", aria.label <-- name, title <-- name, format.displayName,
            onClick.compose(_.sample(drawing).collect { case Some(drawn) => drawn }.flatMapSwitch(drawn => EventStream.fromFuture(
              DrawingDownload.download(drawn, format, projectName, now(), downloader)))) --> failure)
        }))),
      failureNote(failure.signal, messages))
  }

  /** A button's title, its `name`, unless its `availability` explains itself. */
  private def unexplained(name: Signal[String], availability: Signal[Availability]): Signal[String] =
    name.combineWith(availability).map((text, value) => if value.explanation.isEmpty then text else "")

  /** Saves `state`, reading `inputs`, in `language`'s format, named after `projectName` and the time; why nothing was saved, if so. */
  def save(state: ProgrammingState, language: ProgrammingLanguage, projectName: String, downloader: DownloadTo = DownloadToDisc.instance,
      now: () => Instant = () => Instant.now(), inputs: ModuleInputs = ModuleInputs.none): Option[MessageText] = {
    val time = now()
    ProjectDownload.download(state, language, InfoUtil.downloadName(projectName, time), downloader = downloader, now = () => time, inputs = inputs).left.toOption
  }

  /** Why nothing was saved ([[save]]), shown beside a download's button while there is a `failure`. */
  def failureNote(failure: Signal[Option[MessageText]], messages: Signal[MessageText => String]): Element =
    span(cls := "eva-editor__error", role := "alert", hidden <-- failure.map(_.isEmpty),
      child.text <-- failure.combineWith(messages).map((reason, message) => reason.fold("")(message)))
}
