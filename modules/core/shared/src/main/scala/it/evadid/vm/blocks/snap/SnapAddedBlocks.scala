package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.vm.state.snap.SnapBlockCatalog
import it.evadid.vm.state.snap.SnapBlockCatalog.ExtraBlockSpec
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory

/** What the editor and the drawing of blocks add to the bundled Snap: TurtleStitch's stitch blocks (their labels,
  * default inputs and color taken from TurtleStitch) and those of [[SnapBlockCatalog]].
  */
object SnapAddedBlocks {
  /** TurtleStitch's category, which the bundled Snap lacks, with its color; the editor adds it to Snap's categories.
    * `--color-snap-embroidery` in `colors.css` repeats the color for blocks drawn without Snap, as CSS cannot read it.
    */
  val categories: Map[BlockCategory, RGBColor] = Map(BlockCategory.Embroidery -> RGBColor(0, 120, 0))

  /** TurtleStitch's stitch blocks by selector, which the bundled Snap lacks. The editor injects them so that TurtleStitch
    * projects, such as those the embroidery workbook shows, display them; no palette offers them, as the bundled Snap
    * cannot run them. Snap's translations of their labels are in its language files.
    */
  val stitches: Seq[(String, ExtraBlockSpec)] = {
    def stitch(selector: String, spec: String, defaults: ujson.Value*) =
      selector -> ExtraBlockSpec(spec, BlockCategory.Embroidery.xml, defaults)
    List(
      stitch("stopRunning", "stop running"),
      stitch("runningStitch", "running stitch by %n steps", 10),
      stitch("beanStitch", "triple run by %n", 10),
      stitch("crossStitch", "cross stitch in %n by %n center %b", 10, 10, true),
      stitch("zigzagStitch", "zigzag with density %n width %n center %b", 20, 20, true),
      stitch("ZStitch", "Z-stitch with density %n width %n center %b", 20, 10, true),
      stitch("satinStitch", "satin stitch with width %n center %b", 20, true),
      stitch("tatamiStitch", "tatami stitch width %n interval %n center %b", 100, 40, true),
      stitch("tieStitch", "tie stitch"),
      stitch("jumpStitch", "jump stitch %b", true),
      stitch("trimStitch", "trim"))
  }

  /** Every block the editor injects by selector: [[SnapBlockCatalog.ExtraPrimitives]] and [[stitches]]. */
  val all: Seq[(String, ExtraBlockSpec)] =
    SnapBlockCatalog.ExtraPrimitives.flatMap(primitive => primitive.extraSpec.map(primitive.snapSelector -> _)) ++ stitches
}
