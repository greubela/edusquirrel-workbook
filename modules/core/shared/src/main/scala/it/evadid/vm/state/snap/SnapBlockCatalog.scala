package it.evadid.vm.state.snap

import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules

import it.evadid.vm.modules.turtle.{SnapTurtleBlock, TurtleOperation, TurtleOperations}

import upickle.default.ReadWriter
import upickle.implicits.key

/** Snap's blocks that programs share with the other languages: the turtle's motion and pen blocks, derived from the
  * turtle register ([[TurtleOperations]]), plus the control blocks `receiveGo`/`doWait` and library blocks without
  * turtle semantics. Each maps its selector to the names a Python call may use, so Apply in the Python overlay and
  * Snap XML stay aligned.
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

  final case class ExtraBlockSpec(
      spec: String,
      category: String,
      defaults: Seq[ujson.Value] = Nil
  ) derives upickle.default.ReadWriter {
    require(defaults.forall {
      case ujson.Num(value) => value.isFinite
      case _: ujson.Str | _: ujson.Bool => true
      case _ => false
    }, "Snap defaults must be finite JSON numbers, strings or booleans")
  }

  /** A block with the names a Python call of it may use (`pythonName` first) and, for a turtle block, its
    * `operation`.
    *
    * @param extraSpec the block vanilla Snap lacks (no `SpriteMorph.blocks` entry: circle, home, backward), which
    *                  the editor injects
    */
  final case class Primitive(
      snapSelector: String,
      pythonName: String,
      aliases: Seq[String],
      tab: PaletteTab,
      inputKinds: Seq[SnapInputKind],
      extraSpec: Option[ExtraBlockSpec] = None,
      operation: Option[TurtleOperation] = None
  ) {
    def allPythonNames: Seq[String] = pythonName +: aliases

    def arity: Int = inputKinds.size

    /** The command a call records in a unit test's drawing: its turtle operation's Python name, else its own. */
    def command: String = operation.fold(pythonName)(_.python)
  }

  private def turtle(operation: TurtleOperation, block: SnapTurtleBlock): Primitive =
    Primitive(block.selector, block.name, (operation.name +: (operation.aliases ++ operation.pythonName)).distinct.filterNot(_ == block.name),
      block.tab, block.inputKinds, block.injected, Some(operation))

  /** The order of the turtle blocks in Snap's palette. */
  private val paletteOrder: Seq[String] = Seq("forward", "turn", "turnLeft", "gotoXY", "setHeading", "setXPosition",
    "setYPosition", "xPosition", "yPosition", "backward", "home", "circle", "clear", "down", "up", "setColor", "setSize")

  private val control: Seq[Primitive] = List(
    Primitive("receiveGo", "receive_go", Nil, PaletteTab.Control, Nil),
    Primitive("doWait", "do_wait", Nil, PaletteTab.Control, List(SnapInputKind.Numeric)))

  /** The palette blocks: the control blocks and every turtle operation's block. */
  val Primitives: Seq[Primitive] = control ++ TurtleOperations.operations
    .flatMap(operation => operation.snap.map(turtle(operation, _)))
    .sortBy(primitive => paletteOrder.indexOf(primitive.snapSelector))

  /** Library blocks with a shared intrinsic but no turtle semantics: printing becomes Snap's `say`
    * bubble, printing to the error stream its `think` bubble and `fetch_text` its `url` reporter. They map selectors and names like turtle primitives,
    * but take no part in the turtle palette or in turtle command observation.
    */
  val LibraryPrimitives: Seq[Primitive] = List(
    Primitive("bubble", "print", List("println"), PaletteTab.Other, List(SnapInputKind.String)),
    Primitive("doThink", "print_to_err", Nil, PaletteTab.Other, List(SnapInputKind.String)),
    Primitive("reportURL", "fetch_text", Nil, PaletteTab.Other, List(SnapInputKind.String))
  )

  private val SnapBlocks: Seq[Primitive] = Primitives ++ LibraryPrimitives

  val ExtraPrimitives: Seq[Primitive] = Primitives.filter(_.extraSpec.nonEmpty)

  val AllowedPythonNames: Set[String] =
    Primitives.flatMap(_.allPythonNames).toSet

  /** Snap's `change x by` and `change y by`, which the turtle API has no command for: they read as setting the
    * coordinate to itself plus the amount (`setx(xcor() + dx)`), and the writer shows that form as the block again.
    * Each maps to the selectors of its setting command and of its coordinate reporter.
    */
  val RelativeMoves: Map[String, (String, String)] = Map(
    "changeXPosition" -> ("setXPosition", "xPosition"),
    "changeYPosition" -> ("setYPosition", "yPosition"))

  val AllowedSnapSelectors: Set[String] =
    SnapBlocks.map(_.snapSelector).toSet ++ RelativeMoves.keySet

  val snapSelectorByPythonName: Map[String, String] =
    SnapBlocks.flatMap { primitive =>
      primitive.allPythonNames.map(_ -> primitive.snapSelector)
    }.toMap

  val pythonNameBySnapSelector: Map[String, String] =
    SnapBlocks.map(p => p.snapSelector -> p.pythonName).toMap

  val primitiveBySnapSelector: Map[String, Primitive] =
    SnapBlocks.map(p => p.snapSelector -> p).toMap

  val primitiveByPythonName: Map[String, Primitive] =
    SnapBlocks.flatMap { primitive =>
      primitive.allPythonNames.map(_ -> primitive)
    }.toMap

  def primitivesForTab(tab: PaletteTab): Seq[Primitive] =
    Primitives.filter(_.tab == tab)

  def inputKindsForSelector(selector: String): Seq[SnapInputKind] =
    primitiveBySnapSelector.get(selector).map(_.inputKinds).getOrElse(Nil)

  def canonicalPythonName(snapSelectorOrSpec: String): String =
    pythonNameBySnapSelector.getOrElse(
      snapSelectorOrSpec,
      if snapSelectorOrSpec.contains("%") || snapSelectorOrSpec.contains(" ") then
        pythonNameFromCustomSpec(snapSelectorOrSpec)
      else snapSelectorOrSpec
    )

  /**
    * Python function name for a Snap block spec: every label word joined by `_`. A dot inside a word stays: `Main.main`
    * is a static method of the class `Main` ([[it.evadid.vm.conversion.snapexpression.SnapStaticMembers]]).
    *
    * All words are needed, not just the first: `draw square %size` and
    * `draw circle %radius` would otherwise both become `draw` and collapse into one
    * Python function.
    */
  def pythonNameFromCustomSpec(spec: String): String = {
    val words = SnapCustomBlockRules
      .parseSpec(spec)
      .filterNot(part => part.startsWith("%") && part.length > 1)
      .map(word => word.filter(ch => ch.isLetterOrDigit || ch == '_' || ch == '.').split('.').filter(_.nonEmpty).mkString("."))
      .filter(_.nonEmpty)
    if words.isEmpty then "custom"
    else
      val joined = words.mkString("_")
      if joined.head.isDigit then s"_$joined" else joined
  }

  /**
    * Definition spec for a block Python declares itself: label word plus one
    * `%inputName` per parameter. Snap stores parameter *names* in the definition
    * spec and their declared types only in `<inputs>`.
    */

  /** A new custom block's spec: the function's name as label words (`draw_square` → `draw square`), the inverse of
    * reading a Snap label as a function name, then its slots.
    */
  def customBlockSemanticSpec(pythonName: String, inputNames: Seq[String]): String =
    pythonName.split('_').filter(_.nonEmpty).mkString(" ") + uniqueSlotNames(inputNames).map(name => s" %$name").mkString

  def inputNamesFromSpec(spec: String): Seq[String] =
    SnapCustomBlockRules.slotNames(spec)

  def slotNameFromPython(name: String): String = {
    val trimmed = name.trim
    if trimmed.nonEmpty && !trimmed.exists(ch => ch.isWhitespace || ch == '%') then trimmed
    else "n"
  }

  /** Valid slot names, numbering repeats from 2 (`n`, `n2`, ...) while skipping names already taken. */
  def uniqueSlotNames(names: Seq[String]): Seq[String] =
    names.foldLeft((Vector.empty[String], Set.empty[String])) { case ((unique, used), raw) =>
      val base = slotNameFromPython(raw)
      val name = if !used(base) then base else Iterator.from(2).map(i => s"$base$i").find(!used(_)).get
      (unique :+ name, used + name)
    }._1

  def arityFromSpec(spec: String): Int =
    SnapCustomBlockRules.slotNames(spec).size

  def validateCallArity(pythonName: String, actual: Int): Option[String] =
    primitiveByPythonName.get(pythonName).flatMap { primitive =>
      if primitive.arity == actual then None
      else Some(s"$pythonName expects ${primitive.arity} argument(s), got $actual")
    }
}
