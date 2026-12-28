package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.vm.conversion.LanguageProfile

/** A tab choosing a programming language, shared by Eva's language tabs and code views: the language's icon and its
  * untranslated name ([[LanguageProfile]]). Descriptive captions come from a tab's own labels.
  */
trait ProgrammingLanguageTab[-C] extends HtmlTabElement[C] {
  def language: ProgrammingLanguage

  override def tabKey: String = language.name

  override def caption(context: C): Signal[String] = Val(LanguageProfile.displayName(language))

  override def icon: UiIcon = UiIcon.of(language)
}

