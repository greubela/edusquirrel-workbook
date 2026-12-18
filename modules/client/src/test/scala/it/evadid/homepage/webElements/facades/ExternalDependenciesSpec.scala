package it.evadid.homepage.webElements.facades

import com.raquo.airstream.state.Var
import it.evadid.facades.{EvaExternalDependency, NativeRuntime, PyodideLoader, PyodideModule}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class ExternalDependenciesSpec extends EditorDomSuite {
  /** A fetcher whose module imports `importModule` answers. */
  private def remote(importModule: String => Future[js.Any]) =
    FetchFromRemote(Logger.withNameAndPrefixes(Some("dependencies"), PrintToStdLogger.printNothing), JSExecutionContext.queue,
      importModule)

  private val module = NativeResource.Module("https://cdn.example/runtime.mjs")

  test("preloading never allocates an instance; creation waits for readiness") {
    val loaded = Var(false)
    val creations = Var(0)
    val gate = Promise[js.Any]()
    val fetch = remote(_ => gate.future)
    val dependency: EvaExternalDependency[Int] = NativeRuntime(Seq(module), () => loaded.now(), _ => loaded.set(true),
      () => fetch).dependency {
      creations.update(_ + 1)
      creations.now()
    }
    val preloaded = dependency.preload()
    val created = dependency.createInstance()
    assertEquals(creations.now(), 0)
    assert(!created.isCompleted)
    gate.success(js.Dynamic.literal())
    preloaded.flatMap(_ => created).map { instance =>
      assertEquals(instance, 1)
      assertEquals(creations.now(), 1)
    }
  }

  test("ready dependencies create independent consumer-owned handles") {
    val dependency = NativeRuntime(Nil, () => true).dependency(new Object)
    for {
      a <- dependency.createInstance()
      b <- dependency.createInstance()
    } yield assert(a ne b)
  }

  test("a failed preload cannot allocate and a later call can retry") {
    val available = Var(false)
    val creations = Var(0)
    val attempts = Var(0)
    val fetch = remote(_ => {
      attempts.update(_ + 1)
      if attempts.now() == 1 then Future.failed(IllegalStateException("offline")) else Future.successful(js.Dynamic.literal())
    })
    val dependency = NativeRuntime(Seq(module), () => available.now(), _ => available.set(true), () => fetch).dependency {
      creations.update(_ + 1)
      creations.now()
    }
    dependency.createInstance().failed.flatMap { error =>
      assertEquals(error.getMessage, "offline")
      assertEquals(creations.now(), 0)
      dependency.createInstance().map(value => assertEquals(value, 1))
    }
  }

  test("synchronous creation requires readiness; constructor failures are failed futures") {
    val unavailable = NativeRuntime(Nil, () => false).dependency(new Object)
    intercept[IllegalArgumentException](unavailable.createLoadedInstance())
    val broken = NativeRuntime(Nil, () => true).dependency[Object](throw IllegalStateException("constructor failed"))
    broken.createInstance().failed.map(error => assertEquals(error.getMessage, "constructor failed"))
  }

  test("Pyodide imports its ES module once, preloading creates no interpreter and each instance is fresh") {
    val imports = Var(List.empty[String])
    val indexUrls = Var(List.empty[String])
    val pyodide = js.Dynamic.literal(loadPyodide = ((options: js.Dynamic) => {
      indexUrls.update(_ :+ options.indexURL.asInstanceOf[String])
      js.Promise.resolve(js.Dynamic.literal())
    }): js.Function1[js.Dynamic, js.Promise[js.Dynamic]]).asInstanceOf[PyodideModule]
    val fetch = remote(url => {
      imports.update(_ :+ url)
      Future.successful(pyodide)
    })
    val loader = PyodideLoader("https://cdn.example/pyodide/", () => fetch)
    loader.preload().flatMap { _ =>
      assertEquals(indexUrls.now(), Nil)
      for {
        a <- loader.createInstance()
        b <- loader.createInstance()
      } yield {
        assert(a ne b)
        assertEquals(imports.now(), List("https://cdn.example/pyodide/pyodide.mjs"))
        assertEquals(indexUrls.now(), List.fill(2)("https://cdn.example/pyodide/"))
      }
    }
  }
}
