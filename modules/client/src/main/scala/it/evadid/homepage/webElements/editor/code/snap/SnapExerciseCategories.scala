package it.evadid.homepage.webElements.editor.code.snap

import com.raquo.airstream.state.Var
import it.evadid.facades.Snap.*
import org.scalajs.dom
import it.evadid.facades.{SnapJs, SnapPrototypePatch}
import scala.scalajs.js

import SnapProjectRuntime.*
import SnapExerciseCategories.*

/** The exercise's palette tabs as Snap categories: registered on Snap's prototype (and removed again), drawn
  * taller than Snap's defaults, and the home of custom blocks whose category no tab shows. `mountedCanvas`
  * provides the stylesheet's dimensions.
  */
private[snap] final class SnapExerciseCategories(mountedCanvas: () => Option[dom.html.Canvas]):
  private val installed = Var(Seq.empty[String])

  /**
    * A custom block only appears in the palette tab whose name equals its category, and
    * Snap rewrites categories it does not know to `other` while loading. Neither is a
    * tab this editor shows, so move those definitions onto the Make-a-Block tab instead
    * of letting the block disappear.
    */
  def retag(ide: IDEMorph, libraries: Seq[LibraryTab]): Unit =
    for target <- libraries.find(_.includeMakeBlockButton).orElse(libraries.headOption) do
      val tabNames = libraries.map(_.name).toSet
      val retagged = customBlockDefinitions(ide).count { definition =>
        val category = definition.selectDynamic("category")
        val current = if SnapJs.isAbsent(category) then "" else category.toString
        if tabNames.contains(current) then false
        else
          definition.updateDynamic("category")(target.name)
          true
      }
      if retagged > 0 then
        ide.flushPaletteCache()
        ide.refreshPalette(true)

  private def spriteMorphCustomCategories: js.Dynamic =
    spriteMorphPrototype.selectDynamic("customCategories")

  /** Register exercise tabs on Snap's customCategories Map (name → Color). */
  def register(libraries: Seq[LibraryTab]): Unit =
    val customCategories = spriteMorphCustomCategories
    val blockColor = spriteMorphPrototype.selectDynamic("blockColor")
    libraries.foreach { tab =>
      val resolved = blockColor.selectDynamic(tab.color.xml)
      val color =
        if SnapJs.isAbsent(resolved) then blockColor.selectDynamic("other")
        else resolved
      customCategories.applyDynamic("set")(tab.name, color)
      // Blocks in the tab's category take its color from blockColor[name] (`SpriteMorph.blockColorFor`).
      blockColor.updateDynamic(tab.name)(color)
    }
    installed.set(libraries.map(_.name))

  def clear(): Unit =
    val customCategories = spriteMorphCustomCategories
    val blockColor = spriteMorphPrototype.selectDynamic("blockColor")
    installed.now().foreach { name =>
      customCategories.applyDynamic("delete")(name)
      js.Dynamic.global.Reflect.applyDynamic("deleteProperty")(blockColor, name)
    }
    installed.set(Nil)

  // Morphic paints category tabs on a canvas, so it cannot consume CSS directly.
  // Read the shared dimensions at the DOM boundary instead of duplicating them.
  private def cssPixels(property: String): Option[Double] =
    mountedCanvas().flatMap { canvas =>
      dom.window.getComputedStyle(canvas).getPropertyValue(property).trim.stripSuffix("px")
        .toDoubleOption.filter(value => value.isFinite && value >= 0)
    }

  /** Lays the exercise's tabs out each time `ide` builds its category buttons anew (`createCategories`), which Snap
    * also does itself, as on loading a project or changing the language. Snap's own layout assumes its eight classic
    * categories: it would leave TurtleStitch's `embroidery` button visible, sort the tabs alphabetically and move more
    * than six into a scroll frame.
    */
  def layOutOnRebuild(ide: IDEMorph): Unit =
    SnapPrototypePatch.wrap(ide.asInstanceOf[js.Dynamic], "createCategories", "exerciseTabs") { original =>
      val create: js.ThisFunction0[js.Dynamic, js.Any] = editor =>
        val result = original.applyDynamic("call")(editor)
        layOut(editor)
        result
      create
    }

  /** Shows only the exercise's tabs, in their registration order, taller than Snap's defaults and stacked in one
    * column. An editor that shows Snap's own categories (no `noDefaultCat`) keeps Snap's layout.
    */
  private def layOut(ide: js.Dynamic): Unit =
    val categories = ide.selectDynamic("categories")
    val tabs = installed.now()
    val ownCategoriesHidden = SnapJs.present(ide.selectDynamic("config")).exists(config => (config.selectDynamic("noDefaultCat"): Any) == true)
    if SnapJs.isAbsent(categories) || !ownCategoriesHidden then return
    SnapJs.present(categories.selectDynamic("scroller")).foreach { scroller =>
      scroller.selectDynamic("contents").selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toList
        .foreach(button => categories.applyDynamic("add")(button))
      scroller.applyDynamic("destroy")()
      js.special.delete(categories, "scroller")
    }
    val buttons = categories.selectDynamic("buttons").asInstanceOf[js.UndefOr[js.Array[js.Dynamic]]].toOption
      .getOrElse(js.Array()).toList
    val (shown, hidden) = buttons.partition(button => tabs.contains(button.selectDynamic("category").toString))
    hidden.foreach(_.applyDynamic("hide")())
    val ordered = shown.sortBy(button => tabs.indexOf(button.selectDynamic("category").toString))
    if ordered.nonEmpty then
      // Without the stylesheet (as in unit tests), Snap's own gaps and tab sizes.
      val dimensions = List("--snap-category-row-gap", "--snap-category-border", "--snap-category-padding",
        "--snap-category-label-growth").map(cssPixels)
      val styled = Option.when(dimensions.forall(_.nonEmpty))(dimensions.flatten)
      val (yPadding, border) = styled.fold((SnapRowGap, SnapBorder))(values => (values(0), values(1)))
      val left = categories.applyDynamic("left")().asInstanceOf[Double] + SnapBorder
      val top = ordered.foldLeft(categories.applyDynamic("top")().asInstanceOf[Double] + SnapBorder) { (currentTop, button) =>
        styled.foreach(values => enlarge(button, padding = values(2), labelGrowth = values(3)))
        button.applyDynamic("setPosition")(new SnapPoint(left, currentTop))
        currentTop + button.applyDynamic("height")().asInstanceOf[Double] + yPadding
      }
      categories.applyDynamic("setHeight")(top - categories.applyDynamic("top")().asInstanceOf[Double] + border)

  /** A taller tab with a larger label and without Snap's label shadow, which fights colored category tabs. */
  private def enlarge(button: js.Dynamic, padding: Double, labelGrowth: Double): Unit =
    button.updateDynamic("padding")(padding)
    button.updateDynamic("labelShadowOffset")(new SnapPoint(0, 0))
    button.updateDynamic("labelShadowColor")(new SnapColor(0, 0, 0, 0))
    SnapJs.present(button.selectDynamic("label")).foreach { label =>
      SnapJs.present(label.selectDynamic("fontSize")).foreach(size => label.updateDynamic("fontSize")(size.asInstanceOf[Double] + labelGrowth))
      if js.typeOf(label.selectDynamic("fixLayout")) == "function" then label.applyDynamic("fixLayout")()
    }
    button.applyDynamic("fixLayout")()
    button.applyDynamic("refresh")()

private object SnapExerciseCategories:
  /** Snap's own gap between and border around category buttons (`IDE_Morph.createCategories`); the first tab keeps
    * Snap's border also under the stylesheet. */
  private val SnapRowGap = 2.0
  private val SnapBorder = 3.0
