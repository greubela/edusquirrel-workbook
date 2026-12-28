package it.evadid.facades

import it.evadid.core.util.browser.JsDomSuite
import org.scalajs.dom
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class WorkersSpec extends JsDomSuite {
  private def created = FakeWorker.created.toList

  test("workers start as module workers with their script URL") {
    FakeWorker.installed {
      val url = "http://localhost/artifacts/newest/worker.js"
      Workers.module(url).createInstance().map { module =>
        assertEquals(created.map(_.url), List(url))
        assertEquals(created.head.options.get.selectDynamic("type").asInstanceOf[String], "module")
        assert(module.asInstanceOf[js.Any] eq created.head)
        assertEquals(dom.document.head.querySelectorAll(s"link[rel='preload'][href='$url']").length, 1)
      }
    }
  }

  test("preheated workers are handed out once, only for their script, and the pool only refills unclaimed capacity with workers it could create") {
    FakeWorker.installed {
      val url = "http://localhost/pool/worker.js"
      Workers.preheat(2, url)
      Workers.preheat(2, url)
      assertEquals(created.size, 2, "preheating is idempotent for the same capacity")
      assert(created.forall(_.options.get.selectDynamic("type").asInstanceOf[String] == "module"), "pooled workers are module workers")
      val first = Workers.takeOrCreate(url)
      val second = Workers.takeOrCreate(url)
      assertEquals(List(first, second).map(_.asInstanceOf[js.Any]), created.take(2).map(_.asInstanceOf[js.Any]))
      val third = Workers.takeOrCreate(url)
      assertEquals(created.size, 3, "an empty pool creates a worker on demand")
      assert(third.asInstanceOf[js.Any] eq created(2))
      Workers.preheat(4, url)
      assertEquals(created.size, 4, "three claimed workers leave room for one more")
      Workers.preheat(3, url)
      assertEquals(created.size, 4)
      FakeWorker.failConstruction.set(true)
      Workers.preheat(6, url)
      FakeWorker.failConstruction.set(false)
      assertEquals(created.size, 6, "two refused workers were attempted")
      assert(Workers.takeOrCreate(url).asInstanceOf[js.Any] eq created(3), "the pooled worker is still handed out")
      assert(Workers.takeOrCreate(url).asInstanceOf[js.Any] eq created(6), "refused workers were not pooled")
      Workers.preheat(6, url) // one worker of `url` waits in the pool
      val other = Workers.takeOrCreate("http://localhost/other/worker.js")
      assert(created.last.url == "http://localhost/other/worker.js" && (other.asInstanceOf[js.Any] eq created.last), "a worker of another script is never handed out")
      Future.unit
    }
  }
}
