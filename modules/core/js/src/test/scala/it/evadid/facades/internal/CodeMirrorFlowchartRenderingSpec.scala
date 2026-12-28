package it.evadid.facades.internal

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.facades.CodeMirror.{Flowchart, FlowchartRow, FlowchartSlice}
import it.evadid.facades.CodeMirrorSuite
import org.scalajs.dom
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class CodeMirrorFlowchartRenderingSpec extends CodeMirrorSuite {
  private val chart = Flowchart(30, Map(
    1 -> FlowchartRow(List(FlowchartSlice("img-1", 30, 60, 0, 20)), "Start"),
    2 -> FlowchartRow(List(FlowchartSlice("img-2a", 12, 60, 20, 20), FlowchartSlice("img-2b", 18, 40, 5, 20, x = 12)))))

  /** The analysis boundary: each requested source waits for the test to answer it. */
  private final class Analysis {
    val requests: js.Array[(String, Promise[Flowchart])] = js.Array()
    val heights: js.Array[Seq[Double]] = js.Array()

    def chartFor(source: String, lineHeights: Seq[Double]): Future[Flowchart] = {
      val answer = Promise[Flowchart]()
      requests.push(source -> answer)
      heights.push(lineHeights)
      answer.future
    }

    def answer(index: Int, value: Flowchart): Unit = requests(index)._2.success(value)
  }

  private def withEditor[A](doc: String)(body: (js.Dynamic, dom.Element, Analysis) => Future[A]): Future[A] = withLibraries { libs =>
    val analysis = new Analysis
    val parent = host()
    val view = js.Dynamic.newInstance(libs.EditorView)(js.Dynamic.literal(doc = doc, parent = parent,
      extensions = CodeMirrorFlowchartRendering.extension(analysis.chartFor)))
    body(view, parent, analysis).andThen(_ => view.destroy())
  }

  /** Rendered gutter rows (excluding the hidden spacer) as (title, slice images). */
  private def rows(parent: dom.Element): List[(String, List[String])] =
    parent.querySelectorAll(".cm-flowchart-gutter .cm-gutterElement").toList
      .filterNot(_.asInstanceOf[dom.html.Element].style.visibility == "hidden")
      .filterNot(_.classList.contains("cm-flowchart-header-row"))
      .map(_.querySelector(".cm-flowchart-row"))
      .filter(_ != null)
      .map(row => row.getAttribute("title") -> row.querySelectorAll("image").toList.map(_.getAttribute("href")))

  /** Answers the editor's first analysis request with [[chart]] and waits until its rows are shown. */
  private def showChart(parent: dom.Element, analysis: Analysis): Future[Unit] =
    pollUntil(analysis.requests.length == 1).flatMap { _ =>
      analysis.answer(0, chart)
      pollUntil(rows(parent).nonEmpty)
    }

  private def edit(view: js.Dynamic, insert: String): Unit =
    view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = view.state.doc.length, insert = insert)))

  test("charts for the document render one sliced gutter row per line") {
    withEditor("a\nb\nc") { (_, parent, analysis) =>
      pollUntil(analysis.requests.length == 1).flatMap { _ =>
        assertEquals(analysis.requests(0)._1, "a\nb\nc")
        assertEquals(analysis.heights(0).size, 4, "the chart is requested for the header and every line")
        assert(analysis.heights(0).forall(_ > 0), analysis.heights(0))
        assertEquals(rows(parent), Nil, "no rows are shown before the chart arrives")
        analysis.answer(0, chart)
        pollUntil(rows(parent).nonEmpty)
      }.map { _ =>
        assertEquals(rows(parent), List("Start" -> List("img-1"), (null: String) -> List("img-2a", "img-2b"), (null: String) -> Nil))
        val first = parent.querySelector("[title='Start']").asInstanceOf[dom.html.Div]
        assertEquals(first.style.width, "30px")
        val outer = first.querySelector("svg")
        assertEquals(outer.getAttribute("viewBox"), "0 0 30 20")
        assertEquals(outer.getAttribute("preserveAspectRatio"), "none")
        val viewport = parent.querySelectorAll("svg svg").toList.map(slice =>
          List("x", "y", "width", "viewBox").map(slice.getAttribute))
        // Each slice reaches one pixel into the row above so that rows meet without a seam.
        assertEquals(viewport, List(List("0", "-1", "30", "0 -1 30 21"), List("0", "-1", "12", "0 19 12 21"),
          List("12", "-1", "18", "0 4 18 21")))
        assertEquals(parent.querySelector("image[href='img-2b']").getAttribute("height"), "40")
      }
    }
  }

  test("the header line above the first is shown only while the chart draws on it") {
    withEditor("a\nb") { (view, parent, analysis) =>
      showChart(parent, analysis).flatMap { _ =>
        assertEquals(parent.querySelectorAll(".cm-flowchart-header").length, 0, "a chart without line 0 has no header")
        edit(view, "c")
        pollUntil(analysis.requests.length == 2)
      }.flatMap { _ =>
        analysis.answer(1, chart.copy(rows = chart.rows + (0 -> FlowchartRow(List(FlowchartSlice("img-0", 30, 60, 0, 20)), "Header"))))
        pollUntil(parent.querySelectorAll(".cm-flowchart-header").length == 1)
      }.map { _ =>
        assertEquals(view.state.doc.toString().asInstanceOf[String], "a\nbc", "the header holds no document text")
        assertEquals(parent.querySelectorAll(".cm-flowchart-header-row").length, 1, "the gutter draws the header's row")
      }
    }
  }

  test("lines and the header grow to the heights the chart needs, keep them while lines move and regain them for a document that comes back") {
    withEditor("a\nb\nc") { (view, parent, analysis) =>
      def minHeights = parent.querySelectorAll(".cm-line").toList.map(_.asInstanceOf[dom.html.Element].style.minHeight)

      val grown = chart.copy(rows = chart.rows + (0 -> FlowchartRow(Nil, "Header")), minLineHeights = Map(0 -> 40.0, 2 -> 45.0))

      def replace(text: String): Unit =
        view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = 0, to = view.state.doc.length, insert = text)))

      pollUntil(analysis.requests.length == 1).flatMap { _ =>
        analysis.answer(0, grown)
        pollUntil(minHeights.contains("45px"))
      }.flatMap { _ =>
        assertEquals(minHeights, List("", "45px", ""))
        assertEquals(parent.querySelector(".cm-flowchart-header").asInstanceOf[dom.html.Element].style.minHeight, "40px")
        view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = 0, insert = "z\n")))
        assertEquals(minHeights, List("", "", "45px", ""), "until the next chart, the height follows its line")
        // A document replaced and set again (the debugger's code is blank while its run is analysed) gets its
        // chart's line heights back, though the chart itself is the one already shown.
        replace("")
        replace("a\nb\nc")
        pollUntil(analysis.requests.length == 2)
      }.flatMap { _ =>
        analysis.answer(1, grown)
        pollUntil(minHeights.contains("45px"))
      }.map(_ => assertEquals(minHeights, List("", "45px", "")))
    }
  }

  test("edits request a new chart after a pause and stale results are ignored") {
    withEditor("x") { (view, parent, analysis) =>
      showChart(parent, analysis).flatMap { _ =>
        edit(view, " = 1")
        tick(50).flatMap { _ =>
          assertEquals(analysis.requests.length, 1, "edits are debounced")
          pollUntil(analysis.requests.length == 2)
        }
      }.flatMap { _ =>
        assertEquals(analysis.requests(1)._1, "x = 1")
        edit(view, "\ny")
        analysis.answer(1, Flowchart(5, Map(1 -> FlowchartRow(Nil, "stale"))))
        pollUntil(analysis.requests.length == 3)
      }.flatMap { _ =>
        assertEquals(rows(parent).map(_._1).head, "Start", "a chart for an outdated document is discarded")
        analysis.answer(2, Flowchart(5, Map(2 -> FlowchartRow(Nil, "Loop"))))
        pollUntil(rows(parent).exists(_._1 == "Loop"))
      }.map(_ => assertEquals(rows(parent).map(_._1), List(null, "Loop")))
    }
  }

  test("failed analyses clear the chart and identical charts are not dispatched again") {
    withEditor("x") { (view, parent, analysis) =>
      showChart(parent, analysis).flatMap { _ =>
        edit(view, "1")
        pollUntil(analysis.requests.length == 2)
      }.flatMap { _ =>
        val before = view.state
        analysis.answer(1, chart)
        tick(10).map(_ => assert(view.state eq before, "an unchanged chart keeps the editor state"))
      }.flatMap { _ =>
        edit(view, "2")
        pollUntil(analysis.requests.length == 3)
      }.flatMap { _ =>
        analysis.requests(2)._2.failure(IllegalStateException("worker crashed"))
        pollUntil(rows(parent).isEmpty)
      }.map(_ => assertEquals(rows(parent), Nil))
    }
  }

  test("the chart of a line being written waits until the cursor leaves the line") {
    withEditor("x\ny") { (view, parent, analysis) =>
      showChart(parent, analysis).flatMap { _ =>
        view.focus()
        assert(view.hasFocus.asInstanceOf[Boolean], "the editor has focus while typing")
        view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = 1, insert = " = 1"), selection = js.Dynamic.literal(anchor = 5),
          userEvent = "input.type"))
        pollUntil(analysis.requests.length == 2)
      }.flatMap { _ =>
        analysis.answer(1, Flowchart(5, Map(1 -> FlowchartRow(Nil, "Assign"))))
        tick(20).map(_ => assertEquals(rows(parent).map(_._1).head, "Start", "the gutter keeps its chart while the line is written"))
      }.flatMap { _ =>
        view.dispatch(js.Dynamic.literal(selection = js.Dynamic.literal(anchor = view.state.doc.length)))
        pollUntil(rows(parent).exists(_._1 == "Assign"))
      }.flatMap { _ =>
        assertEquals(rows(parent).map(_._1).head, "Assign", "leaving the line shows the held chart")
        // A document set from outside, e.g. a restoration, is no typing: its chart shows although the editor has focus.
        view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = 0, to = view.state.doc.length, insert = "z = 2\ny"),
          selection = js.Dynamic.literal(anchor = 1)))
        pollUntil(analysis.requests.length == 3)
      }.flatMap { _ =>
        analysis.answer(2, Flowchart(5, Map(1 -> FlowchartRow(Nil, "Restored"))))
        pollUntil(rows(parent).exists(_._1 == "Restored"))
      }.map(_ => assertEquals(rows(parent).map(_._1).head, "Restored"))
    }
  }

  test("destroyed editors cancel pending analysis and ignore late results") {
    withEditor("x") { (view, _, analysis) =>
      pollUntil(analysis.requests.length == 1).flatMap { _ =>
        edit(view, "y")
        val before = view.state
        view.destroy()
        analysis.answer(0, chart)
        tick(200).map { _ =>
          assertEquals(analysis.requests.length, 1, "the debounced request is cancelled")
          assert(view.state eq before)
        }
      }
    }
  }
}
