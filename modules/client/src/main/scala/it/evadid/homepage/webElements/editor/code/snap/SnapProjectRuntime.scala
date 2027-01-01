package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.facades.SnapJs
import it.evadid.facades.Snap
import it.evadid.facades.Snap.*
import it.evadid.homepage.webElements.editor.code.snap.execution.{SnapExtraPrimitives, SnapHyperZipDefinition}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.snap.SnapGeneratedImages
import org.scalajs.dom.html.Canvas
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal

/** Native project loading and serialization shared by live sessions and previews. */
private[snap] object SnapProjectRuntime:
  /** Project XML without regenerated images. */
  def canonicalXml(xml: String): String = SnapGeneratedImages.remove(xml)

  def repairCustomBlockParameterBindings(ide: IDEMorph): Unit =
    customBlockDefinitions(ide).foreach { definition =>
      val names =
        try definition.applyDynamic("inputNames")().asInstanceOf[js.Array[String]].toList
        catch case NonFatal(_) => Nil
      if names.nonEmpty then
        val declarations = definition.selectDynamic("declarations")
        if !SnapJs.isAbsent(declarations) then
          names.foreach { name =>
            val present =
              try declarations.applyDynamic("has")(name).asInstanceOf[Boolean]
              catch case NonFatal(_) => false
            if !present then
              declarations.applyDynamic("set")(name, js.Array[js.Any]("%n", "", js.undefined, false, false))
          }
        val body = definition.selectDynamic("body")
        if !SnapJs.isAbsent(body) then
          body.updateDynamic("inputs")(names.toJSArray)
    }

  /** The custom block definitions in `owner.field` (`globalBlocks` of the stage, `customBlocks` of a sprite). */
  def definitionsOf(owner: js.Dynamic, field: String): List[js.Dynamic] =
    SnapJs.present(owner).flatMap(value => SnapJs.present(value.selectDynamic(field)))
      .toList.flatMap(_.asInstanceOf[js.Array[js.Dynamic]].toList)

  def customBlockDefinitions(ide: IDEMorph): List[js.Dynamic] = {
    val dynamicIde = ide.asInstanceOf[js.Dynamic]
    definitionsOf(dynamicIde.selectDynamic("stage"), "globalBlocks") ++
      definitionsOf(dynamicIde.selectDynamic("currentSprite"), "customBlocks")
  }

  /** Runs `body` and puts Snap's global scene settings back afterwards. Snap keeps the open scene's settings on shared
    * prototypes (`Scene.captureGlobalSettings`), among them the code headers holding an answer's meta information, so
    * a project opened elsewhere on the page (a preview) would otherwise end up in an open editor's next export.
    */
  def keepingGlobalSceneSettings[A](body: => A): A =
    val scene = js.Dynamic.global.selectDynamic("Scene").selectDynamic("prototype")
    val costume = js.Dynamic.global.selectDynamic("Costume").selectDynamic("prototype")
    val saved = js.Dynamic.literal(stage = js.Dynamic.literal(dimensions = costume.selectDynamic("maxDimensions")))
    scene.selectDynamic("captureGlobalSettings").applyDynamic("call")(saved)
    try body
    finally scene.selectDynamic("applyGlobalSettings").applyDynamic("call")(saved)

  def spriteMorphPrototype: js.Dynamic =
    js.Dynamic.global
      .selectDynamic("SpriteMorph")
      .selectDynamic("prototype")

  /** The category Snap stores for a primitive (which also colors its blocks); None for an unknown selector. */
  def primitiveCategory(selector: String): Option[String] =
    SnapExtraPrimitives.install()
    val info = spriteMorphPrototype.selectDynamic("blocks").selectDynamic(selector)
    if SnapJs.isAbsent(info) then None else SnapJs.present(info.selectDynamic("category")).map(_.toString)

  /** Snap's Scene.toXML assigns `SpriteMorph.prototype.blocks` to an array of
    * bootstrapped custom primitives and does not put the dictionary back.
    * `populateCustomBlocks` runs before `initBlocks` on the next rawOpen, so
    * definition bodies load as Undefined! unless we restore the dictionary first.
    */
  /** Our additions to Snap's primitive table, installed before a new IDE builds it (its `IDE_Morph.init` rebuilds the
    * table, so a fresh IDE needs no [[restorePrimitiveBlockDictionary]] before it opens a project).
    */

  /** A new IDE opened in `world`, with the options every embedded editor shares (no user settings, autofill, cloud,
    * exit warning or zooming with shift; the page title stays) plus `options`, which may add or override some. */
  def openEditorIn(world: WorldMorph, options: js.Object = js.Dynamic.literal()): IDEMorph =
    installPrimitiveTableAdditions()
    SnapEditorPanes.install()
    val shared = js.Dynamic.literal(
      noUserSettings = true,
      noAutoFill = true,
      noCloud = true,
      hideSettings = true,
      noExitWarning = true,
      preserveTitle = true
    )
    val ide = Snap.editor(js.Dynamic.global.Object.assign(shared, options).asInstanceOf[js.Object]).createLoadedInstance()
    // Snap follows `noCloud` only at the end of `openIn`; a project address in the page's hash may ask the cloud before.
    ide.asInstanceOf[js.Dynamic].cloud.disable()
    ide.openIn(world)
    ide

  def installPrimitiveTableAdditions(): Unit =
    SnapHyperZipDefinition.install()
    SnapExtraPrimitives.install()
    SnapHeadingConvention.install()
    SnapDefinitionTiles.install()

  def restorePrimitiveBlockDictionary(): Unit =
    try
      spriteMorphPrototype.applyDynamic("initBlocks")()
      SnapExtraPrimitives.install()
    catch case NonFatal(_) => ()

  /** Snap's globals: the variables of the project's first scene ([[ProgrammingStateConverter.snapDocument]]); sprites'
    * variables lie within its stage. None for broken XML or a project without scenes.
    */
  def sceneGlobalVariableNames(xml: String): List[String] =
    ProgrammingStateConverter.snapDocument(xml).toOption.flatMap(_.project).flatMap(_.scenes.headOption).toList
      .flatMap(_.variables.flatMap(_.name)).filter(_.nonEmpty)

  /**
    * Snap shows a set-block name even when the global frame has no such variable.
    * Register any scene variable the loader skipped, without resetting one that already exists.
    */
  def ensureMissingGlobalVariables(ide: IDEMorph, xml: String, refreshPalette: Boolean): Unit =
    val names = sceneGlobalVariableNames(xml)
    if names.isEmpty then return
    val sprite = ide.currentSprite
    if sprite == null then return
    val spriteDyn = sprite.asInstanceOf[js.Dynamic]
    val globals = spriteDyn.applyDynamic("globalVariables")()
    if SnapJs.isAbsent(globals) then return
    val vars = globals.asInstanceOf[js.Dynamic].selectDynamic("vars")
    val added = names.foldLeft(false) { (previouslyAdded, name) =>
      val existing =
        if SnapJs.isAbsent(vars) then js.undefined
        else vars.asInstanceOf[js.Dynamic].selectDynamic(name)
      val missing = SnapJs.isAbsent(existing)
      if missing then
        spriteDyn.applyDynamic("addVariable")(name, true)
      previouslyAdded || missing
    }
    if added && refreshPalette then
      ide.asInstanceOf[js.Dynamic].applyDynamic("flushBlocksCache")("variables")
      ide.refreshPalette(true)

  def snapshotProjectXml(ide: IDEMorph): String =
    try ide.getProjectXML()
    finally restorePrimitiveBlockDictionary()

  /** If configured selectors are missing from the live primitives table (e.g. after
    * a scene replaced SpriteMorph.prototype.blocks), restore the full table.
    */
  def layoutEditor(world: WorldMorph, ide: IDEMorph, canvas: Canvas): Unit =
    world.setExtent(new SnapPoint(CanvasSize.width(canvas), CanvasSize.height(canvas)))
    ide.setExtent(world.extent())
    ide.fixLayout()
    // Canvas bitmap clears on width/height assignment; damage the full world so
    // the next cycles repaint everything instead of leaving a blank surface.
    ide.fullChanged()
    world.fullChanged()
    runStartupCycles(world)

  def runStartupCycles(world: WorldMorph): Unit =
    world.doOneCycle()
    world.doOneCycle()
    world.doOneCycle()

/** @return true when the canvas bitmap size changed (which clears pixels). */
