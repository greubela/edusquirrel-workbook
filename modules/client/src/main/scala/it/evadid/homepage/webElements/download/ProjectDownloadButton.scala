package it.evadid.homepage.webElements.download

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgrammingExecutionLabels
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.browser.DownloadToDisc

import it.evadid.core.util.time.InfoUtil

import java.time.Instant

/** Downloads the committed program in the format of `language` ([[ProjectDownload]]), named like every
  * download ([[InfoUtil.downloadName]], such as `2026-11-27_13-05-09_exercise-id.py`); why nothing was saved is shown
  * next to the button in `humanLanguage`.
  */
object ProjectDownloadButton {
  def apply(source: Signal[ProgrammingState], language: Signal[ProgrammingLanguage], labels: ProgrammingExecutionLabels,
      humanLanguage: Signal[HumanLanguage], projectName: String, downloader: DownloadTo = DownloadToDisc.instance, now: () => Instant = () => Instant.now()): Element = {
    val failure = Var(Option.empty[LanguageMap[HumanLanguage]])
    span(cls := "eva-editor__download",
      source.changes --> (_ => failure.set(None)),
      button(typ := "button", title <-- labels.download,
        disabled <-- language.map(!ProjectDownload.supports(_)),
        UiIcon.Download.element, span(child.text <-- labels.download),
        onClick.compose(_.sample(source, language)) --> { (state, target) =>
          val time = now()
          failure.set(ProjectDownload.download(state, target, InfoUtil.downloadName(projectName, time), downloader = downloader,
            now = () => time).left.toOption)
        }),
      span(cls := "eva-editor__error", role := "alert", hidden <-- failure.signal.map(_.isEmpty),
        child.text <-- failure.signal.combineWith(humanLanguage).map((reason, human) => reason.fold("")(_.getInLanguage(human)))))
  }
}
