package it.evadid.homepage.webElements.facades

import com.raquo.airstream.state.Var
import it.evadid.facades.{EvaExternalDependency, ExternalDependency, PyodideLoader, PyodideModule}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class ExternalDependenciesSpec extends EditorDomSuite {
  test("preloading never allocates an instance; creation waits for readiness") {
    val loaded = Var(false)
    val creations = Var(0)
    val gate = Promise[Unit]()
    val dependency: EvaExternalDependency[Int] = new ExternalDependency(
      () => gate.future.map { _ => loaded.set(true) }, () => loaded.now(),
      () => {
        creations.update(_ + 1);
        creations.now()
      })
    val preloaded = dependency.preload()
    val created = dependency.createInstance()
    assertEquals(creations.now(), 0)
    assert(!created.isCompleted)
    gate.success(())
    preloaded.flatMap(_ => created).map { instance =>
      assertEquals(instance, 1)
      assertEquals(creations.now(), 1)
    }
  }

  test("ready dependencies create independent consumer-owned handles") {
    val dependency = new ExternalDependency(() => Future.unit, () => true, () => new Object)
    for {
      a <- dependency.createInstance()
      b <- dependency.createInstance()
    } yield assert(a ne b)
  }

  test("a failed preload cannot allocate and a later call can retry") {
    val available = Var(false)
    val failed = Var(true)
    val creations = Var(0)
    val dependency = new ExternalDependency(
      () => if failed.now() then Future.failed(IllegalStateException("offline"))
      else {
        available.set(true);
        Future.unit
      },
      () => available.now(), () => {
        creations.update(_ + 1);
        creations.now()
      })
    dependency.createInstance().failed.flatMap { error =>
      assertEquals(error.getMessage, "offline")
      assertEquals(creations.now(), 0)
      failed.set(false)
      dependency.createInstance().map(value => assertEquals(value, 1))
    }
  }

  test("synchronous creation requires readiness; constructor failures are failed futures") {
    val unavailable = new ExternalDependency(() => Future.unit, () => false, () => new Object)
    intercept[IllegalArgumentException](unavailable.createLoadedInstance())
    val broken = new ExternalDependency[Object](() => Future.unit, () => true,
      () => throw IllegalStateException("constructor failed"))
    broken.createInstance().failed.map(error => assertEquals(error.getMessage, "constructor failed"))
  }

  test("Pyodide imports its ES module once, preloading creates no interpreter and each instance is fresh") {
    val imports = Var(List.empty[String])
    val indexUrls = Var(List.empty[String])
    val module = js.Dynamic.literal(loadPyodide = ((options: js.Dynamic) => {
      indexUrls.update(_ :+ options.indexURL.asInstanceOf[String])
      js.Promise.resolve(js.Dynamic.literal())
    }): js.Function1[js.Dynamic, js.Promise[js.Dynamic]]).asInstanceOf[PyodideModule]
    val loader = PyodideLoader("https://cdn.example/pyodide/", url => {
      imports.update(_ :+ url);
      js.Promise.resolve(module)
    })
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

  test("a failed Pyodide import fails its consumers and the next call imports again") {
    val attempts = Var(0)
    val module = js.Dynamic.literal(loadPyodide = ((_: js.Dynamic) => js.Promise.resolve(js.Dynamic.literal()))
      : js.Function1[js.Dynamic, js.Promise[js.Dynamic]]).asInstanceOf[PyodideModule]
    val loader = PyodideLoader("https://cdn.example/pyodide/", _ => {
      attempts.update(_ + 1)
      if attempts.now() == 1 then js.Promise.reject(js.Error("offline")) else js.Promise.resolve(module)
    })
    loader.createInstance().failed.flatMap { _ =>
      loader.createInstance().map(_ => assertEquals(attempts.now(), 2))
    }
  }

}
