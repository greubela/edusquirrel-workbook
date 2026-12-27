package it.evadid.vm.blocks

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory

/** The colours block and control-flow drawings use ([[BlockPaints]] gives them their roles): five shades each of gray,
  * red, green, blue and yellow, darkest first, and Snap's category colours. The values live in `colors.css`, like every
  * colour; the client reads them where it draws ([[fromTokens]]).
  */
final case class BlockPalette(grayscale: Seq[RGBColor], reds: Seq[RGBColor], greens: Seq[RGBColor], blues: Seq[RGBColor],
    yellows: Seq[RGBColor], snapColors: Map[BlockCategory, RGBColor]) {

  /** Snap's colour of `category`. A custom category's colour is saved in its project, so without the project it is
    * Other's.
    */
  def snap(category: BlockCategory): RGBColor = category match {
    case BlockCategory.Custom(_) => snapColors(BlockCategory.Other)
    case builtIn => snapColors(builtIn)
  }
}

object BlockPalette {
  val shades: Int = 5

  /** The name of a shade's colour in `colors.css`, without `--color-`. */
  def shadeToken(hue: String, shade: Int): String = s"block-$hue-$shade"

  /** The name of a Snap category's colour in `colors.css`, without `--color-`. */
  def snapToken(category: BlockCategory): String = category match {
    case BlockCategory.Custom(_) => snapToken(BlockCategory.Other)
    case builtIn => s"snap-${builtIn.xml}"
  }

  /** The palette whose colour named `token` ([[shadeToken]], [[snapToken]]) is `color(token)`. */
  def fromTokens(color: String => RGBColor): BlockPalette = {
    def hue(name: String) = (0 until shades).map(shade => color(shadeToken(name, shade)))

    BlockPalette(hue("gray"), hue("red"), hue("green"), hue("blue"), hue("yellow"),
      BlockCategory.builtIn.map(category => category -> color(snapToken(category))).toMap)
  }
}
