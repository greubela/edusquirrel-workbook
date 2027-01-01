package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.facades.Snap
import it.evadid.facades.Snap.*
import org.scalajs.dom
import org.scalajs.dom.CanvasRenderingContext2D
import org.scalajs.dom.html.Canvas
import scala.concurrent.ExecutionContext
import it.evadid.facades.SnapPrototypePatch
import scala.scalajs.js

import SnapProjectRuntime.*
import scala.util.Try

/** Renders project images in one native world and editor that all previews share ([[previewEditor]]). */
private[snap] object SnapPreviewRenderer:
  def render(xml: String, canvas: Canvas, config: SnapCodeEditorConfig,
      language: AppLanguage.HumanLanguage): Unit =
    val image = images.tryLoadingSync((xml, config.visuals, language))(using ExecutionContext.global).get
    canvas.width = image.width
    canvas.height = image.height
    canvas.getContext("2d").asInstanceOf[CanvasRenderingContext2D].drawImage(image, 0, 0)
    CanvasVisibility.warnIfUnexpectedlyEmpty("SnapPreviewRenderer", xml, canvas)

  /** The images [[render]] draws, per project, editor size and language: opening a project for one takes about 50 ms,
    * and a section's previews are drawn anew each time it is shown. Only the image depends on them; each
    * preview gets its own copy.
    */
  private val images = EvaDataCache[(String, SnapEditorVisuals, AppLanguage.HumanLanguage), Canvas](ConsoleLogger("SnapPreviewRenderer"),
    SyncCacheFunction((xml, visuals, language) => withPreviewEditor(xml, SnapCodeEditorConfig(visuals = visuals), language) { ide =>
      SnapDefinitionTiles.show(ide, editable = false)
      val image = dom.document.createElement("canvas").asInstanceOf[Canvas]
      drawScripts(ide, image)
      image
    }), capacity = Some(64))

  /** Renders `xml`'s scripts and its custom blocks' definitions (as tiles, [[SnapDefinitionTiles]]) into `canvas`, and
    * answers where each block whose comment's last line `numberIn` names lies in the image. Those lines are not drawn (`withoutNumber` gives the rest of a comment); comments in definitions are
    * not drawn at all.
    */
  def renderBlocks(xml: String, canvas: Canvas, config: SnapCodeEditorConfig, language: AppLanguage.HumanLanguage,
      numberIn: String => Option[Int], withoutNumber: String => String): Vector[SnapBlockRegion] =
    withPreviewEditor(xml, config, language) { ide =>
      val scripts = ide.currentSprite.scripts.asInstanceOf[js.Dynamic]
      // The scripts' comments lose their numbering lines first, so the table is arranged with their shown sizes.
      val inScripts = numberedBlocks(scripts.selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toVector, numberIn, withoutNumber)
      val numbered = inScripts ++ numberedBlocks(SnapDefinitionTiles.show(ide, editable = false), numberIn, withoutNumber)
      val box = picturedBounds(scripts)
      drawScripts(ide, canvas)
      box.fold(Vector.empty[SnapBlockRegion]) { (left, top, width, height) =>
        numbered.map { (number, block) =>
          val bounds = block.selectDynamic("bounds")
          val (x, y) = (bounds.left().asInstanceOf[Double], bounds.top().asInstanceOf[Double])
          SnapBlockRegion(number, (x - left) / width, (y - top) / height,
            bounds.width().asInstanceOf[Double] / width, bounds.height().asInstanceOf[Double] / height)
        }
      }
    }

  /** Opens `xml` in the shared [[previewEditor]], laid out and started, and hands its editor to `use`. Opening a project
    * replaces the previous preview's scene, sprites and custom blocks. */
  private def withPreviewEditor[A](xml: String, config: SnapCodeEditorConfig, language: AppLanguage.HumanLanguage)(
      use: IDEMorph => A): A =
    Snap.useLanguage(language)

    preserveKeyboardState(keepingGlobalSceneSettings {
      val shared = previewEditor
      shared.canvas.width = config.visuals.CanvasWidth
      shared.canvas.height = config.visuals.CanvasHeight
      installPrimitiveTableAdditions()
      // A preview is an image of the scripts themselves, not another configured
      // IDE. Pane-hiding and palette settings can otherwise collapse the source
      // ScriptsMorph before scriptsPicture() takes its snapshot.
      openPreviewProject(shared.ide, xml)
      layoutEditor(shared.world, shared.ide, shared.canvas)
      runStartupCycles(shared.world)
      use(shared.ide)
    })

  /** The world, its canvas and the editor every preview is drawn in. */
  private final case class PreviewEditor(canvas: Canvas, world: WorldMorph, ide: IDEMorph)

  /** Built with the first preview, after Snap has loaded, and kept while the page is open: building a world and an editor
    * takes longer than opening a project in them. The world runs no cycles of its own, so it costs only memory. Its
    * editor skips Snap's check which palette categories hold blocks, which builds every category's blocks each time a
    * project opens; a preview shows no palette.
    */
  private lazy val previewEditor: PreviewEditor =
    val canvas = dom.document.createElement("canvas").asInstanceOf[Canvas]
    val world = Snap.world(canvas).createLoadedInstance()
    val ide = openEditorIn(world)
    withoutEmptyCategoryCheck(ide)
    PreviewEditor(canvas, world, ide)

  /** Snap asks the current sprite which categories hold blocks when it builds the category buttons (`createCategories`,
    * anew with each opened scene) and when it refreshes them. The sprite answers from its cache, so an empty one spares
    * building the blocks; the buttons are then not refreshed.
    */
  private def withoutEmptyCategoryCheck(ide: IDEMorph): Unit =
    val editor = ide.asInstanceOf[js.Dynamic]
    SnapPrototypePatch.wrap(editor, "createCategories", "preview") { original =>
      ((self: js.Dynamic) =>
        self.currentSprite.categoriesCache = js.Dynamic.literal()
        original.applyDynamic("call")(self)
        ): js.ThisFunction0[js.Dynamic, js.Any]
    }
    SnapPrototypePatch.wrap(editor, "refreshEmptyCategories", "preview")(_ => (() => ()): js.Function0[Unit])

  /** Draws the editor's scripts into `canvas`, sized to them.
    *
    * fullImage() includes the ScriptsMorph workspace at its absolute Morphic position and can consequently contain
    * only its background. Snap's own export path uses scriptsPicture(), which crops and composites its visible script
    * children instead.
    */
  private def drawScripts(ide: IDEMorph, canvas: Canvas): Unit =
    val scriptsImage = ide.currentSprite.scripts.scriptsPicture().getOrElse(
      dom.document.createElement("canvas").asInstanceOf[Canvas]
    )
    canvas.width = math.max(1, CanvasSize.roundedWidth(scriptsImage))
    canvas.height = math.max(1, CanvasSize.roundedHeight(scriptsImage))
    canvas.getContext("2d").asInstanceOf[CanvasRenderingContext2D].drawImage(scriptsImage, 0, 0)

  /** The blocks in `roots` whose comments name their numbers, their numbering lines taken off the comments. */
  private def numberedBlocks(roots: Vector[js.Dynamic], numberIn: String => Option[Int], withoutNumber: String => String): Vector[(Int, js.Dynamic)] =
    val blockType = js.Dynamic.global.selectDynamic("BlockMorph")
    roots.flatMap(_.allChildren().asInstanceOf[js.Array[js.Dynamic]].toVector)
      .filter(morph => js.special.instanceof(morph, blockType) && !js.isUndefined(morph.selectDynamic("comment")) && morph.selectDynamic("comment") != null)
      .flatMap { block =>
        val comment = block.selectDynamic("comment")
        val text = comment.text().asInstanceOf[String]
        numberIn(text).map { number =>
          val rest = withoutNumber(text)
          if rest.trim.isEmpty || Try {
            comment.selectDynamic("contents").updateDynamic("text")(rest)
            comment.selectDynamic("contents").fixLayout()
            comment.layoutChanged()
          }.isFailure then {
            comment.destroy()
            block.updateDynamic("comment")(null)
          }
          number -> block
        }
      }

  /** The area `scripts.scriptsPicture()` draws (left, top, width, height): its visible children's full bounds. */
  private def picturedBounds(scripts: js.Dynamic): Option[(Double, Double, Double, Double)] =
    val children = scripts.selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toVector
    children.headOption.map { first =>
      val merged = children.filter(_.selectDynamic("isVisible").asInstanceOf[Boolean])
        .foldLeft(first.fullBounds())((box, child) => box.merge(child.fullBounds()))
      (merged.left().asInstanceOf[Double], merged.top().asInstanceOf[Double],
        math.max(1.0, merged.width().asInstanceOf[Double]), math.max(1.0, merged.height().asInstanceOf[Double]))
    }

  private def openPreviewProject(ide: IDEMorph, xml: String): Unit =
    val project = canonicalXml(xml)
    ide.rawOpenProjectString(project)
    ensureMissingGlobalVariables(ide, project, refreshPalette = false)

  /** Replace this editor instance's primitive provider, rather than mutating
    * SpriteMorph.prototype.blockTemplates globally. Multiple editors can therefore use different
    * exercise libraries on the same page.
    */
  private[snap] def preserveKeyboardState[A](render: => A): A = {
    val restore = Option(dom.document.getElementById("morphic_keyboard")).map { element =>
      val keyboard = element.asInstanceOf[Snap.KeyboardInput]
      val value = keyboard.value
      val start = keyboard.selectionStart
      val end = keyboard.selectionEnd
      val direction = keyboard.selectionDirection
      val style = keyboard.style.cssText
      () => {
        keyboard.value = value
        keyboard.setSelectionRange(start, end, direction)
        keyboard.style.cssText = style
      }
    }
    try render
    finally {
      restore.foreach(_())
      if restore.isEmpty then skipKeyboardAutofocus()
    }
  }

  /** Morphic inserts its shared keyboard textarea with `autofocus` at the top of the body. When nothing has focus
    * (a clicked tab keeps none in Safari and Firefox), the browser's next autofocus pass focuses it and may scroll the
    * page to its top. A preview takes no keyboard input, so the new textarea stays disabled, and thereby skipped,
    * until that pass is over.
    */
  private def skipKeyboardAutofocus(): Unit =
    Option(dom.document.getElementById("morphic_keyboard")).map(_.asInstanceOf[dom.HTMLTextAreaElement]).foreach { keyboard =>
      keyboard.autofocus = false
      keyboard.disabled = true
      dom.window.requestAnimationFrame(_ => dom.window.requestAnimationFrame(_ => keyboard.disabled = false))
    }
