package it.evadid.homepage.workbook.htmlRenderer.structureRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.{HtmlRenderFactory, HtmlWorkbookElement}
import it.evadid.workbook.elements.structure.LevelVariants

/** A task offered per level ([[LevelVariants]]): every variant is rendered once and only the chosen level's is shown,
  * so that switching levels back shows a variant as it was.
  */
object HtmlLevelVariantsRenderer extends HtmlRenderFactory[LevelVariants] {
  override def renderAppElement(fullInfo: FullInfo, variants: LevelVariants): HtmlWorkbookElement[LevelVariants, HtmlAppElement] = {
    val element = div(
      cls := "level-variants",
      dataAttr("element-id") := variants.elementId.text,
      variants.variants.map(variant => div(
        cls := "level-variant",
        dataAttr("level") := variant.level.toString,
        display <-- fullInfo.signals.level.map(level => if variants.variant(level) eq variant.element then "" else "none"),
        HtmlRenderFactory.render(fullInfo, variant.element).getDomElement()
      ))
    )
    HtmlWorkbookElement[LevelVariants, HtmlAppElement](variants, HtmlAppElement(element))
  }
}
