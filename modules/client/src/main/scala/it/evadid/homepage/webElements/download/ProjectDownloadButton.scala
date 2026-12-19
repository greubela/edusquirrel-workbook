package it.evadid.homepage.webElements.download

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.basic.{AvailabilityMarks, UiIcon}
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingLanguageTab
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgrammingExecutionLabels
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.browser.DownloadToDisc

import it.evadid.core.util.time.InfoUtil

import java.time.Instant
import java.util.UUID

/** Downloads the committed program in the format of a language ([[ProjectDownload]]), named like every
  * download ([[InfoUtil.downloadName]], such as `2026-11-27_13-05-09_exercise-id.py`); why nothing was saved is shown
  * next to the button, resolved by `messages`. Eva offers one button in the language it shows ([[apply]]), a programming
  * exercise's line one per language ([[perLanguage]]).
  */
object ProjectDownloadButton {
  def apply(source: Signal[ProgrammingState], language: Signal[ProgrammingLanguage], labels: ProgrammingExecutionLabels,
      messages: Signal[MessageText => String], projectName: String, downloader: DownloadTo = DownloadToDisc.instance, now: () => Instant = () => Instant.now()): Element = {
    val failure = Var(Option.empty[MessageText])
    span(cls := "eva-editor__download",
      source.changes --> (_ => failure.set(None)),
      button(typ := "button", title <-- labels.download,
        disabled <-- language.map(!ProjectDownload.supports(_)),
        UiIcon.Download.element, span(child.text <-- labels.download),
        onClick.compose(_.sample(source, language)) --> ((state, target) => failure.set(download(state, target, projectName, downloader, now)))),
      failureNote(failure.signal, messages))
  }

  /** A group of buttons, one per language of `languages` that has a download format, each its language's icon after a
    * single download icon, the group named `label`; `downloadAs` names a button (a template filled with the language's name). A button shows its
    * language's `availability`, the consequence of converting the program to it ([[AvailabilityMarks]]): warned when
    * the download changes the program, disabled with the reason where it cannot be written.
    */
  def perLanguage(source: Signal[ProgrammingState], languages: Seq[ProgrammingLanguage], availability: ProgrammingLanguage => Signal[Availability],
      label: Signal[String], downloadAs: Signal[String], messages: Signal[MessageText => String], projectName: String, downloader: DownloadTo = DownloadToDisc.instance,
      now: () => Instant = () => Instant.now()): Element = {
    val failure = Var(Option.empty[MessageText])
    val group = UUID.randomUUID().toString
    span(cls := "project-downloads", role := "group", aria.label <-- label,
      source.changes --> (_ => failure.set(None)),
      UiIcon.Download.element.amend(cls := "project-downloads__icon"),
      languages.filter(ProjectDownload.supports).map { language =>
        val state = availability(language)
        val name = downloadAs.map(_.filledIn(Seq(ProgrammingLanguageTab.name(language))))
        button(typ := "button", cls := "project-downloads__language", aria.label <-- name,
          title <-- name.combineWith(state).map((text, value) => if value.explanation.isEmpty then text else ""),
          aria.disabled <-- state.map(_.disabled),
          ProgrammingLanguageTab.icon(language).element,
          AvailabilityMarks(s"download-$group-${language.name}", state),
          onClick.compose(_.sample(source, state).filterNot(_._2.disabled)) --> { (current, _) =>
            failure.set(download(current, language, projectName, downloader, now))
          })
      },
      failureNote(failure.signal, messages))
  }

  /** Writes `state` in `language`'s format; why nothing was saved, if so. */
  private def download(state: ProgrammingState, language: ProgrammingLanguage, projectName: String, downloader: DownloadTo,
      now: () => Instant): Option[MessageText] = {
    val time = now()
    ProjectDownload.download(state, language, InfoUtil.downloadName(projectName, time), downloader = downloader, now = () => time).left.toOption
  }

  private def failureNote(failure: Signal[Option[MessageText]], messages: Signal[MessageText => String]): Element =
    span(cls := "eva-editor__error", role := "alert", hidden <-- failure.map(_.isEmpty),
      child.text <-- failure.combineWith(messages).map((reason, message) => reason.fold("")(message)))
}
