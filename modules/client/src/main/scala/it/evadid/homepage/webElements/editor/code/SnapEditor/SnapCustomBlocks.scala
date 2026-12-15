package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.facades.Snap.*
import it.evadid.workbook.interactions.programming.state.snap.*
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

import SnapProjectRuntime.*
import scala.util.control.NonFatal

/** Custom block definitions of the open project: the palette entries of a category. */
private[SnapEditor] object SnapCustomBlocks:
  /**
   * Replaces Snap's `customBlockTemplatesForCategory` on the exercise sprite and stage. Snap's palette
   * (`freshPalette`) appends these templates after a category's primitives, so the exercise `blockTemplates`
   * must not list custom blocks as well: a block would show twice as soon as Snap rebuilt its primitive cache
   * (e.g. when the editor reopens). Snap's own helper finds global blocks through `parentThatIsA(IDE_Morph)`,
   * which is empty while `rawOpen` reparents the sprite; this one reads them from the IDE it was installed for.
   */
  def templatesForCategory(ide: IDEMorph, allowedCategories: Set[String]): js.ThisFunction2[js.Dynamic, String, js.UndefOr[Boolean], js.Array[js.Any]] =
    (owner: js.Dynamic, category: String, includeHidden: js.UndefOr[Boolean]) =>
      def templates(definitions: List[js.Dynamic]): List[js.Any] =
        definitions.filter(definition => allowedCategories(category) && shownIn(category, includeHidden.getOrElse(false))(definition)).flatMap { definition =>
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
    catch case NonFatal(_) => None

  private def isSet(flag: js.Dynamic): Boolean = !SnapJs.isAbsent(flag) && flag.asInstanceOf[Boolean]
