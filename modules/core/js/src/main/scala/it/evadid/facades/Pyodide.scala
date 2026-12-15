package it.evadid.facades

import com.raquo.airstream.state.Var
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

@js.native trait PyodideRuntime extends js.Object {
  def unregisterJsModule(name: String): Unit = js.native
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

/** Imports Pyodide's ES module once and shares it; a failed import is retried by the next call. Each instance is a new
  * interpreter that its consumer owns. Pyodide 314 and later run only on the page or in module workers.
  */
class PyodideLoader(val indexUrl: String, importModule: String => js.Promise[PyodideModule])
  extends EvaExternalDependency[PyodideRuntime] {
  private val imported = Var(Option.empty[Future[PyodideModule]])

  private def module(): Future[PyodideModule] = imported.now().getOrElse {
    val loading = Future.fromTry(Try(importModule(indexUrl + "pyodide.mjs"))).flatMap(_.toFuture)
    imported.set(Some(loading))
    loading.failed.foreach(_ => imported.update(current => if current.contains(loading) then None else current))
    loading
  }

  override def preload(): Future[Unit] = module().map(_ => ())

  override def createInstance(): Future[PyodideRuntime] =
    module().flatMap(_.loadPyodide(js.Dynamic.literal(indexURL = indexUrl)).toFuture)
}

object Pyodide extends PyodideLoader("https://cdn.jsdelivr.net/pyodide/v314.0.8/full/",
  url => js.`import`[PyodideModule](url))
