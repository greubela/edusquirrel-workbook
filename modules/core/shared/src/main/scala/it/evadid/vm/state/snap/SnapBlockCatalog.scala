package it.evadid.vm.state.snap

import it.evadid.vm.execution.turtle.{SnapTurtleBlock, TurtleOperation, TurtleOperations}
import it.evadid.core.datastructures.language.AppLanguage.{English, German}
import it.evadid.vm.modules.RobotFunctionality

import it.evadid.core.datastructures.color.RGBColor
import upickle.default.ReadWriter
import upickle.implicits.key

/** Snap's palette of blocks that programs share with the other languages: the turtle's motion and pen blocks, derived
  * from the turtle register ([[TurtleOperations]]), plus the control blocks `receiveGo`/`doWait` and library blocks
  * without turtle semantics: each block's selector, palette tab and slot kinds. What a block means is the intrinsic
  * table's ([[it.evadid.vm.conversion.intrinsics.IntrinsicSpellings]]).
  */
object SnapBlockCatalog {

  enum PaletteTab derives ReadWriter:
    @key("Motion") case Motion
    @key("Pen") case Pen
    @key("Control") case Control
    @key("Operators") case Operators
    @key("Variables") case Variables
    @key("Other") case Other

    /** The Snap category of the tab's blocks. */
    def category: SnapVocabulary.BlockCategory = SnapVocabulary.BlockCategory.fromXml(toString.toLowerCase)

  enum SnapInputKind derives ReadWriter:
    @key("Numeric") case Numeric
    @key("String") case String
    @key("Bool") case Bool
    @key("Color") case Color

  /** A block the editor injects: its label, Snap category, default inputs, Snap block type (`command`, `predicate`) and
    * its label in other Snap languages (by Snap's language code, `de`), which the editor adds to Snap's dictionary.
    */
  final case class ExtraBlockSpec(
      spec: String,
      category: String,
      defaults: Seq[ujson.Value] = Nil,
      blockType: String = "command",
      translations: Map[String, String] = Map.empty
  ) derives upickle.default.ReadWriter {
    require(defaults.forall {
      case ujson.Num(value) => value.isFinite
      case _: ujson.Str | _: ujson.Bool => true
      case _ => false
    }, "Snap defaults must be finite JSON numbers, strings or booleans")
  }

  /** A palette block and, for a turtle block, its `operation`.
    *
    * @param extraSpec the block vanilla Snap lacks (no `SpriteMorph.blocks` entry: circle, home, backward), which
    *                  the editor injects
    */
  final case class Primitive(
      snapSelector: String,
      tab: PaletteTab,
      inputKinds: Seq[SnapInputKind],
      extraSpec: Option[ExtraBlockSpec] = None,
      operation: Option[TurtleOperation] = None
  ) {
    def arity: Int = inputKinds.size
  }

  private def turtle(operation: TurtleOperation, block: SnapTurtleBlock): Primitive =
    Primitive(block.selector, block.tab, block.inputKinds, block.injected, Some(operation))

  /** The order of the turtle blocks in Snap's palette. */
  private val paletteOrder: Seq[String] = Seq("forward", "turn", "turnLeft", "gotoXY", "setHeading", "setXPosition",
    "setYPosition", "xPosition", "yPosition", "backward", "home", "circle", "clear", "down", "up", "setColor", "setSize")

  private val control: Seq[Primitive] = List(
    Primitive("receiveGo", PaletteTab.Control, Nil),
    Primitive("doWait", PaletteTab.Control, List(SnapInputKind.Numeric)))

  /** The palette blocks: the control blocks and every turtle operation's block. */
  val Primitives: Seq[Primitive] = control ++ TurtleOperations.operations
    .flatMap(operation => operation.snap.map(turtle(operation, _)))
    .sortBy(primitive => paletteOrder.indexOf(primitive.snapSelector))

  /** Library blocks with a shared intrinsic but no turtle semantics: printing becomes Snap's `say`
    * bubble, printing to the error stream its `think` bubble and `fetch_text` its `url` reporter; each robot operation is
    * a block of its own, which the editor injects (commands in Motion, queries as predicates in Sensing). They take no
    * part in the turtle palette.
    */
  val LibraryPrimitives: Seq[Primitive] = List(
    Primitive("bubble", PaletteTab.Other, List(SnapInputKind.String)),
    Primitive("doThink", PaletteTab.Other, List(SnapInputKind.String)),
    Primitive("reportURL", PaletteTab.Other, List(SnapInputKind.String))
  ) ++ RobotFunctionality.operations.map(operation => Primitive(operation.snapSelector, PaletteTab.Other, Nil,
    Some(ExtraBlockSpec(operation.snapSpec(English), if operation.result.isEmpty then "motion" else "sensing",
      blockType = if operation.result.isEmpty then "command" else "predicate", translations = Map("de" -> operation.snapSpec(German))))))

  private val SnapBlocks: Seq[Primitive] = Primitives ++ LibraryPrimitives

  /** The blocks vanilla Snap lacks, which the editor injects. */
  val ExtraPrimitives: Seq[Primitive] = SnapBlocks.filter(_.extraSpec.nonEmpty)

  /** TurtleStitch's category, which the bundled Snap lacks, with its color; the editor adds it to Snap's categories.
    * `--color-snap-embroidery` in `colors.css` repeats the color for blocks drawn without Snap, as CSS cannot read it.
    */
  val ExtraCategories: Map[SnapVocabulary.BlockCategory, RGBColor] = Map(SnapVocabulary.BlockCategory.Embroidery -> RGBColor(0, 120, 0))

  /** TurtleStitch's stitch blocks by selector, which the bundled Snap lacks. The editor injects them so that TurtleStitch
    * projects, such as those the embroidery workbook shows, display them; no palette offers them, as the bundled Snap
    * cannot run them. Snap's translations of their labels are in its language files.
    */
  val StitchBlocks: Seq[(String, ExtraBlockSpec)] = {
    def stitch(selector: String, spec: String, defaults: ujson.Value*) =
      selector -> ExtraBlockSpec(spec, SnapVocabulary.BlockCategory.Embroidery.xml, defaults)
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

  /** Every block the editor injects by selector: [[ExtraPrimitives]] and [[StitchBlocks]]. */
  val InjectedBlocks: Seq[(String, ExtraBlockSpec)] =
    ExtraPrimitives.flatMap(primitive => primitive.extraSpec.map(primitive.snapSelector -> _)) ++ StitchBlocks

  /** Snap's `change x by` and `change y by`, which the turtle API has no command for: they read as setting the
    * coordinate to itself plus the amount (`setx(xcor() + dx)`), and the writer shows that form as the block again.
    * Each maps to the selectors of its setting command and of its coordinate reporter.
    */
  val RelativeMoves: Map[String, (String, String)] = Map(
    "changeXPosition" -> ("setXPosition", "xPosition"),
    "changeYPosition" -> ("setYPosition", "yPosition"))

  val AllowedSnapSelectors: Set[String] =
    SnapBlocks.map(_.snapSelector).toSet ++ RelativeMoves.keySet

  val primitiveBySnapSelector: Map[String, Primitive] =
    SnapBlocks.map(p => p.snapSelector -> p).toMap

  def primitivesForTab(tab: PaletteTab): Seq[Primitive] =
    Primitives.filter(_.tab == tab)

  def inputKindsForSelector(selector: String): Seq[SnapInputKind] =
    primitiveBySnapSelector.get(selector).map(_.inputKinds).getOrElse(Nil)
}
