package it.evadid.facades

import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.js

object JSXGraph {
  @js.native trait Api extends js.Object {
    val JSXGraph: BoardFactory = js.native
  }

  @js.native trait BoardFactory extends js.Object {
    def initBoard(container: dom.Element, config: js.Object): Board = js.native

    def freeBoard(board: Board): Unit = js.native
  }

  @js.native trait Board extends js.Object {
    def create(kind: String, parents: js.Array[js.Any], config: js.Object): js.Dynamic = js.native

    def suspendUpdate(): Unit = js.native

    def unsuspendUpdate(): Unit = js.native

    def update(): Unit = js.native

    def setBoundingBox(box: js.Array[Double], keepaspectratio: Boolean): Board = js.native

    /** The board coordinates (x, y) of a pointer event. */
    def getUsrCoordsOfMouse(event: dom.Event): js.Array[Double] = js.native

    /** The element the board draws into. */
    val containerObj: dom.html.Element = js.native

    /** Pixels per board unit along x. */
    val unitX: Double = js.native
  }

  def available: Boolean = {
    val library = js.Dynamic.global.globalThis.selectDynamic("JXG")
    !js.isUndefined(library) && library != null
  }

  private lazy val runtime = NativeRuntime(
    Seq(NativeResource.Script(FetchFromRemote.resourceUrl("programs/20261004JSXGraph/jsxgraphcore.js"))), () => available)

  def preload(): Future[Unit] = runtime.preload()

  private def api: Api = js.Dynamic.global.globalThis.selectDynamic("JXG").asInstanceOf[Api]

  def board(container: dom.Element, config: js.Object): ExternalDependency[Board] =
    runtime.dependency(api.JSXGraph.initBoard(container, config))

  def free(board: Board): Unit = api.JSXGraph.freeBoard(board)
}
