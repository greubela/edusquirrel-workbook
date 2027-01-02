package it.evadid.homepage.webElements.editor.code

import scala.scalajs.js

/** DOM tests of elements that draw on canvases. jsdom has no 2D canvas: a canvas gets a context whose settings keep their
  * values, whose pixel buffers are blank and whose other methods draw nothing.
  */
trait CanvasDomSuite extends EditorDomSuite {
  private val canvasPrototype = EditorDomSuite.window.HTMLCanvasElement.prototype
  private val savedGetContext = js.Object.getOwnPropertyDescriptor(canvasPrototype.asInstanceOf[js.Object], "getContext")
  private val blankPixels: js.Function2[Double, Double, js.Dynamic] = (width, height) =>
    js.Dynamic.literal(width = width, height = height, data = new js.typedarray.Uint8ClampedArray((width * height * 4).toInt))
  private val drawingNothing: js.Dynamic = js.Dynamic.newInstance(js.Dynamic.global.Proxy)(
    js.Dynamic.literal(lineWidth = 1, globalAlpha = 1, font = "", textAlign = "", fillStyle = "", strokeStyle = "",
      createImageData = blankPixels, getImageData = ((_: Double, _: Double, width: Double, height: Double) => blankPixels(width, height)): js.Function4[Double, Double, Double, Double, js.Dynamic]),
    js.Dynamic.literal(get = ((target: js.Dynamic, name: js.Any) =>
      if js.Object.hasProperty(target.asInstanceOf[js.Object], name.toString) then target.selectDynamic(name.toString)
      else ((_: js.Any) => js.Dynamic.literal(width = 0)): js.Function1[js.Any, js.Dynamic]): js.Function2[js.Dynamic, js.Any, js.Any]))

  override def beforeAll(): Unit = {
    super.beforeAll()
    canvasPrototype.updateDynamic("getContext")(((_: js.Any) => drawingNothing): js.Function1[js.Any, js.Dynamic])
  }

  override def afterAll(): Unit = {
    if js.isUndefined(savedGetContext) then js.special.delete(canvasPrototype, "getContext")
    else js.Object.defineProperty(canvasPrototype.asInstanceOf[js.Object], "getContext", savedGetContext)
    super.afterAll()
  }
}
