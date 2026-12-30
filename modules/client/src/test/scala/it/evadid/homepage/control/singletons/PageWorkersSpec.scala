package it.evadid.homepage.control.singletons

import com.raquo.airstream.state.Var
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.vm.worker.WorkerCommands
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import scala.scalajs.js

class PageWorkersSpec extends EditorDomSuite {
  private val created = Var(0)
  private val posted = Var(Vector.empty[String])

  private class FakeWorker(url: String) extends js.Object {
    created.update(_ + 1)

    def postMessage(value: String): Unit = posted.update(_ :+ value)

    def terminate(): Unit = ()
  }

  test("page workers retain one execution client, whose worker starts with the page and loads Python at once") {
    val root = js.Dynamic.global.globalThis
    val previousWorker = root.selectDynamic("Worker")
    val window = org.scalajs.dom.window.asInstanceOf[js.Dynamic]
    val previousConfig = window.selectDynamic("EDUSQUIRREL_CLIENT_CONFIG")
    window.updateDynamic("EDUSQUIRREL_CLIENT_CONFIG")(js.Dynamic.literal(
      EDUSQUIRREL_BACKEND_MODULE_WORKERS = "1", EDUSQUIRREL_BACKEND_MODULE_WORKER_SCRIPT = "https://example.test/worker.js"))
    root.updateDynamic("Worker")(js.constructorOf[FakeWorker])
    try {
      val workers = PageWorkers()
      assertEquals(created.now(), 1, "the page claims or creates its execution worker as it starts")
      val client = workers.execution.getOrElse(fail("a page with workers has an execution worker"))
      assert(client.canExecuteCommand(ExecutionCommand(WorkerCommands.health.name, ujson.Obj())))
      assertEquals(created.now(), 1, "one worker serves its requests")
      assert(posted.now().exists(_.contains(WorkerCommands.loadPython.name)), "the worker loads Python ahead of the first check")
    } finally {
      window.updateDynamic("EDUSQUIRREL_CLIENT_CONFIG")(previousConfig)
      root.updateDynamic("Worker")(previousWorker)
    }
  }

  test("without workers a page has no execution worker, so graded runs draw statically") {
    assert(!PageWorkers.available, "the tests run without a Worker")
    assertEquals(PageWorkers().execution, None)
  }
}
