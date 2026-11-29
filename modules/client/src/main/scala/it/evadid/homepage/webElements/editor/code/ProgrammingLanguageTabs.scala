package it.evadid.homepage.webElements.editor.code

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage

/** Tabs choosing among `languages`, styled like the editor's language tabs; a click sets `choice`. */
object ProgrammingLanguageTabs {
  def apply(languages: Signal[Seq[ProgrammingLanguage]], selected: Signal[ProgrammingLanguage], choice: Var[ProgrammingLanguage]): Element =
    div(cls := "editor-appearance programming-language-tabs",
      div(cls := "eva-editor__segments", role := "tablist", children <-- languages.map(_.map { language =>
        button(typ := "button", role := "tab", aria.selected <-- selected.map(_ == language),
          title := ProgrammingLanguageIcons.label(language),
          ProgrammingLanguageIcons.icon(language), span(ProgrammingLanguageIcons.label(language)),
          onClick --> (_ => choice.set(language)))
      })))
}
