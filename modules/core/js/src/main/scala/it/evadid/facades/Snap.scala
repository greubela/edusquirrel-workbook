package it.evadid.facades

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.annotation.*

object Snap {
  /** Native types used by the mounted Snap editor and its previews. */
  @js.native
  @JSGlobal("Color")
  class SnapColor(r0: Double = js.native, g0: Double = js.native, b0: Double = js.native, a0: Double = js.native) extends js.Object

  @js.native
  @JSGlobal("Point")
  class SnapPoint(x0: Double = js.native, y0: Double = js.native) extends js.Object:
    var x: Double = js.native
    var y: Double = js.native


  @js.native
  @JSGlobal("Morph")
  class Morph() extends js.Object:
    var color: SnapColor = js.native
    var isDraggable: Boolean = js.native


    def width(): Double = js.native

    def height(): Double = js.native

    def extent(): SnapPoint = js.native

    def setExtent(point: SnapPoint): Unit = js.native

    def fullImage(): dom.HTMLCanvasElement = js.native

    def fixLayout(): Unit = js.native

    def fullChanged(): Unit = js.native

    def destroy(): Unit = js.native

  @js.native
  @JSGlobal("WorldMorph")
  class WorldMorph(canvas0: dom.HTMLCanvasElement, fillPage: Boolean = js.native) extends Morph:
    /** The canvas to which Morphic attaches its input listeners. */
    var worldCanvas: dom.HTMLCanvasElement = js.native
    /** Hidden textarea through which Morphic receives keyboard and IME input. */
    var keyboardHandler: dom.HTMLTextAreaElement = js.native
    /** Active text cursor while editing an input slot; null when not typing. */
    var cursor: js.Any | Null = js.native

    def doOneCycle(): Unit = js.native

    /** Commit the active text cursor (writes textarea into the target morph). */
    def stopEditing(): Unit = js.native

  @js.native
  @JSGlobal("ThreadManager")
  class ThreadManager() extends js.Object:
    var processes: js.Array[js.Any] = js.native

  @js.native
  @JSGlobal("StageMorph")
  class StageMorph() extends Morph:
    var threads: ThreadManager = js.native
    var isFastTracked: Boolean = js.native

    def clearPenTrails(): Unit = js.native

    def penTrails(): dom.HTMLCanvasElement = js.native

  @js.native
  @JSGlobal("IDE_Morph")
  class IDEMorph(config: js.Object = js.native) extends Morph:
    var currentSprite: SpriteMorph = js.native
    var stage: StageMorph = js.native

    def openIn(world: WorldMorph): Unit = js.native

    def getProjectXML(): String = js.native

    val serializer: js.Dynamic = js.native
    var loadNewProject: Boolean = js.native
    var onNextStep: js.Function0[Unit] | Null = js.native

    def setLanguage(language: String, callback: js.Function0[Unit], noSave: Boolean): Unit = js.native

    def setTranslation(language: String, callback: js.Function0[Unit]): Unit = js.native

    def reflectLanguage(language: String, callback: js.Function0[Unit], noSave: Boolean): Unit = js.native

    def rawOpenProjectString(projectXML: String): Unit = js.native

    def refreshPalette(shouldIgnorePosition: Boolean = js.native): Unit = js.native

    def flushPaletteCache(): Unit = js.native

    def createCategories(): Unit = js.native

    def runScripts(): Unit = js.native

    def stopAllScripts(): Unit = js.native

  @js.native
  @JSGlobal("SpriteMorph")
  class SpriteMorph() extends Morph:
    var scripts: ScriptsMorph = js.native
    var paletteCache: js.Dictionary[js.Any] = js.native

  @js.native
  @JSGlobal("SyntaxElementMorph")
  class SyntaxElementMorph() extends Morph:
    var isTemplate: Boolean = js.native

    def inputs(): js.Array[InputMorph] = js.native

  @js.native
  @JSGlobal("BlockMorph")
  class BlockMorph() extends SyntaxElementMorph:
    var category: String = js.native

    def setSpec(spec: String): Unit = js.native

    def parts(): js.Array[Morph] = js.native

  @js.native
  @JSGlobal("ReporterBlockMorph")
  class ReporterBlockMorph(isPredicate0: Boolean = js.native) extends BlockMorph

  @js.native
  @JSGlobal("ScriptsMorph")
  class ScriptsMorph() extends Morph:

    def scriptsPicture(): js.UndefOr[dom.HTMLCanvasElement] = js.native

  @js.native
  @JSGlobal("ArgMorph")
  class ArgMorph(`type`: String = js.native) extends SyntaxElementMorph

  type InputMorph = ArgMorph | ReporterBlockMorph

  @js.native trait KeyboardInput extends dom.HTMLTextAreaElement {
    var selectionDirection: String = js.native

    def setSelectionRange(start: Int, end: Int, direction: String): Unit = js.native
  }

  /** Snap's scripts in the order Snap's own page runs them, without those an embedded editor does not use. They are
    * Snap as published ([[SnapPrototypePatch]]); the
    * script that builds the plain Snap page for the tools (`tools/dev/snap-page.mjs`) lists them too, as Node cannot
    * read this list.
    */
  private val scripts = List("morphic.js", "symbols.js", "widgets.js", "blocks.js", "threads.js", "objects.js",
    "scenes.js", "gui.js", "paint.js", "lists.js", "byob.js", "tables.js", "sketch.js", "video.js", "maps.js",
    "extensions.js", "xml.js", "store.js", "locale.js", "cloud.js", "api.js", "embroider.js").map("turtlestitchsrc/" + _)

  /** Where Snap finds its own resources (`IDE_Morph.resourceURL`): its translations lie in `locale/` below it. */
  private def runtimeDirectory: String = FetchFromRemote.resourceUrl("programs/20260212TurtleStitch")

  private def resource(path: String): NativeResource.Script =
    NativeResource.Script(s"$runtimeDirectory/$path")

  /** Snap's scripts, run in order, then adapted ([[install]]). */
  private lazy val runtime = NativeRuntime(scripts.map(resource), () => available, _ => install())

  def preload(): Future[Unit] = runtime.preload()

  @js.native
  @JSGlobal("SnapTranslator")
  private object Translator extends js.Object {
    var language: String = js.native
    val dict: js.Dictionary[js.Dictionary[js.Any]] = js.native
  }

  @js.native
  @JSGlobal("SpriteMorph.prototype")
  private object SpritePrototype extends js.Object {
    def initBlocks(): Unit = js.native
  }

  /** Keep dictionaries loaded: Snap's own setLanguage unloads other locales and
    * asynchronously reopens projects, which races with independent previews.
    */
  def preloadLanguage(language: HumanLanguage): Future[Unit] = languageRuntime(language).preload()

  /** [[preloadLanguage]] without deadline: for what waits passively, such as a preview. */
  def loadedLanguage(language: HumanLanguage): Future[Unit] = languageRuntime(language).loaded()

  private def languageRuntime(language: HumanLanguage): NativeRuntime = {
    val code = language.localeCode
    if code == "en" then runtime
    else NativeRuntime(scripts.map(resource) :+ resource(s"locale/lang-$code.js"),
      // Snap lists every language in its dictionary before loading one, so only the shared load knows it has run.
      () => false, _ => install())
  }

  /** Called synchronously at the drawing boundary after preloadLanguage. */
  def useLanguage(language: HumanLanguage): Unit = {
    val code = language.localeCode
    require(Translator.dict.contains(code), s"Snap language '$code' has not been loaded")
    if Translator.language != code then {
      Translator.language = code
      SpritePrototype.initBlocks()
    }
  }

  /** Adds `label` as the translation of the block label `spec` to Snap's dictionary of `languageCode`, if Snap and that
    * language are loaded; Snap reads it when it next builds its blocks ([[useLanguage]] rebuilds them after loading a
    * language).
    */
  def addTranslation(languageCode: String, spec: String, label: String): Unit =
    if !js.isUndefined(js.Dynamic.global.globalThis.selectDynamic("SnapTranslator")) then
      Translator.dict.get(languageCode).foreach(_.update(spec, label))

  /** Refresh the existing IDE using a dictionary already loaded by the facade. */
  def changeLanguage(ide: IDEMorph, language: HumanLanguage, completed: js.Function0[Unit]): Unit = {
    ide.loadNewProject = false
    ide.reflectLanguage(language.localeCode, completed, true)
  }

  /** Guard the serializer itself, including Snap's internal language-refresh export.
    * Changing only the translator during this synchronous call avoids GUI rebuilds.
    */
  private[evadid] def protectSerialization(serializer: js.Dynamic): Unit =
    SnapPrototypePatch.wrap(serializer, "serialize", "english") { original =>
      val guarded: js.ThisFunction2[js.Dynamic, js.Any, js.UndefOr[Boolean], String] =
        (receiver: js.Dynamic, value: js.Any, forBlocksLibrary: js.UndefOr[Boolean]) => {
          val language = Translator.language
          Translator.language = "en"
          try original.applyDynamic("call")(receiver, value, forBlocksLibrary).asInstanceOf[String]
          finally Translator.language = language
        }
      guarded
    }

  private def available: Boolean = {
    val serializer = js.Dynamic.global.globalThis.selectDynamic("SnapSerializer")
    js.typeOf(serializer) == "function" &&
      SnapPrototypePatch.isPatched(serializer.selectDynamic("prototype"), "loadProjectModel", AppNameKey)
  }

  private def dependency[T](create: => T): ExternalDependency[T] = runtime.dependency(create)

  def world(canvas: dom.HTMLCanvasElement): ExternalDependency[WorldMorph] =
    dependency(new WorldMorph(canvas, false))

  /** A new IDE with `config`; Snap resolves its own resources, such as translations, against [[runtimeDirectory]]. */
  def editor(config: js.Object): ExternalDependency[IDEMorph] =
    dependency {
      val ide = new IDEMorph(js.Dynamic.global.Object.assign(js.Dynamic.literal(path = runtimeDirectory), config)
        .asInstanceOf[js.Object])
      protectSerialization(ide.serializer)
      ide
    }

  @js.native
  @JSGlobal("PushButtonMorph")
  class Button(target: js.Any, action: js.Function0[Unit], label: String) extends Morph

  @js.native
  @JSGlobal("DialogBoxMorph")
  class Dialog(target: js.Any, action: js.Any, owner: js.Any) extends Morph

  @js.native
  @JSGlobal("MenuMorph")
  class Menu(action: js.Any, environment: js.Any, owner: js.Any) extends Morph

  def button(action: js.Function0[Unit], label: String): ExternalDependency[Button] =
    dependency(new Button(null, action, label))

  def dialog(action: js.Any, owner: js.Any = null): ExternalDependency[Dialog] =
    dependency(new Dialog(null, action, owner))

  def menu(action: js.Any, owner: js.Any): ExternalDependency[Menu] =
    dependency(new Menu(action, null, owner))

  private val AppNameKey = "appName"

  /** Adaptations of the whole runtime, made once after its scripts ran. */
  private def install(): Unit = {
    val serializer = js.Dynamic.global.globalThis.selectDynamic("SnapSerializer")
    require(js.typeOf(serializer) == "function", "SnapSerializer is unavailable after runtime loading")
    patchSerializer(serializer.selectDynamic("prototype"))
    withoutCloud()
  }

  /** Embedded editors have no Snap cloud. The IDE's `noCloud` setting acts only after `openIn` has started a login
    * request, so every new cloud client starts disabled.
    */
  private def withoutCloud(): Unit = {
    val cloud = js.Dynamic.global.globalThis.selectDynamic("Cloud")
    if js.typeOf(cloud) == "function" then
      SnapPrototypePatch.wrap(cloud.selectDynamic("prototype"), "init", "disabled") { original =>
        val disabled: js.ThisFunction0[js.Dynamic, Unit] = client => {
          original.applyDynamic("call")(client)
          client.applyDynamic("disable")()
        }
        disabled
      }
  }

  /** Projects from other applications load under this application's name, so Snap does not reject them. */
  private[evadid] def patchSerializer(prototype: js.Dynamic): Unit = {
    require(js.typeOf(prototype.selectDynamic("loadProjectModel")) == "function", "SnapSerializer.loadProjectModel is unavailable")
    SnapPrototypePatch.wrap(prototype, "loadProjectModel", AppNameKey) { original =>
      val patched: js.ThisFunction3[js.Dynamic, js.Dynamic, js.Any, js.Any, js.Any] =
        (serializer: js.Dynamic, xml: js.Dynamic, ide: js.Any, remixId: js.Any) => {
          val attributes: js.Dynamic = if xml == null || js.isUndefined(xml) then null
          else xml.selectDynamic("attributes")
          val sourceApp = if attributes == null || js.isUndefined(attributes) then js.undefined
          else attributes.selectDynamic("app")
          val targetApp = serializer.selectDynamic("app")
          if js.typeOf(sourceApp) == "string" && js.typeOf(targetApp) == "string" then {
            val source = sourceApp.asInstanceOf[String]
            val target = targetApp.asInstanceOf[String]
            val sourceName = source.takeWhile(_ != ' ')
            val targetName = target.takeWhile(_ != ' ')
            if sourceName.nonEmpty && targetName.nonEmpty && sourceName != targetName then
              attributes.updateDynamic("app")(target)
          }
          original.applyDynamic("call")(serializer, xml, ide, remixId)
        }
      patched
    }
  }
}
