package it.evadid.vm.blocks

import it.evadid.core.datastructures.color.AppColor
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory

/** The colours block and control-flow drawings use ([[BlockPaints]] gives them their roles): five shades each of gray,
  * red, green, blue and yellow, darkest first, and Snap's category colours. The values live in `colors.css`, like every
  * colour; the client reads them where it draws ([[fromTokens]] with the names of [[tokens]]).
  */
final case class BlockPalette(grayscale: Seq[AppColor], reds: Seq[AppColor], greens: Seq[AppColor], blues: Seq[AppColor],
    yellows: Seq[AppColor], snapColors: Map[BlockCategory, AppColor]) {

  /** Snap's colour of `category`. A custom category's colour is saved in its project, so without the project it is
    * Other's.
    */
  def snap(category: BlockCategory): AppColor = category match {
    case BlockCategory.Custom(_) => snapColors(BlockCategory.Other)
    case builtIn => snapColors(builtIn)
  }
}

object BlockPalette {
  val shades: Int = 5
  private val hues = List("gray", "red", "green", "blue", "yellow")

  /** The name of a shade's colour in `colors.css`, without `--color-`. */
  def shadeToken(hue: String, shade: Int): String = s"block-$hue-$shade"

  /** The name of a Snap category's colour in `colors.css`, without `--color-`. */
  def snapToken(category: BlockCategory): String = category match {
    case BlockCategory.Custom(_) => snapToken(BlockCategory.Other)
    case builtIn => s"snap-${builtIn.xml}"
  }

  /** Every colour's name, for a reader that checks they are all defined. */
  val tokens: Seq[String] =
    hues.flatMap(hue => (0 until shades).map(shadeToken(hue, _))) ++ BlockCategory.builtIn.map(snapToken)

  /** The palette whose colour named `token` (one of [[tokens]]) is `color(token)`. */
  def fromTokens(color: String => AppColor): BlockPalette = {
    def hue(name: String) = (0 until shades).map(shade => color(shadeToken(name, shade)))
    BlockPalette(hue("gray"), hue("red"), hue("green"), hue("blue"), hue("yellow"),
      BlockCategory.builtIn.map(category => category -> color(snapToken(category))).toMap)
  }
}
