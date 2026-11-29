package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.facades.Snap.*
import it.evadid.workbook.interactions.programming.state.snap.*
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

import SnapProjectRuntime.*

/** Custom block definitions of the open project: predefined module blocks and the palette entries of a category. */
private[SnapEditor] object SnapCustomBlocks:
  /** The predefined module block a definition installs, if any. */
  def moduleBlockOf(definition: js.Dynamic): Option[SnapModuleBlocks.ModuleBlock] =
    val spec = definition.selectDynamic("spec")
    if SnapJs.isAbsent(spec) then None else SnapModuleBlocks.bySpec(spec.toString)

  /**
   * Adds the definitions of predefined module blocks the palette offers but the project lacks (a program
   * only carries them once it calls the module), as Snap imports a blocks library. The data variable is
   * added only when missing, so the list a student changed while trying blocks stays.
   */
  def installModuleBlocks(ide: IDEMorph, blocks: Seq[SnapModuleBlocks.ModuleBlock]): Unit =
    val installed = customBlockDefinitions(ide).flatMap(moduleBlockOf).toSet
    val missing = blocks.filterNot(installed.contains)
    val dynamicIde = ide.asInstanceOf[js.Dynamic]
    val stage = dynamicIde.selectDynamic("stage")
    if missing.nonEmpty && !SnapJs.isAbsent(stage) then
      val loaded = dynamicIde.selectDynamic("serializer").applyDynamic("loadBlocks")(SnapModuleBlocks.libraryXml(missing), stage)
      loaded.selectDynamic("global").asInstanceOf[js.Array[js.Dynamic]].foreach { definition =>
        definition.updateDynamic("receiver")(stage)
        stage.selectDynamic("globalBlocks").applyDynamic("push")(definition)
      }
      val globals = dynamicIde.selectDynamic("globalVariables")
      val existing = globals.selectDynamic("vars").selectDynamic(SnapModuleBlocks.NumberListVariable)
      val data = loaded.selectDynamic("data")
      if (SnapJs.isAbsent(existing)) && !SnapJs.isAbsent(data) then
        globals.applyDynamic("merge")(data)
      ide.flushPaletteCache()

  /** The palette template of a module block, from its installed definition. */
  def moduleTemplateBlock(ide: IDEMorph, block: SnapModuleBlocks.ModuleBlock): Option[BlockMorph] =
    customBlockDefinitions(ide).find(moduleBlockOf(_).contains(block)).flatMap(templateOf).map(_.asInstanceOf[BlockMorph])

  /**
   * Replaces Snap's `customBlockTemplatesForCategory` on the exercise sprite and stage. Snap's palette
   * (`freshPalette`) appends these templates after a category's primitives, so the exercise `blockTemplates`
   * must not list custom blocks as well: a block would show twice as soon as Snap rebuilt its primitive cache
   * (e.g. when the editor reopens). Snap's own helper finds global blocks through `parentThatIsA(IDE_Morph)`,
   * which is empty while `rawOpen` reparents the sprite; this one reads them from the IDE it was installed for.
   */
  def templatesForCategory(ide: IDEMorph): js.ThisFunction2[js.Dynamic, String, js.UndefOr[Boolean], js.Array[js.Any]] =
    (owner: js.Dynamic, category: String, includeHidden: js.UndefOr[Boolean]) =>
      def templates(definitions: List[js.Dynamic]): List[js.Any] =
        definitions.filter(shownIn(category, includeHidden.getOrElse(false))).flatMap { definition =>
          val space = if isSet(definition.selectDynamic("spaceAbove")) then List[js.Any]("-") else Nil
          templateOf(definition).toList.flatMap(space :+ _)
        }
      val locals = definitionsOf(owner, "customBlocks")
      val separator = if locals.nonEmpty then List[js.Any]("=") else Nil
      (templates(definitionsOf(ide.asInstanceOf[js.Dynamic].selectDynamic("stage"), "globalBlocks")) ++
        separator ++ templates(locals)).toJSArray

  /** Whether Snap lists `definition` in `category`; helper blocks only when hidden blocks are included. */
  private def shownIn(category: String, includeHidden: Boolean)(definition: js.Dynamic): Boolean =
    (includeHidden || !isSet(definition.selectDynamic("isHelper"))) &&
      SnapJs.present(definition.selectDynamic("category")).exists(_.toString == category)

  private def templateOf(definition: js.Dynamic): Option[js.Dynamic] =
    try SnapJs.present(definition.applyDynamic("templateInstance")())
    catch case _: Throwable => None

  private def isSet(flag: js.Dynamic): Boolean = !SnapJs.isAbsent(flag) && flag.asInstanceOf[Boolean]
