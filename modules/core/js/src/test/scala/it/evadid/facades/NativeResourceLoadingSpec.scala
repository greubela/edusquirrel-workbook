package it.evadid.facades

import it.evadid.facades.BrowserScripts.*
import it.evadid.core.util.browser.{FetchFromRemote, JsDomSuite}
import it.evadid.core.util.browser.NativeResource
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import org.scalajs.dom
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** [[FetchFromRemote.getAsResource]]: native code run once per page, shared and retried. */
class NativeResourceLoadingSpec extends JsDomSuite {
  private def headScripts(src: String) = dom.document.head.querySelectorAll(s"script[src='$src']").length

  private def remote(importModule: String => Future[js.Any] = _ => Future.failed(new IllegalStateException("no modules"))) =
    FetchFromRemote(Logger.withNameAndPrefixes(Some("resources"), PrintToStdLogger.printNothing), JSExecutionContext.queue,
      importModule)

  test("hints insert one low-priority link per resource URL") {
    val urls = List("http://localhost/preload/a.js", "http://localhost/preload/b.js")
    val fetch = remote()
    fetch.hint(urls.map(NativeResource.Script(_)))
    fetch.hint(urls.reverse.map(NativeResource.Script(_)))
    fetch.hint(Seq(NativeResource.Module("http://localhost/preload/m.js")))
    val links = urls.map(url => dom.document.head.querySelectorAll(s"link[href='$url']"))
    assertEquals(links.map(_.length), List(1, 1))
    val link = links.head(0).asInstanceOf[dom.html.Link]
    assertEquals(link.rel, "preload")
    assertEquals(link.getAttribute("as"), "script")
    assertEquals(link.getAttribute("fetchpriority"), "low")
    assertEquals(dom.document.head.querySelector("link[href='http://localhost/preload/m.js']").asInstanceOf[dom.html.Link].rel,
      "modulepreload")
  }

  test("a script run is shared by concurrent callers and inserted once") {
    val script = NativeResource.Script("http://localhost/load/shared.js")
    val fetch = remote()
    BrowserScripts.using(_ => Pending) { scripts =>
      val first = fetch.getAsResource(script)
      val second = fetch.getAsResource(script)
      val inserted = dom.document.head.querySelector(s"script[src='${script.url}']").asInstanceOf[dom.html.Script]
      assert(!inserted.async)
      assertEquals(inserted.getAttribute("fetchpriority"), "low")
      tick().flatMap { _ =>
        assert(!first.isCompleted)
        scripts.complete(script.url)
        first.zip(second)
      }.flatMap(_ => fetch.getAsResource(script)).map { _ =>
        assertEquals(headScripts(script.url), 1, "successful runs stay shared")
      }
    }
  }

  test("a failed script is removed so a later request runs it again; an overdue one keeps loading for the next request") {
    val url = "http://localhost/load/flaky.js"
    val attempts = js.Array[String]()
    val fetch = remote()
    BrowserScripts.using { src => attempts.push(src); if attempts.length == 1 then Fail else Pending } { scripts =>
      fetch.getAsResource(NativeResource.Script(url)).failed.flatMap(error => tick().map(_ => error)).flatMap { error =>
        assertEquals(error.getMessage, s"Failed to load $url")
        assertEquals(headScripts(url), 0)
        fetch.getAsResource(NativeResource.Script(url, deadlineMillis = 1)).failed
      }.flatMap { error =>
        assert(error.getMessage.contains("timed out"))
        assertEquals(headScripts(url), 1, "an overdue script is not removed")
        val later = fetch.getAsResource(NativeResource.Script(url))
        scripts.complete(url)
        later
      }.map { _ =>
        assertEquals(attempts.toList, List(url, url), "the later request shares the overdue run")
      }
    }
  }

  test("ordered resources run one after another, yield module namespaces and stop after a failure") {
    val base = "http://localhost/ordered/"
    val executed = js.Array[String]()
    val namespace = js.Dynamic.literal(name = "module")
    val fetch = remote(url => Future.successful(if url == base + "m.js" then namespace else js.undefined))
    BrowserScripts.using { src =>
      if src.endsWith("broken.js") then Fail else Load(() => executed.push(src.stripPrefix(base)))
    } { scripts =>
      fetch.getAsResources(List(NativeResource.Script(base + "one.js"), NativeResource.Script(base + "two.js"),
        NativeResource.Module(base + "m.js"))).flatMap { results =>
        assertEquals(executed.toList, List("one.js", "two.js"))
        assert(results.last eq namespace)
        assertEquals(dom.document.head.querySelectorAll(s"link[href='${base}two.js']").length, 1)
        fetch.getAsResources(List("one.js", "broken.js", "three.js").map(name => NativeResource.Script(base + name))).failed
      }.map { error =>
        assert(error.getMessage.contains("broken.js"))
        assert(!scripts.scripts.contains(base + "three.js"), "a script after a failed dependency must not run")
        assertEquals(executed.toList, List("one.js", "two.js"))
      }
    }
  }

  test("a module import is shared, and a failed one is imported again") {
    val imports = js.Array[String]()
    val fetch = remote(url => {
      imports.push(url)
      if imports.length == 1 then Future.failed(new IllegalStateException("offline")) else Future.successful(js.Dynamic.literal())
    })
    val module = NativeResource.Module("http://localhost/m.js")
    fetch.getAsResource(module).failed.flatMap(_ => fetch.getAsResource(module).zip(fetch.getAsResource(module)))
      .map(_ => assertEquals(imports.length, 2))
  }

  test("a runtime whose module misses its deadline fails its preload but is loaded and installed once the module arrives") {
    val arrival = scala.concurrent.Promise[js.Any]()
    val fetch = remote(_ => arrival.future)
    val installed = js.Array[js.Any]()
    val runtime = NativeRuntime(Seq(NativeResource.Module("http://localhost/late.js", deadlineMillis = 1)),
      () => installed.nonEmpty, results => installed.push(results.head), () => fetch)
    val namespace = js.Dynamic.literal(name = "late")
    val waiting = runtime.loaded()
    runtime.preload().failed.flatMap { error =>
      assert(error.getMessage.contains("timed out"))
      assert(!runtime.available())
      assert(!waiting.isCompleted, "loaded() has no deadline")
      arrival.success(namespace)
      waiting
    }.map { _ =>
      assert(runtime.available(), "the late module is installed")
      assert(installed.head eq namespace)
    }
  }

  test("site resources resolve against the client script or the page location") {
    assertEquals(FetchFromRemote.siteRoot, "http://localhost/")
    assertEquals(FetchFromRemote.resourceUrl("programs/x.js"), "http://localhost/resources/programs/x.js")
    assertEquals(FetchFromRemote.workerUrl, "http://localhost/artifacts/newest/worker.js")
    val client = dom.document.createElement("script").asInstanceOf[dom.html.Script]
    client.setAttribute("data-eva-client", "")
    client.src = "https://cdn.example.org/site/artifacts/newest/client.js"
    dom.document.body.appendChild(client)
    try {
      assertEquals(FetchFromRemote.siteRoot, "https://cdn.example.org/site/")
      assertEquals(FetchFromRemote.resourceUrl("a b.js"), "https://cdn.example.org/site/resources/a%20b.js")
    } finally client.remove()
  }
}
