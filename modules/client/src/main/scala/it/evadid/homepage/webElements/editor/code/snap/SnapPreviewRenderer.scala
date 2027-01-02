package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.facades.Snap
import it.evadid.facades.Snap.*
import org.scalajs.dom
import org.scalajs.dom.html.Canvas
import scala.concurrent.ExecutionContext
import it.evadid.facades.SnapPrototypePatch
import scala.scalajs.js

import SnapProjectRuntime.*
import scala.util.Try

/** Renders project images in one native world and editor that all previews share ([[previewEditor]]). */
private[snap] object SnapPreviewRenderer:
  /** The blocks of project `xml`. */
  def image(xml: String, config: SnapCodeEditorConfig, language: AppLanguage.HumanLanguage): SnapBlockImage =
    images.tryLoadingSync((xml, config.visuals, language))(using ExecutionContext.global).get

  /** The images per project, editor size and language: opening a project for one takes about 50 ms, and a section's
    * previews are drawn anew each time it is shown. Only the image depends on them.
    */
  private val images = EvaDataCache[(String, SnapEditorVisuals, AppLanguage.HumanLanguage), SnapBlockImage](ConsoleLogger("SnapPreviewRenderer"),
    SyncCacheFunction((xml, visuals, language) => withPreviewEditor(xml, SnapCodeEditorConfig(visuals = visuals), language) { ide =>
      SnapDefinitionTiles.show(ide, editable = false)
      drawn(ide, xml, Vector.empty)
    }), capacity = Some(64))

  /** The blocks of project `xml` with its custom blocks' definitions (as tiles, [[SnapDefinitionTiles]]) and the
    * places of each block whose comment's last line `numberIn` names. Those lines are not drawn (`withoutNumber` gives
    * the rest of a comment); comments in definitions are not drawn at all.
    */
  def numberedImage(xml: String, config: SnapCodeEditorConfig, language: AppLanguage.HumanLanguage,
      numberIn: String => Option[Int], withoutNumber: String => String): SnapBlockImage =
    withPreviewEditor(xml, config, language) { ide =>
      val scripts = ide.currentSprite.scripts.asInstanceOf[js.Dynamic]
      // The scripts' comments lose their numbering lines first, so the table is arranged with their shown sizes.
      val inScripts = numberedBlocks(scripts.selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toVector, numberIn, withoutNumber)
      drawn(ide, xml, inScripts ++ numberedBlocks(SnapDefinitionTiles.show(ide, editable = false), numberIn, withoutNumber))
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
      // ScriptsMorph before its scripts are drawn.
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

  /** The visible scripts of `ide`, which shows project `xml`, with the places of the blocks `numbered`. Snap draws them
    * itself, as its `scriptsPicture()` does, but on a context that records SVG.
    */
  private def drawn(ide: IDEMorph, xml: String, numbered: Vector[(Int, js.Dynamic)]): SnapBlockImage =
    val shown = ide.currentSprite.scripts.asInstanceOf[js.Dynamic].selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toVector
      .filter(_.selectDynamic("isVisible").asInstanceOf[Boolean])
    CanvasVisibility.warnIfUnexpectedlyEmpty("SnapPreviewRenderer", xml, shown.isEmpty)
    shown.map(_.fullBounds()).reduceOption(_.merge(_).asInstanceOf[js.Dynamic]).fold(SnapBlockImage(SvgRecordingContext().document(1, 1), 1, 1)) { box =>
      def side(bounds: js.Dynamic, name: String): Double = bounds.applyDynamic(name)().asInstanceOf[Double]

      val (left, top) = (side(box, "left"), side(box, "top"))
      val (width, height) = (math.max(1, math.ceil(side(box, "width")).toInt), math.max(1, math.ceil(side(box, "height")).toInt))
      val recording = SvgRecordingContext()
      recording.context.translate(-left, -top)
      withoutCachedImages(shown)(shown.foreach(script => script.fullDrawOn(recording.context, script.fullBounds())))
      SnapBlockImage(recording.document(width, height), width, height, numbered.map { (number, block) =>
        val bounds = block.selectDynamic("bounds")
        SnapBlockRegion(number, (side(bounds, "left") - left) / width, (side(bounds, "top") - top) / height,
          side(bounds, "width") / width, side(bounds, "height") / height)
      })
    }

  /** Runs `draw` with every morph of `roots` drawing itself: some copy an image they keep of themselves instead. */
  private def withoutCachedImages(roots: Vector[js.Dynamic])(draw: => Unit): Unit =
    val cached = roots.flatMap(_.allChildren().asInstanceOf[js.Array[js.Dynamic]].toVector)
      .filter(_.selectDynamic("isCachingImage").asInstanceOf[Boolean])
    cached.foreach(_.updateDynamic("isCachingImage")(false))
    try draw finally cached.foreach(_.updateDynamic("isCachingImage")(true))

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
