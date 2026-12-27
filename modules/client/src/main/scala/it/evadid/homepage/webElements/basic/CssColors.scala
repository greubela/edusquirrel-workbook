package it.evadid.homepage.webElements.basic

import it.evadid.core.datastructures.color.{RGBColor, WebColor}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.vm.blocks.BlockPalette
import org.scalajs.dom

import scala.util.Try

/** Colours of `colors.css` for drawings that cannot refer to its variables, such as an SVG drawn into an image. */
object CssColors {
  private val logger = ConsoleLogger("CssColors")

  /** The colours of block drawings as the page defines them; a missing or unreadable one draws black and is logged. */
  def blockPalette: BlockPalette = {
    val style = dom.window.getComputedStyle(dom.document.documentElement)
    BlockPalette.fromTokens { token =>
      val value = style.getPropertyValue(s"--color-$token").trim
      Try(WebColor(value)).getOrElse {
        logger.logWarn(s"colors.css defines no colour --color-$token (found '$value')")
        RGBColor.black
      }
    }
  }
}
