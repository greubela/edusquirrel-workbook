package it.evadid.homepage.webElements.workbookEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, ModalDialog, UiIcon}
import it.evadid.homepage.webElements.workbookEditor.WorkbookEditorState.Labels
import it.evadid.workbook.authoring.{ElementTemplate, InsertionSlot, TemplateCategory, WorkbookStructure}

/** The dialog of templates that an "add" field opens, after Moodle's "Add an activity or resource": a search, tabs by
  * kind and a tile per template; templates not allowed at the slot are greyed out. The bar below describes the
  * template under the pointer. A click adds the element and selects it.
  */
final case class TemplateDialog(fullInfo: FullInfo, state: WorkbookEditorState, slot: InsertionSlot) {
  private def textOf(key: String): Signal[String] = fullInfo.signals.textSignal(Labels(key))

  private val search = Var("")
  private val described = Var(Option.empty[ElementTemplate])

  private def icon(template: ElementTemplate): UiIcon = template.key match {
    case ElementTemplate.BoxKey => UiIcon.Task
    case "Collapsible" => UiIcon.Chevron
    case "Text" => UiIcon.Outline
    case "Image" => UiIcon.Image
    case "Code" => UiIcon.Source
    case "Choice" => UiIcon.GradingCorrect
    case "TextAnswer" => UiIcon.Edit
    case "Programming" => UiIcon.Run
    case _ => UiIcon.Info
  }

  private val parent = WorkbookStructure.find(state.history.now().present.workbook, slot.parentId).map(_._1)

  private def tile(template: ElementTemplate): Element = {
    val allowed = parent.exists(template.allowedIn)
    val caption = fullInfo.signals.textSignal(Labels.template(template))
    button(
      typ := "button", cls := "workbook-editor__tile", cls := s"workbook-editor__tile--${template.category.toString.toLowerCase}",
      disabled := !allowed,
      span(cls := "workbook-editor__tile-icon", icon(template).element),
      span(cls := "workbook-editor__tile-caption", child.text <-- caption),
      display <-- search.signal.combineWith(caption).map((query, text) => if text.toLowerCase.contains(query.trim.toLowerCase) then "" else "none"),
      onMouseEnter --> (_ => described.set(Some(template))),
      onFocus --> (_ => described.set(Some(template))),
      onClick --> (_ => state.insert(slot, template)))
  }

  private def tiles(category: Option[TemplateCategory]): Element = div(cls := "workbook-editor__tiles",
    ElementTemplate.all.filter(template => category.forall(_ == template.category)).map(tile))

  private case class CategoryTab(category: Option[TemplateCategory]) extends HtmlTabElement[Unit] {
    override def tabKey: String = category.fold("All")(_.toString)

    override def caption(context: Unit): Signal[String] = textOf(s"Category-$tabKey")

    override def icon: UiIcon = category match {
      case None => UiIcon.Outline
      case Some(TemplateCategory.Structure) => UiIcon.Task
      case Some(TemplateCategory.Display) => UiIcon.Source
      case Some(TemplateCategory.Interaction) => UiIcon.Run
    }

    override def content(context: Unit): HtmlAppElement = HtmlAppElement(tiles(category))
  }

  private val categoryTabs = CategoryTab(None) +: TemplateCategory.values.toSeq.map(category => CategoryTab(Some(category)))
  private val chosenTab = Var(categoryTabs.head)
  private val tabbed = new HtmlTabbedElement[Unit, CategoryTab](Val(categoryTabs), (), chosenTab.signal.map(Some(_)), chosenTab.set,
    textOf("Categories"))

  private def close(): Unit = state.dialog.set(None)

  val element: Element = dialogTag(
    cls := "workbook-editor__dialog",
    ModalDialog.whileMounted(() => close()),
    div(cls := "workbook-editor__dialog-head",
      h2(child.text <-- textOf("AddElement")),
      button(typ := "button", cls := "workbook-editor__button", aria.label <-- textOf("Close"), UiIcon.Close.element, onClick --> (_ => close()))),
    input(typ := "search", cls := "workbook-editor__input workbook-editor__search", placeholder <-- textOf("Search"),
      controlled(value <-- search.signal, onInput.mapToValue --> search.writer)),
    tabbed.element(root = Seq(cls := "workbook-editor__dialog-tabs")),
    div(cls := "workbook-editor__dialog-info",
      child <-- described.signal.map(_.fold(span(child.text <-- textOf("ChooseTemplate"))) { template =>
        span(b(child.text <-- fullInfo.signals.textSignal(Labels.template(template))), " · ",
          child.text <-- fullInfo.signals.textSignal(Labels.templateInfo(template)))
      }))
  )
}
