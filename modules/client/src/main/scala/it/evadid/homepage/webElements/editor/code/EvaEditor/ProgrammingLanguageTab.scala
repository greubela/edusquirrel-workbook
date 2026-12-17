package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, JavaScript, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}

/** A tab choosing a programming language, shared by Eva's language tabs and code views: the language's icon and its
  * untranslated name. Descriptive captions come from a tab's own labels.
  */
trait ProgrammingLanguageTab[-C] extends HtmlTabElement[C] {
  def language: ProgrammingLanguage

  override def tabKey: String = language.name

  override def caption(context: C): Signal[String] = Val(ProgrammingLanguageTab.name(language))

  override def icon: UiIcon = ProgrammingLanguageTab.icon(language)
}

object ProgrammingLanguageTab {
  def name(language: ProgrammingLanguage): String = if language == SnapLanguage then "Snap!" else language.name

  def icon(language: ProgrammingLanguage): UiIcon = language match {
    case Java => UiIcon.Java
    case Python => UiIcon.Python
    case SnapLanguage => UiIcon.Snap
    case JavaScript => UiIcon.JavaScript
    case EvaLanguage => UiIcon.Blocks
    case _ => UiIcon.Source
  }
}
