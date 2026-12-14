package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.facades.Snap
import it.evadid.facades.Snap.*
import org.scalajs.dom
import org.scalajs.dom.CanvasRenderingContext2D
import org.scalajs.dom.html.Canvas
import scala.scalajs.js

import SnapProjectRuntime.*

/** Renders a project image in a temporary native world and always releases it. */
private[SnapEditor] object SnapPreviewRenderer:
  def render(xml: String, canvas: Canvas, config: SnapCodeEditorConfig,
      language: AppLanguage.HumanLanguage): Unit =
    Snap.useLanguage(language)

    preserveKeyboardState(keepingGlobalSceneSettings {
      val sourceCanvas = dom.document.createElement("canvas").asInstanceOf[Canvas]
      sourceCanvas.width = config.visuals.CanvasWidth
      sourceCanvas.height = config.visuals.CanvasHeight

      val world = Snap.world(sourceCanvas).createLoadedInstance()
      try {
        // A preview is an image of the scripts themselves, not another configured
        // IDE. Pane-hiding and palette settings can otherwise collapse the source
        // ScriptsMorph before scriptsPicture() takes its snapshot.
        val ide = createPreviewEditor(world, xml)
        try {
          layoutEditor(world, ide, sourceCanvas)
          runStartupCycles(world)

          // fullImage() includes the ScriptsMorph workspace at its absolute Morphic
          // position and can consequently contain only its background. Snap's own
          // export path uses scriptsPicture(), which crops and composites its visible
          // script children instead.
          val scriptsImage = ide.currentSprite.scripts.scriptsPicture().getOrElse(
            dom.document.createElement("canvas").asInstanceOf[Canvas]
          )
          canvas.width = math.max(1, CanvasSize.roundedWidth(scriptsImage))
          canvas.height = math.max(1, CanvasSize.roundedHeight(scriptsImage))
          canvas.getContext("2d").asInstanceOf[CanvasRenderingContext2D].drawImage(scriptsImage, 0, 0)
          CanvasVisibility.warnIfUnexpectedlyEmpty("SnapPreviewRenderer", xml, canvas)
        } finally ide.destroy()
      } finally world.destroy()
    })

  /** Renders `xml`'s scripts and, below them, its custom blocks' definitions (each under its prototype hat, as Snap's
    * block editor shows it) into `canvas`, and answers where each block whose comment's last line `numberIn` names lies
    * in the image. Those lines are not drawn (`withoutNumber` gives the rest of a comment); comments in definitions are
    * not drawn at all.
    */
  def renderBlocks(xml: String, canvas: Canvas, config: SnapCodeEditorConfig, language: AppLanguage.HumanLanguage,
      numberIn: String => Option[Int], withoutNumber: String => String): Vector[SnapBlockRegion] =
    Snap.useLanguage(language)

    preserveKeyboardState(keepingGlobalSceneSettings {
      val sourceCanvas = dom.document.createElement("canvas").asInstanceOf[Canvas]
      sourceCanvas.width = config.visuals.CanvasWidth
      sourceCanvas.height = config.visuals.CanvasHeight

      val world = Snap.world(sourceCanvas).createLoadedInstance()
      try {
        val ide = createPreviewEditor(world, xml)
        try {
          layoutEditor(world, ide, sourceCanvas)
          runStartupCycles(world)
          val scripts = ide.currentSprite.scripts.asInstanceOf[js.Dynamic]
          // The scripts' comments go first: they would otherwise stretch the scripts' area the definitions are put below.
          val inScripts = numberedBlocks(scripts.selectDynamic("children").asInstanceOf[js.Array[js.Dynamic]].toVector, numberIn, withoutNumber)
          val numbered = inScripts ++ numberedBlocks(addDefinitions(ide, scripts), numberIn, withoutNumber)
          val box = picturedBounds(scripts)
          val scriptsImage = ide.currentSprite.scripts.scriptsPicture().getOrElse(
            dom.document.createElement("canvas").asInstanceOf[Canvas]
          )
          canvas.width = math.max(1, CanvasSize.roundedWidth(scriptsImage))
          canvas.height = math.max(1, CanvasSize.roundedHeight(scriptsImage))
          canvas.getContext("2d").asInstanceOf[CanvasRenderingContext2D].drawImage(scriptsImage, 0, 0)
          box.fold(Vector.empty[SnapBlockRegion]) { (left, top, width, height) =>
            numbered.map { (number, block) =>
              val bounds = block.selectDynamic("bounds")
              val (x, y) = (bounds.left().asInstanceOf[Double], bounds.top().asInstanceOf[Double])
              SnapBlockRegion(number, (x - left) / width, (y - top) / height,
                bounds.width().asInstanceOf[Double] / width, bounds.height().asInstanceOf[Double] / height)
            }
          }
        } finally ide.destroy()
      } finally world.destroy()
    })

  /** Each custom block's definition as Snap's block editor shows it, stacked below the scripts; their hats. */
  private def addDefinitions(ide: IDEMorph, scripts: js.Dynamic): Vector[js.Dynamic] =
    val gap = 12.0
    val start = picturedBounds(scripts).fold((scripts.left().asInstanceOf[Double] + gap, scripts.top().asInstanceOf[Double] + gap))(
      (left, top, _, height) => (left, top + height + gap))
    customBlockDefinitions(ide).foldLeft((start._2, Vector.empty[js.Dynamic])) { case ((y, hats), definition) =>
      val hat = js.Dynamic.newInstance(js.Dynamic.global.selectDynamic("PrototypeHatBlockMorph"))(definition)
      val body = definition.selectDynamic("body")
      if !js.isUndefined(body) && body != null then hat.nextBlock(body.selectDynamic("expression").fullCopy())
      hat.setPosition(new SnapPoint(start._1, y))
      scripts.add(hat)
      (hat.fullBounds().bottom().asInstanceOf[Double] + gap, hats :+ hat)
    }._2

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
          if rest.trim.isEmpty || scala.util.Try {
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

  private def createPreviewEditor(world: WorldMorph, xml: String): IDEMorph =
    installPrimitiveTableAdditions()
    val ide = Snap.editor(js.Dynamic.literal(
      noUserSettings = true,
      noAutoFill = true,
      noCloud = true,
      noExitWarning = true,
      preserveTitle = true
    )).createLoadedInstance()
    ide.openIn(world)
    val project = canonicalXml(xml)
    ide.rawOpenProjectString(project)
    ensureMissingGlobalVariables(ide, project, refreshPalette = false)
    ide

  /** Replace this editor instance's primitive provider, rather than mutating
    * SpriteMorph.prototype.blockTemplates globally. Multiple editors can therefore use different
    * exercise libraries on the same page.
    */
  private[SnapEditor] def preserveKeyboardState[A](render: => A): A = {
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
