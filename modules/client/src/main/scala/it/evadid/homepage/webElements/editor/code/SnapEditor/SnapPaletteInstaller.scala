package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.homepage.control.info.HomepageLoggerInfo
import com.raquo.airstream.state.Var
import it.evadid.facades.Snap.*
import it.evadid.homepage.webElements.editor.code.SnapEditor.execution.SnapExtraPrimitives
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

import SnapProjectRuntime.*

/** Installs exercise palettes and owns the native customizations it must release: the replaced block templates,
  * the exercise categories ([[SnapExerciseCategories]]) and the custom block menus ([[SnapCustomBlockMenus]]).
  */
private[SnapEditor] final class SnapPaletteInstaller(resources: Var[SnapSessionResources]):
  private val originalBlockTemplates = Var(Option.empty[js.Any])
  private val categories = SnapExerciseCategories(() => resources.now().mountedCanvas)
  private val menus = SnapCustomBlockMenus(() => resources.now().editor)
  private val newBlockLabel = Var("new")

  private def configuredLibraries: Seq[LibraryTab] = resources.now().mountedConfig.toSeq.flatMap(_.libraryTabs)

  def release(): Unit =
    categories.clear()
    menus.restore()
    originalBlockTemplates.set(None)

  /** The label beside blocks new to the exercise ([[LibraryBlock.isNew]]), in the reader's language. */
  def labelNewBlocks(label: String): Unit =
    if newBlockLabel.now() != label then
      newBlockLabel.set(label)
      resources.now().editor.filter(_ => configuredLibraries.exists(_.selectableElements.exists(_.isNew))).foreach { ide =>
        ide.currentSprite.paletteCache = js.Dictionary.empty
        ide.refreshPalette(true)
      }

  def reinstallConfiguredLibraries(ide: IDEMorph): Unit =
    resources.now().mountedConfig.filter(_.libraryTabs.nonEmpty).foreach { config =>
      installLibraries(config.libraryTabs, ide)
    }

  /** Snap obsolete's custom calls whose category is missing from allCategories at load time. */
  def ensureExerciseCategoriesBeforeLoad(): Unit =
    if configuredLibraries.nonEmpty then categories.register(configuredLibraries)

  /** Custom blocks whose category no exercise tab shows move to the Make-a-Block tab. */
  def retagCustomBlockCategories(ide: IDEMorph): Unit =
    if configuredLibraries.nonEmpty then categories.retag(ide, configuredLibraries)

  def registerCustomCategoryTabs(libraries: Seq[LibraryTab]): Unit = categories.register(libraries)

  /** Global definitions plus the current sprite's local ones. */
  def installLibraries(libraries: Seq[LibraryTab], ide: IDEMorph): Unit =
    require(libraries.map(_.name).distinct.size == libraries.size, "Snap library tab names must be unique")
    require(libraries.forall(_.name.nonEmpty), "Snap library tab names must not be empty")
    val sprite = ide.currentSprite
    originalBlockTemplates.set(Some(sprite.asInstanceOf[js.Dynamic].selectDynamic("blockTemplates")))

    categories.clear()
    ide.asInstanceOf[js.Dynamic].updateDynamic("currentCategory")(libraries.head.name)

    if libraries.exists(_.useNativeCategory) then
      spriteMorphPrototype.applyDynamic("initBlocks")()
    ensurePrimitiveSelectors(libraries.flatMap(_.selectableElements.map(_.id)))
    SnapExtraPrimitives.install()

    val blockTemplates = exerciseBlockTemplates(libraries, ide)

    // The palette's primitive selectors; custom blocks are matched by their definitions instead.
    lazy val offeredSelectors: Set[String] = libraries.flatMap(tab => blockTemplates(tab.name, true).toList).flatMap { item =>
      val selector = item.asInstanceOf[js.Dynamic].selectDynamic("selector")
      Option.when(js.typeOf(selector) == "string")(selector.toString)
    }.toSet
    val customCategories = libraries.filter(tab => tab.includeMakeBlockButton || tab.useNativeCategory).map(_.name).toSet
    val variablesAllowed = libraries.exists(tab => tab.includeVariableControls || tab.useNativeCategory)
    val blocksMatching = searchWithinPalette(offeredSelectors, customCategories, variablesAllowed)

    val customTemplates = SnapCustomBlocks.templatesForCategory(ide, customCategories)
    val labelsNew = libraries.exists(_.selectableElements.exists(_.isNew))
    overridePalette(sprite.asInstanceOf[js.Dynamic], blockTemplates, blocksMatching, customTemplates, labelsNew)
    sprite.paletteCache = js.Dictionary.empty
    val stage = ide.asInstanceOf[js.Dynamic].selectDynamic("stage")
    if !SnapJs.isAbsent(stage) then overridePalette(stage, blockTemplates, blocksMatching, customTemplates, labelsNew)
    SnapVariableButtons.flushWithExerciseTabs(ide, libraries.filter(needsVariablePaletteFlush).map(_.name))
    menus.wrap()
    categories.register(libraries)
    ide.createCategories()
    categories.enlargeTabs(ide)
    ide.refreshPalette(true)

  /** Snap calls blockTemplates(category) or blockTemplates(category, forSearch).
    * Exercise-only: only library tab names return blocks; everything else is empty.
    */
  private def exerciseBlockTemplates(libraries: Seq[LibraryTab], ide: IDEMorph)
  : js.Function2[String, js.UndefOr[Boolean], js.Array[js.Any]] =
    (category: String, forSearch: js.UndefOr[Boolean]) =>
      libraries.find(_.name == category).toList.flatMap(tabPaletteItems(ide, _, forSearch)).toJSArray

  private def tabPaletteItems(ide: IDEMorph, tab: LibraryTab, forSearch: js.UndefOr[Boolean]): List[js.Any] =
    if tab.useNativeCategory then nativeCategoryPaletteItems(ide, tab.color.xml, forSearch)
    else
      val controls =
        (if tab.includeVariableControls then SnapVariableButtons.paletteItems(ide) else Nil) ++
          (if tab.includeMakeBlockButton then nativeMakeBlockButton(ide) else Nil)
      val blocks = tab.selectableElements.flatMap { data =>
        createTemplateBlock(data) match
          case Some(block) => List(block)
          case None =>
            HomepageLoggerInfo.singleton.uiAndDomLogger.logWarn(s"Snap library: skipping unknown block selector '${data.id}'")
            Nil
      }
      // Snap's palette appends the tab's custom blocks itself (SnapCustomBlocks.templatesForCategory).
      controls ++ blocks

  /** Exercise palette lookups on a sprite or the stage; their cached primitives are rebuilt. With `labelsNew`, its
    * palettes label the blocks new to the exercise ([[withNewBlockLabels]]).
    */
  private def overridePalette(target: js.Dynamic, blockTemplates: js.Any, blocksMatching: js.Any,
      customTemplates: js.Any, labelsNew: Boolean): Unit =
    target.updateDynamic("blockTemplates")(blockTemplates)
    target.updateDynamic("blocksMatching")(blocksMatching)
    target.updateDynamic("customBlockTemplatesForCategory")(customTemplates)
    target.updateDynamic("primitivesCache")(js.Dictionary.empty[js.Any])
    if labelsNew then target.updateDynamic("freshPalette")(withNewBlockLabels)
    else js.special.delete(target, "freshPalette")

  /** Snap's palette with a small, quiet label right of each block new to the exercise, in the palette's text colour
    * and faded; the label is no block, so it can be neither dragged nor found.
    */
  private val withNewBlockLabels: js.ThisFunction1[js.Dynamic, js.Any, js.Dynamic] =
    (self: js.Dynamic, category: js.Any) =>
      val palette = spriteMorphPrototype.selectDynamic("freshPalette").call(self, category)
      val unit = js.Dynamic.global.SyntaxElementMorph.prototype.fontSize.asInstanceOf[Double]
      palette.selectDynamic("contents").selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]]
        .filter(child => (child.selectDynamic(SnapPaletteInstaller.newBlockMark): Any) == true)
        .foreach { block =>
          val label = js.Dynamic.newInstance(js.Dynamic.global.StringMorph)(newBlockLabel.now(), unit * 0.8, null, false, true)
          label.applyDynamic("setColor")(self.selectDynamic("paletteTextColor"))
          label.updateDynamic("alpha")(0.6)
          val middle = block.applyDynamic("center")().selectDynamic("y").asInstanceOf[Double]
          label.applyDynamic("setPosition")(js.Dynamic.newInstance(js.Dynamic.global.Point)(
            block.applyDynamic("right")().asInstanceOf[Double] + unit / 2, middle - label.applyDynamic("height")().asInstanceOf[Double] / 2))
          palette.applyDynamic("addContents")(label)
        }
      palette

  /**
    * Snap's block search lists every primitive it knows, including those the exercise palette leaves out
    * and that the conversion does not support. Keep primitives the palette offers, plus custom and module
    * blocks (they carry a definition) and variable getters when the exercise permits them.
    */
  private def searchWithinPalette(offeredSelectors: => Set[String], customCategories: Set[String], variablesAllowed: Boolean)
  : js.ThisFunction4[js.Dynamic, js.Any, js.Any, js.Any, js.Any, js.Array[js.Dynamic]] =
    (self: js.Dynamic, search: js.Any, strictly: js.Any, types: js.Any, varNames: js.Any) =>
      val original = spriteMorphPrototype.selectDynamic("blocksMatching")
      original.applyDynamic("call")(self, search, strictly, types, varNames).asInstanceOf[js.Array[js.Dynamic]].filter { block =>
        val definition = block.selectDynamic("definition")
        val selector = block.selectDynamic("selector")
        val customAllowed = !SnapJs.isAbsent(definition) &&
          SnapJs.present(definition.selectDynamic("category")).exists(category => customCategories(category.toString))
        customAllowed || (js.typeOf(selector) == "string" &&
          ((selector.toString == "reportGetVar" && variablesAllowed) || offeredSelectors.contains(selector.toString)))
      }

  private def needsVariablePaletteFlush(tab: LibraryTab): Boolean =
    tab.includeVariableControls || (tab.useNativeCategory && tab.color == BlockCategory.Variables)

  private def nativeCategoryPaletteItems(
      ide: IDEMorph,
      snapKey: String,
      forSearch: js.UndefOr[Boolean]
  ): List[js.Any] = {
    val sprite = ide.currentSprite.asInstanceOf[js.Dynamic]
    val proto = spriteMorphPrototype
    val templates = proto.selectDynamic("blockTemplates")
    val raw =
      if forSearch.isDefined then templates.call(sprite, snapKey, forSearch)
      else templates.call(sprite, snapKey)
    if SnapJs.isAbsent(raw) then Nil
    else raw.asInstanceOf[js.Array[js.Any]].toList
  }

  /** Restores Snap's primitive table when a configured selector is missing from it. */
  private def ensurePrimitiveSelectors(ids: Seq[String]): Unit =
    val proto = spriteMorphPrototype
    val blocks = proto.selectDynamic("blocks")
    val missing = ids.filter(id => SnapJs.isAbsent(blocks.selectDynamic(id)))
    if missing.nonEmpty then
      proto.applyDynamic("initBlocks")()
    SnapExtraPrimitives.install()

  private def nativeMakeBlockButton(ide: IDEMorph): List[js.Any] = {
    val sprite = ide.currentSprite.asInstanceOf[js.Dynamic]
    val button = sprite.applyDynamic("makeBlockButton")("other")
    if SnapJs.isAbsent(button) then Nil
    else List(button.asInstanceOf[js.Any])
  }

  /** Mirror Snap's palette `block()` helper with explicit `this` = prototype. */
  private def createTemplateBlock(data: LibraryBlock): Option[BlockMorph] =
    val proto = spriteMorphPrototype

    def invoke(): js.Dynamic =
      proto.selectDynamic("blockForSelector").call(proto, data.id, true)

    val first = invoke()
    val raw = if SnapJs.isAbsent(first) then
      proto.applyDynamic("initBlocks")()
      SnapExtraPrimitives.install()
      invoke()
    else first
    if SnapJs.isAbsent(raw) then None
    else
      val block = raw.asInstanceOf[BlockMorph]
      block.isDraggable = false
      block.isTemplate = true
      if data.isNew then block.asInstanceOf[js.Dynamic].updateDynamic(SnapPaletteInstaller.newBlockMark)(true)
      // A function return stops this block, not all scripts (Snap's native default).
      if data.id == "doStopThis" then
        block.asInstanceOf[js.Dynamic].applyDynamic("inputs")().asInstanceOf[js.Array[js.Dynamic]]
          .headOption.foreach(_.applyDynamic("setContents")(js.Array("this block")))
      if data.snap_description_line.nonEmpty then
        val spec = block.asInstanceOf[js.Dynamic].selectDynamic("blockSpec")
        val specStr = if SnapJs.isAbsent(spec) then "" else spec.toString
        block.setSpec(descriptionWithNativeInputs(data.snap_description_line, specStr))
      Some(block)

  def removeAllLibraries(includeDefaultLibraries: Boolean): Unit =
    resources.now().editor.foreach { ideMorph =>
      val sprite = ideMorph.currentSprite
      val original = originalBlockTemplates.now().getOrElse {
        val templates = sprite.asInstanceOf[js.Dynamic].selectDynamic("blockTemplates")
        originalBlockTemplates.set(Some(templates))
        templates
      }
      val templates = if includeDefaultLibraries then
        ((_: String, _: js.UndefOr[Boolean]) => js.Array[BlockMorph]())
          .asInstanceOf[js.Function2[String, js.UndefOr[Boolean], js.Array[BlockMorph]]]
      else original
      sprite.asInstanceOf[js.Dynamic].updateDynamic("blockTemplates")(templates)
      // Without exercise tabs the search covers Snap's own palette again.
      js.special.delete(sprite, "blocksMatching")
      js.special.delete(sprite, "customBlockTemplatesForCategory")
      js.special.delete(sprite, "freshPalette")
      sprite.asInstanceOf[js.Dynamic].updateDynamic("primitivesCache")(js.Dictionary.empty[js.Any])
      sprite.paletteCache = js.Dictionary.empty
      categories.clear()
      val ideConfig = ideMorph.asInstanceOf[js.Dynamic].selectDynamic("config")
      ideConfig.updateDynamic("eduLibraryTabs")(js.Array())
      ideConfig.updateDynamic("eduEmptyLibrary")(includeDefaultLibraries)
      ideConfig.updateDynamic("noDefaultCat")(false)
      ideMorph.asInstanceOf[js.Dynamic].updateDynamic("currentCategory")("motion")
      ideMorph.createCategories()
      ideMorph.refreshPalette(true)
    }
    if !includeDefaultLibraries then originalBlockTemplates.set(None)

  /** `_` is deliberately only presentation syntax. The selector's native
    * placeholders remain authoritative for numeric, boolean and nested inputs.
    */
  private def descriptionWithNativeInputs(description: String, nativeSpec: String): String =
    val placeholders = "%[^ ]+".r.findAllIn(nativeSpec).toList.iterator
    description.foldLeft(new StringBuilder) { (result, character) =>
      if character == '_' && placeholders.hasNext then result.append(placeholders.next())
      else result.append(character)
    }.result()

private object SnapPaletteInstaller:
  /** The property that marks a palette template as new to the exercise. A block dragged out copies it, but only
    * palettes read it.
    */
  private val newBlockMark = "eduNewBlock"
