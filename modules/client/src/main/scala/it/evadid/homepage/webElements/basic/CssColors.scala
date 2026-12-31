package it.evadid.homepage.webElements.basic

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.evacuation.shared.traits.graphic.EvacuationPalette
import it.evadid.vm.blocks.BlockPalette
import org.scalajs.dom


/** Colours of `colors.css` for drawings that cannot refer to its variables, such as an SVG drawn into an image. */
object CssColors {
  private val logger = ConsoleLogger("CssColors")

  /** The colours of block drawings as the page defines them. */
  def blockPalette: BlockPalette = BlockPalette.fromTokens(reader("color-"))

  /** The colours of evacuation drawings as the page defines them. */
  def evacuationPalette: EvacuationPalette = EvacuationPalette.fromTokens(reader("color-evacuation-"))

  /** The colours of the first `count` clusters as the page defines them. */
  def clusterColors(count: Int): Seq[RGBColor] = Seq.tabulate(count)(_.toString).map(reader("color-cluster-"))

  /** The colour `--<prefix><token>`; a missing or unreadable one draws black and is logged. */
  private def reader(prefix: String): String => RGBColor = {
    val style = dom.window.getComputedStyle(dom.document.documentElement)
    token => {
      val value = style.getPropertyValue(s"--$prefix$token").trim
      RGBColor.parse(value).getOrElse {
        logger.logWarn(s"colors.css defines no colour --$prefix$token (found '$value')")
        RGBColor.black
      }
    }
  }
}
