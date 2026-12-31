package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.facades.Snap.IDEMorph
import it.evadid.facades.{SnapJs, SnapPrototypePatch}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

import SnapDefinitionTable.{Place, Size}
import SnapProjectRuntime.customBlockDefinitions

/** Shows a Snap project's functions (custom block definitions) as tiles in its scripting area, beside `main` (the
  * green-flag scripts), as a table read row by row ([[SnapDefinitionTable]]); loose scripts lie in the storage area
  * below it. A tile is a definition's prototype hat with a copy of its body, as Snap's block editor shows it, so
  * students edit functions where they see the program, not in a dialog.
  *
  * Tiles are only a view: the project keeps Snap's own definitions, which [[settle]] updates from edited tiles through
  * Snap's own `BlockEditorMorph.updateDefinition`, and the table's positions are derived, never saved. The scripting
  * area itself is the tiles' state: whether a tile is folded is the kind of morph it is, and the storage divider's
  * place is where the storage area was last put.
  *
  * In the live editor (`editable`) tiles fold and unfold by their toggles, `main` and the first [[OpenWhenShown]]
  * tiles open when a project is shown and a function added later opens at once. Snap's block editor dialog no longer
  * opens for a shown function: "edit…" and new blocks reveal its tile instead. Neither tiles nor `main` can be
  * dragged; loose scripts move freely within the storage area. Previews show every tile open, without toggles, and
  * every script in one column: `main`, the functions, then the loose scripts.
  */
private[snap] object SnapDefinitionTiles:
  /** Tiles open when a project is shown in the live editor; later ones are folded. */
  val OpenWhenShown = 6

  private val TileKey = "eduDefinitionTile"
  private val FoldedKey = "eduFoldedTile"
  private val ToggleKey = "eduTileToggle"
  private val DividerKey = "eduStorageDivider"
  private val RevealKey = "eduRevealDefinition"
  private val PatchKey = "definitionTiles"
  private val ToggleWidth = 18.0

  /** Keeps tiles out of the saved project and lets an IDE showing tiles reveal a definition's tile where Snap would
    * open its block editor dialog. Both patches change nothing for projects without tiles. Idempotent.
    */
  def install(): Unit =
    val scripts = constructor("ScriptsMorph")
    val editor = constructor("BlockEditorMorph")
    if !SnapJs.isAbsent(scripts) && !SnapJs.isAbsent(editor) then
      SnapPrototypePatch.wrap(scripts.selectDynamic("prototype"), "toXML", PatchKey)(original =>
        ((self: js.Dynamic, serializer: js.Any) => {
          val children = self.selectDynamic("children")
          self.updateDynamic("children")(children.asInstanceOf[js.Array[js.Dynamic]].filterNot(isTile))
          try original.applyDynamic("call")(self, serializer)
          finally self.updateDynamic("children")(children)
        }): js.ThisFunction1[js.Dynamic, js.Any, js.Any])
      SnapPrototypePatch.wrap(editor.selectDynamic("prototype"), "popUp", PatchKey)(original =>
        ((self: js.Dynamic) => {
          val revealed = for
            target <- SnapJs.present(self.selectDynamic("target"))
            ide <- SnapJs.present(target.applyDynamic("parentThatIsA")(constructor("IDE_Morph")))
            reveal <- SnapJs.present(ide.selectDynamic(RevealKey))
          yield reveal.applyDynamic("call")(null, self.selectDynamic("definition")).asInstanceOf[Boolean]
          if !revealed.contains(true) then original.applyDynamic("call")(self)
          ()
        }): js.ThisFunction0[js.Dynamic, Unit])

  /** Shows the functions of the project `ide` just opened as tiles and arranges the scripting area from its top left.
    * Answers the open tiles' hats in definition order.
    */
  def show(ide: IDEMorph, editable: Boolean): Vector[js.Dynamic] =
    val scripts = scriptsOf(ide)
    children(scripts).filter(morph => isTile(morph) || isToggle(morph) || isDivider(morph)).foreach(_.destroy())
    shownDefinitions(ide).zipWithIndex.foreach((definition, index) => addTile(scripts, definition, open = !editable || index < OpenWhenShown, editable))
    if editable then
      ide.asInstanceOf[js.Dynamic].updateDynamic(RevealKey)(((definition: js.Dynamic) => reveal(ide, definition)): js.Function1[js.Dynamic, Boolean])
    arrange(ide, fromTop = true, preview = !editable)
    tiles(scripts).filterNot(isFolded)

  /** Writes edited tiles into their definitions, gives added definitions open tiles, removes the tiles of deleted ones
    * and arranges the scripting area again; while something is being dragged, it only writes the edits.
    */
  def settle(ide: IDEMorph): Unit =
    val scripts = scriptsOf(ide)
    if !SnapJs.isAbsent(scripts) && isShowingTiles(ide) then
      tiles(scripts).filterNot(isFolded).foreach(commit(ide, _))
      if !dragging(ide) then
        val definitions = shownDefinitions(ide)
        tiles(scripts).filterNot(tile => definitions.exists(_ eq definitionOf(tile))).foreach(removeTile(scripts, _))
        definitions.filterNot(definition => tiles(scripts).exists(tile => definitionOf(tile) eq definition))
          .foreach(addTile(scripts, _, open = true, editable = true))
        arrange(ide, fromTop = false)

  private def isShowingTiles(ide: IDEMorph): Boolean = !SnapJs.isAbsent(ide.asInstanceOf[js.Dynamic].selectDynamic(RevealKey))

  /** Snap's block editor dialog was asked for `definition`: unfold and show its tile instead; false without one (e.g.
    * a primitive's definition), so the dialog opens. */
  private def reveal(ide: IDEMorph, definition: js.Dynamic): Boolean =
    settle(ide)
    val scripts = scriptsOf(ide)
    tiles(scripts).find(tile => definitionOf(tile) eq definition).fold(false) { tile =>
      val shown = if isFolded(tile) then toggle(ide, tile) else tile
      shown.applyDynamic("scrollIntoView")()
      true
    }

  /** The definitions shown as functions, in the project's order: global ones, then the sprite's own; Snap's hidden
    * helpers (such as the writer's intrinsic helpers) are not the program's functions. */
  private def shownDefinitions(ide: IDEMorph): Vector[js.Dynamic] =
    customBlockDefinitions(ide).toVector.filterNot(definition => truthy(definition.selectDynamic("isHelper")))

  private def addTile(scripts: js.Dynamic, definition: js.Dynamic, open: Boolean, editable: Boolean): js.Dynamic =
    val tile = if open then openTile(definition) else foldedTile(definition)
    scripts.applyDynamic("add")(tile)
    if editable then scripts.applyDynamic("add")(toggleOf(definition, open))
    tile

  private def removeTile(scripts: js.Dynamic, tile: js.Dynamic): Unit =
    children(scripts).filter(morph => isToggle(morph) && (morph.selectDynamic(ToggleKey) eq definitionOf(tile))).foreach(_.destroy())
    tile.destroy()

  /** The definition's prototype hat with a copy of its body. It cannot be dragged: its place is the table's. */
  private def openTile(definition: js.Dynamic): js.Dynamic =
    val hat = hatOf(definition)
    hat.updateDynamic(TileKey)(true)
    pinned(hat)

  /** The definition's prototype hat alone, as a template (nothing attaches to it); a click unfolds it. */
  private def foldedTile(definition: js.Dynamic): js.Dynamic =
    val hat = js.Dynamic.newInstance(constructor("PrototypeHatBlockMorph"))(definition)
    hat.updateDynamic(TileKey)(true)
    hat.updateDynamic(FoldedKey)(true)
    hat.updateDynamic("isTemplate")(true)
    val unfold: js.ThisFunction0[js.Dynamic, Unit] = (_: js.Dynamic) => toggleIn(hat)
    hat.updateDynamic("mouseClickLeft")(unfold)
    hat.applyDynamic("parts")().asInstanceOf[js.Array[js.Dynamic]].headOption.foreach(_.updateDynamic("mouseClickLeft")(unfold))
    pinned(hat)

  /** The definition as Snap's block editor shows it: its prototype hat followed by a copy of its body. */
  private def hatOf(definition: js.Dynamic): js.Dynamic =
    val hat = js.Dynamic.newInstance(constructor("PrototypeHatBlockMorph"))(definition)
    SnapJs.present(definition.selectDynamic("body")).flatMap(body => SnapJs.present(body.selectDynamic("expression")))
      .foreach(expression => hat.applyDynamic("nextBlock")(expression.applyDynamic("fullCopy")()))
    // The body's custom blocks were drawn when the project loaded; show them in their definitions' current colors.
    hat.applyDynamic("allChildren")().asInstanceOf[js.Array[js.Dynamic]]
      .filter(block => truthy(block.selectDynamic("isCustomBlock")) && !truthy(block.selectDynamic("isPrototype")))
      .foreach(_.applyDynamic("refresh")())
    hat

  /** ▾ folds an open tile, ▸ unfolds a folded one. */
  private def toggleOf(definition: js.Dynamic, open: Boolean): js.Dynamic =
    val label = js.Dynamic.newInstance(constructor("StringMorph"))(
      if open then "▾" else "▸", 15, null, true, false, false, null, null, js.Dynamic.newInstance(constructor("Color"))(190, 190, 190))
    label.updateDynamic(ToggleKey)(definition)
    label.updateDynamic("mouseClickLeft")(((self: js.Dynamic) =>
      SnapJs.present(self.selectDynamic("parent")).flatMap(scripts =>
        tiles(scripts).find(tile => definitionOf(tile) eq self.selectDynamic(ToggleKey))).foreach(toggleIn)): js.ThisFunction0[js.Dynamic, Unit])
    pinned(label)

  /** Toggles `tile` in the IDE showing it. */
  private def toggleIn(tile: js.Dynamic): Unit =
    SnapJs.present(tile.applyDynamic("parentThatIsA")(constructor("IDE_Morph")))
      .foreach(ide => toggle(ide.asInstanceOf[IDEMorph], tile))

  /** Folds an open tile (after writing its edits into the definition) or unfolds a folded one, and arranges the
    * scripting area; answers the tile now shown. */
  private def toggle(ide: IDEMorph, tile: js.Dynamic): js.Dynamic =
    val scripts = scriptsOf(ide)
    val definition = definitionOf(tile)
    if !isFolded(tile) then commit(ide, tile)
    removeTile(scripts, tile)
    val shown = addTile(scripts, definition, open = isFolded(tile), editable = true)
    arrange(ide, fromTop = false)
    shown

  /** Writes an open tile's edits (prototype, block variables, body) into its definition the way Snap's block editor
    * does on OK, through a block editor without a dialog; an unchanged tile writes nothing, so Snap does not refresh
    * its palette for nothing. */
  private def commit(ide: IDEMorph, hat: js.Dynamic): Unit =
    if edited(ide, hat) then
      val definition = definitionOf(hat)
      val editor = js.Dynamic.global.selectDynamic("Object").applyDynamic("create")(constructor("BlockEditorMorph").selectDynamic("prototype"))
      editor.updateDynamic("definition")(definition)
      editor.updateDynamic("target")(ide.currentSprite.asInstanceOf[js.Dynamic])
      editor.updateDynamic("translations")(definition.applyDynamic("translationsAsText")())
      editor.updateDynamic("bounds")(SnapJs.present(definition.selectDynamic("editorDimensions"))
        .getOrElse(js.Dynamic.newInstance(constructor("Rectangle"))(0, 0, 0, 0)))
      editor.updateDynamic("body")(js.Dynamic.literal(contents = js.Dynamic.literal(
        children = js.Array(hat), position = (() => hat.applyDynamic("position")()): js.Function0[js.Any])))
      editor.applyDynamic("updateDefinition")()

  /** Whether the tile shows something else than its definition holds: it is compared with a fresh tile of the
    * definition, as Snap spells a prototype's parts differently from the definition (`%'x'` for `%x`). */
  private def edited(ide: IDEMorph, hat: js.Dynamic): Boolean =
    val fresh = hatOf(definitionOf(hat))
    try shownAs(ide, hat) != shownAs(ide, fresh)
    finally fresh.destroy()

  /** What a tile shows of its definition: prototype, slots, block variables, category, type and body. */
  private def shownAs(ide: IDEMorph, hat: js.Dynamic): String =
    val prototype = hat.applyDynamic("parts")().asInstanceOf[js.Array[js.Dynamic]](0)
    val json = js.Dynamic.global.selectDynamic("JSON")
    val body = SnapJs.present(hat.applyDynamic("nextBlock")())
      .fold("")(block => ide.asInstanceOf[js.Dynamic].selectDynamic("serializer").applyDynamic("serialize")(block).asInstanceOf[String])
    json.applyDynamic("stringify")(js.Array[js.Any](
      prototype.applyDynamic("specFromFragments")(),
      js.Dynamic.global.selectDynamic("Array").applyDynamic("from")(prototype.applyDynamic("declarationsFromFragments")()),
      hat.applyDynamic("variableNames")(), hat.selectDynamic("blockCategory"), hat.selectDynamic("type"), body)).asInstanceOf[String]

  /** Puts `main` and the tiles into the table and the loose scripts into the storage area below it. `fromTop`
    * (a newly shown project) also scrolls the scripting area to its top left and starts the storage area afresh. */
  private def arrange(ide: IDEMorph, fromTop: Boolean, preview: Boolean = false): Unit =
    val scripts = scriptsOf(ide)
    if fromTop then SnapJs.present(scripts.selectDynamic("parent")).foreach(frame => scripts.applyDynamic("setPosition")(frame.applyDynamic("topLeft")()))
    val origin = scripts.applyDynamic("topLeft")()
    val all = children(scripts)
    val mains = all.filter(morph => isBlock(morph) && !isTile(morph) && morph.selectDynamic("selector") == ("receiveGo": js.Any))
    val loose = all.filter(morph => (isBlock(morph) && !isTile(morph) && !mains.exists(_ eq morph)) ||
      (js.special.instanceof(morph, constructor("CommentMorph")) && SnapJs.isAbsent(morph.selectDynamic("block"))))
    val toggles = all.filter(isToggle)
    val definitions = shownDefinitions(ide)
    val cells = mains ++ tiles(scripts).sortBy(tile => definitions.indexWhere(_ eq definitionOf(tile)))
    val inset = (cell: js.Dynamic) => if toggles.exists(_.selectDynamic(ToggleKey) eq definitionOf(cell)) && isTile(cell) then ToggleWidth else 0.0
    val columns = if preview then SnapDefinitionTable.PreviewColumns else SnapDefinitionTable.Columns
    val table = SnapDefinitionTable.arranged(cells.map(cell => sizeOf(cell, inset(cell))), columns)
    cells.zip(table.cells).foreach { (cell, place) =>
      moveTo(cell, origin, place.x + inset(cell), place.y)
      // A toggle stands left of its tile's prototype.
      toggles.find(_.selectDynamic(ToggleKey) eq definitionOf(cell)).filter(_ => isTile(cell)).foreach { toggle =>
        val prototype = cell.applyDynamic("parts")().asInstanceOf[js.Array[js.Dynamic]](0)
        moveTo(toggle, origin, place.x, prototype.applyDynamic("center")().selectDynamic("y").asInstanceOf[Double] -
          origin.selectDynamic("y").asInstanceOf[Double] - toggle.applyDynamic("height")().asInstanceOf[Double] / 2)
      }
    }
    mains.foreach(pinned)
    val divider = all.find(isDivider)
    val previousTop = divider.filterNot(_ => fromTop).map(line => relative(line, origin).y + SnapDefinitionTable.StorageGap / 2)
    // Nothing moves in a preview: its loose scripts follow the table under each other, top to bottom as they lay.
    val placed = if preview then
      val ordered = loose.sortBy(script => (relative(script, origin).y, relative(script, origin).x))
      ordered.zip(SnapDefinitionTable.stacked(ordered.map(sizeOf(_, 0)), table.storageTop))
    else loose.zip(SnapDefinitionTable.stored(loose.map(relative(_, origin)), previousTop, table.storageTop))
    placed.foreach((script, place) => moveTo(script, origin, place.x, place.y))
    if isShowingTiles(ide) then
      val line = divider.getOrElse(newDivider(scripts))
      val width = math.max(scripts.selectDynamic("parent").applyDynamic("width")().asInstanceOf[Double],
        cells.map(cell => relative(cell, origin).x + sizeOf(cell, 0).width).maxOption.getOrElse(0.0)) - 2 * SnapDefinitionTable.Margin
      line.applyDynamic("setExtent")(js.Dynamic.newInstance(constructor("Point"))(width, 2))
      moveTo(line, origin, SnapDefinitionTable.Margin, table.storageTop - SnapDefinitionTable.StorageGap / 2)
    scripts.applyDynamic("adjustBounds")()

  private def newDivider(scripts: js.Dynamic): js.Dynamic =
    val line = js.Dynamic.newInstance(constructor("Morph"))()
    line.updateDynamic("color")(js.Dynamic.newInstance(constructor("Color"))(255, 255, 255))
    line.updateDynamic("alpha")(0.2)
    line.updateDynamic(DividerKey)(true)
    scripts.applyDynamic("add")(pinned(line))
    line

  /** A cell's size: a script with its comments, `inset` wider for its toggle. */
  private def sizeOf(cell: js.Dynamic, inset: Double): Size =
    val bounds = boundsOf(cell)
    Size(bounds.applyDynamic("width")().asInstanceOf[Double] + inset, bounds.applyDynamic("height")().asInstanceOf[Double])

  private def boundsOf(morph: js.Dynamic): js.Dynamic =
    comments(morph).foldLeft(morph.applyDynamic("fullBounds")())((bounds, comment) => bounds.applyDynamic("merge")(comment.applyDynamic("fullBounds")()))

  private def comments(morph: js.Dynamic): Vector[js.Dynamic] =
    if isBlock(morph) then morph.applyDynamic("allComments")().asInstanceOf[js.Array[js.Dynamic]].toVector else Vector.empty

  private def relative(morph: js.Dynamic, origin: js.Dynamic): Place =
    val bounds = boundsOf(morph)
    Place(bounds.applyDynamic("left")().asInstanceOf[Double] - origin.selectDynamic("x").asInstanceOf[Double],
      bounds.applyDynamic("top")().asInstanceOf[Double] - origin.selectDynamic("y").asInstanceOf[Double])

  /** Moves `morph`, and the comments on its blocks, so its bounds start at (`x`, `y`) from `origin`. */
  private def moveTo(morph: js.Dynamic, origin: js.Dynamic, x: Double, y: Double): Unit =
    val now = relative(morph, origin)
    if now.x != x || now.y != y then
      val delta = js.Dynamic.newInstance(constructor("Point"))(x - now.x, y - now.y)
      morph.applyDynamic("moveBy")(delta)
      comments(morph).foreach(_.applyDynamic("moveBy")(delta))

  /** Grabbing `morph` grabs nothing: the scripting area is not draggable. */
  private def pinned(morph: js.Dynamic): js.Dynamic =
    morph.updateDynamic("rootForGrab")(((self: js.Dynamic) => self.selectDynamic("parent")): js.ThisFunction0[js.Dynamic, js.Dynamic])
    morph

  private def dragging(ide: IDEMorph): Boolean =
    SnapJs.present(ide.asInstanceOf[js.Dynamic].applyDynamic("world")())
      .exists(world => world.selectDynamic("hand").selectDynamic("children").selectDynamic("length").asInstanceOf[Int] > 0)

  private def scriptsOf(ide: IDEMorph): js.Dynamic = ide.currentSprite.scripts.asInstanceOf[js.Dynamic]

  private def children(scripts: js.Dynamic): Vector[js.Dynamic] =
    scripts.selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toVector

  private def tiles(scripts: js.Dynamic): Vector[js.Dynamic] = children(scripts).filter(isTile)

  private def definitionOf(tile: js.Dynamic): js.Dynamic = tile.selectDynamic("definition")

  private def isTile(morph: js.Dynamic): Boolean = truthy(morph.selectDynamic(TileKey))

  private def isFolded(morph: js.Dynamic): Boolean = truthy(morph.selectDynamic(FoldedKey))

  private def isToggle(morph: js.Dynamic): Boolean = !SnapJs.isAbsent(morph.selectDynamic(ToggleKey))

  private def isDivider(morph: js.Dynamic): Boolean = truthy(morph.selectDynamic(DividerKey))

  private def isBlock(morph: js.Dynamic): Boolean = js.special.instanceof(morph, constructor("BlockMorph"))

  private def truthy(value: js.Dynamic): Boolean = !SnapJs.isAbsent(value) && value.asInstanceOf[Boolean]

  private def constructor(name: String): js.Dynamic = js.Dynamic.global.globalThis.selectDynamic(name)
