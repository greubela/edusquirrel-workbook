package it.evadid.facades

import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource
import it.evadid.core.util.error.{FailureCause, SerializedException}
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

@js.native trait PyodideRuntime extends js.Object {
  def registerJsModule(name: String, module: js.Dictionary[js.Any]): Unit = js.native

  def setStdout(options: js.Object): Unit = js.native

  def setStderr(options: js.Object): Unit = js.native

  def runPython(code: String): js.Any = js.native

  def runPythonAsync(code: String, options: js.Object): js.Promise[js.Any] = js.native

  def toPy(value: js.Any): js.Dynamic = js.native

  def loadPackage(packages: js.Array[String]): js.Promise[js.Any] = js.native

  def loadPackagesFromImports(code: String): js.Promise[js.Any] = js.native
}

/** The exports of Pyodide's ES module `pyodide.mjs`. */
@js.native trait PyodideModule extends js.Object {
  def loadPyodide(options: js.Object): js.Promise[PyodideRuntime] = js.native
}

/** Imports Pyodide's ES module through `fetch` ([[FetchFromRemote.getAsResource]], which shares the import and retries a
  * failed one). Each instance is a new interpreter that its consumer owns. Pyodide 314 and later run only on the page or
  * in module workers. A runtime that cannot be loaded (its files did not arrive) fails as
  * [[FailureCause.Unreachable]].
  */
class PyodideLoader(val indexUrl: String, fetch: () => FetchFromRemote = () => FetchFromRemote.singleton)
  extends EvaExternalDependency[PyodideRuntime] {
  private def module(): Future[PyodideModule] =
    Future.fromTry(Try(fetch().getAsResource(NativeResource.Module(indexUrl + "pyodide.mjs")))).flatten
      .map(_.asInstanceOf[PyodideModule])

  override def preload(): Future[Unit] = unreachable(module().map(_ => ()))

  override def createInstance(): Future[PyodideRuntime] =
    unreachable(module().flatMap(_.loadPyodide(js.Dynamic.literal(indexURL = indexUrl)).toFuture))

  private def unreachable[A](loading: Future[A]): Future[A] = loading.recoverWith { case error =>
    Future.failed(SerializedException.failed(FailureCause.Unreachable, s"Pyodide could not be loaded from $indexUrl", Some(error)))
  }
}

object Pyodide extends PyodideLoader("https://cdn.jsdelivr.net/pyodide/v314.0.8/full/")
