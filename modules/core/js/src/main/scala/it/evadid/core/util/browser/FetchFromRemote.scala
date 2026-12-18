package it.evadid.core.util.browser

import it.evadid.core.datastructures.file.{FileDescription, LoadedFile}
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.util.browser.FileFactory.{InternetResourceFileDescription, UploadedResourceFileDescription}
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import org.scalajs.dom

import java.io.IOException
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.scalajs.js.typedarray.ArrayBuffer
import scala.scalajs.js.Thenable.Implicits.*
import it.evadid.core.util.io.FetchFrom
import scala.scalajs.js.timers.{clearTimeout, setTimeout}
import scala.util.Try

/** Code the page runs rather than reads ([[FetchFromRemote.getAsResource]]). A caller that has waited `deadlineMillis`
  * gets a failure, but the load goes on: once it completes, the next request gets its result at once.
  */
enum NativeResource(val url: String, val deadlineMillis: Double) {

  /** A classic `<script>`: it defines globals and yields `undefined`. */
  case Script(override val url: String, override val deadlineMillis: Double = 30000) extends NativeResource(url, deadlineMillis)

  /** An ES module: it yields its namespace. */
  case Module(override val url: String, override val deadlineMillis: Double = 30000) extends NativeResource(url, deadlineMillis)
}

object FetchFromRemote {
  lazy val singleton = FetchFromRemote(
    Logger.withNameAndPrefixes(Some("FetchFromRemoteLogger"), PrintToStdLogger.printWarnAndError),
    ExecutionContext.global
  )

  /** The browser's own module import. */
  def importModule(url: String): Future[js.Any] = js.`import`[js.Any](url).toFuture

  /** The site's root: two folders above the client script marked `data-eva-client`. */
  def siteRoot: String = {
    val script = Option(dom.document.querySelector("script[data-eva-client]"))
      .map(_.asInstanceOf[dom.html.Script].src)
      .getOrElse(new dom.URL("../../artifacts/newest/client.js", dom.document.baseURI).href)
    new dom.URL("../../", script).href
  }

  /** The URL of `path` in the site's `resources` folder. */
  def resourceUrl(path: String): String = new dom.URL("resources/" + path, siteRoot).href

  def workerUrl: String = new dom.URL("artifacts/newest/worker.js", siteRoot).href
}

/** The browser's [[FetchFrom]]: fetches URLs, reads files the user chose or dropped and runs native code
  * ([[getAsResource]]). `importModule` imports an ES module (the browser's own import unless a test replaces it).
  */
case class FetchFromRemote(logger: Logger, ec: ExecutionContext,
    importModule: String => Future[js.Any] = FetchFromRemote.importModule) extends FetchFrom {

  given ExecutionContext = ec

  override def fetch(fileDescription: FileDescription, forceReload: Boolean): Future[LoadedFile] = cache.loadAsFuture(fileDescription, forceReload)

  private val cache: EvaDataCache[FileDescription, LoadedFile] = EvaDataCache(logger, AsyncCacheFunction(file => file.match {
  case u: UploadedResourceFileDescription => readFile(u.file).map(LoadedFile(file, _))
  case i: InternetResourceFileDescription => fetchBytes(i.url.href).map(LoadedFile(file, _))
  case _ => file.loadData()
  }))

  /** One run per resource, without deadline: a load that is merely slow is never started twice. */
  private val resources: EvaDataCache[NativeResource, js.Any] =
    EvaDataCache(logger, AsyncCacheFunction {
      case script: NativeResource.Script => runScript(script)
      case module: NativeResource.Module => Future.fromTry(Try(importModule(module.url))).flatten
    })

  /** Runs `resource` once per page and shares the run with every caller: a classic script yields `undefined`, a module
    * its namespace. A caller waits at most the resource's deadline; a failed run is retried by the next call.
    */
  def getAsResource(resource: NativeResource): Future[js.Any] = withinDeadline(resource, whenRun(resource))

  /** The shared run of `resource` (as [[getAsResource]]) without deadline: completes whenever the run does. */
  def whenRun(resource: NativeResource): Future[js.Any] = resources.loadAsFuture(resource match {
    // One run per URL, whatever deadline its callers wait.
    case script: NativeResource.Script => NativeResource.Script(script.url, 0)
    case module: NativeResource.Module => NativeResource.Module(module.url, 0)
  })

  /** Hints the browser to fetch all `ordered` resources at once, then runs them one after another; the first failure
    * stops the rest.
    */
  def getAsResources(ordered: Seq[NativeResource]): Future[Seq[js.Any]] = {
    hint(ordered)
    // The first resource starts at once; each later one when the previous has run.
    def runFrom(rest: List[NativeResource], results: Vector[js.Any]): Future[Seq[js.Any]] = rest match {
      case Nil => Future.successful(results)
      case next :: later => getAsResource(next).flatMap(result => runFrom(later, results :+ result))
    }
    runFrom(ordered.toList, Vector.empty)
  }

  /** Lets the browser fetch `resources` at low priority without running them; one hint per URL. */
  def hint(resources: Seq[NativeResource]): Unit = resources.foreach { resource =>
    val rel = resource match {
      case _: NativeResource.Script => "preload"
      case _: NativeResource.Module => "modulepreload"
    }
    if dom.document.head.querySelector(s"link[rel='$rel'][href='${resource.url}']") == null then {
      val link = dom.document.createElement("link").asInstanceOf[dom.html.Link]
      link.rel = rel
      if rel == "preload" then link.setAttribute("as", "script")
      link.setAttribute("fetchpriority", "low")
      link.href = resource.url
      dom.document.head.appendChild(link)
    }
  }

  private def withinDeadline(resource: NativeResource, loading: Future[js.Any]): Future[js.Any] = {
    val result = Promise[js.Any]()
    val timeout = setTimeout(resource.deadlineMillis) {
      result.tryFailure(new IOException(s"Loading timed out: ${resource.url}"))
    }
    loading.onComplete { outcome =>
      clearTimeout(timeout)
      result.tryComplete(outcome)
    }
    result.future
  }

  /** Inserts the script; it is removed again when it fails, so a retry inserts it anew. Scripts
    * are not `async`, so those inserted together run in insertion order.
    */
  private def runScript(resource: NativeResource.Script): Future[js.Any] = {
    val url = resource.url
    val loaded = Promise[js.Any]()
    val script = dom.document.createElement("script").asInstanceOf[dom.html.Script]
    script.async = false
    script.src = url
    script.setAttribute("fetchpriority", "low")
    script.onload = _ => loaded.trySuccess(js.undefined)
    script.addEventListener("error", (_: dom.Event) => loaded.tryFailure(new IOException(s"Failed to load $url")))
    loaded.future.failed.foreach(_ => script.remove())
    dom.document.head.appendChild(script)
    loaded.future
  }

  override def fetchBytes(url: String): Future[Array[Byte]] = {
    dom.fetch(url).toFuture
      .recoverWith { case err =>
        Future.failed(new IOException(s"Unknown Error while fetching '$url': ${err.toString}"))
      }(using ec)
      .flatMap { response =>
        if (!response.ok)
          Future.failed(new IOException(s"IO Error while fetching '$url': response status ${response.status}"))
        else
          response.arrayBuffer().toFuture.map(JsHelpers.decodeArrayBuffer).recoverWith { case err =>
            Future.failed(new IOException(s"Error loading buffer after fetching '$url': ${err.toString}"))
          }
      }
  }

  /** The bytes of a file the user chose or dropped, read by the browser's file reader. */
  def readFile(file: dom.File): Future[Array[Byte]] = {
    val p = Promise[Array[Byte]]()
    val reader = new dom.FileReader()
    reader.onload = (_: dom.Event) => p.trySuccess(JsHelpers.decodeArrayBuffer(reader.result.asInstanceOf[ArrayBuffer]))
    reader.onerror = (event: dom.Event) => p.tryFailure(new Exception(s"Could not read '${file.name}': ${event.toString}"))
    reader.readAsArrayBuffer(file)
    p.future
  }
}
