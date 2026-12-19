package it.evadid.facades.internal

import com.raquo.airstream.state.Var
import it.evadid.facades.CodeMirror.Flowchart
import it.evadid.facades.CodeMirror.Api.*
import org.scalajs.dom
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.js.timers.{SetTimeoutHandle, clearTimeout, setTimeout}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Native gutter integration; semantic graph calculation stays in the worker. */
private[evadid] object CodeMirrorFlowchartRendering {
  private def element(tag: String, attributes: (String, String)*): dom.Element = {
    val node = dom.document.createElementNS("http://www.w3.org/2000/svg", tag)
    attributes.foreach { case (key, value) => node.setAttribute(key, value) }
    node
  }

  /** How far a slice reaches into the row above: rows at fractional pixel positions would otherwise leave an
    * anti-aliased seam between them; the overlapping part shows the same drawing.
    */
  private val bleed = 1.0

  /** A line's slices at the height they were drawn for, which is the line's height unless it changed since. */
  private def row(chart: Flowchart, line: Int): dom.Element = {
    val slices = chart.rows.get(line).toList.flatMap(_.slices)
    val height = slices.map(_.span).maxOption.getOrElse(1.0)
    val svg = element("svg", "viewBox" -> s"0 0 ${chart.width} $height", "aria-hidden" -> "true",
      "preserveAspectRatio" -> "none", "overflow" -> "visible")
    slices.foreach { slice =>
      val viewport = element("svg", "x" -> slice.x.toString, "y" -> (-bleed).toString, "width" -> slice.width.toString,
        "height" -> (slice.span + bleed).toString, "viewBox" -> s"0 ${slice.top - bleed} ${slice.width} ${slice.span + bleed}",
        "preserveAspectRatio" -> "none", "overflow" -> "hidden")
      viewport.appendChild(element("image", "href" -> slice.image, "width" -> slice.width.toString,
        "height" -> slice.height.toString))
      svg.appendChild(viewport)
    }
    svg
  }

  /** Line 0: the non-editable line above the first one, where a graph whose start shares the first line with a
    * statement starts instead. It is one line high, or `minHeight` if its rows need more, holds no text and is shown
    * only while the chart has a row on it.
    */
  private class Header(val minHeight: Option[Double]) extends WidgetType {
    override def eq(other: WidgetType): Boolean = other match {
      case header: Header => header.minHeight == minHeight
      case _ => false
    }

    override def toDOM(view: View): dom.Element = {
      val header = dom.document.createElement("div").asInstanceOf[dom.html.Div]
      header.setAttribute("class", "cm-flowchart-header")
      header.setAttribute("aria-hidden", "true")
      minHeight.foreach(height => header.style.minHeight = s"${height}px")
      header
    }
  }

  /** The header line while the chart has a row on it, and the height of each line whose rows need more than the
    * editor's `normal` line height. Lines do not wrap, so that height is the line's line height, which centres its text
    * vertically.
    */
  private def decorations(chart: Flowchart, state: State, normal: Double): DecorationSet = {
    val header = Option.when(chart.rows.contains(0))(Libraries.Decoration.widget(js.Dynamic.literal(
      widget = new Header(chart.minLineHeights.get(0)), block = true, side = -1)).range(0))
    val lines = chart.minLineHeights.toList.sortBy(_._1)
      .filter((line, height) => line >= 1 && line <= state.doc.lines && height > normal).map { (line, height) =>
        Libraries.Decoration.line(js.Dynamic.literal(
            attributes = js.Dynamic.literal(style = s"min-height: ${height}px; line-height: ${height}px")))
          .range(state.doc.line(line).from)
      }
    Libraries.Decoration.set(js.Array((header.toList ++ lines) *), true)
  }

  /** The height of the document text in a line block, without the block widgets beside it. */
  private def textHeight(block: BlockInfo): Double = block.`type` match {
    case parts: js.Array[?] => parts.asInstanceOf[js.Array[BlockInfo]].filter(_.`type` == 0).map(_.height).sum
    case _ => block.height
  }

  private class Marker(val layout: Flowchart, val line: Int) extends GutterMarker {
    val elementClass: String = if line == 0 then "cm-flowchart-header-row" else ""

    override def eq(other: GutterMarker): Boolean = other match {
      case marker: Marker => (layout eq marker.layout) && line == marker.line
      case _ => false
    }

    override def toDOM(view: View): dom.Element = {
      val container = dom.document.createElement("div").asInstanceOf[dom.html.Div]
      container.className = "cm-flowchart-row"
      container.style.width = s"${layout.width}px"
      layout.rows.get(line).filter(_.title.nonEmpty).foreach(value => container.title = value.title)
      container.appendChild(row(layout, line))
      container
    }
  }

  /** Charts are requested for the document and the heights of its lines (with the header line at index 0), so
    * each row is drawn at its line's size; lines grow to the chart's `minLineHeights`, which then requests a chart for
    * the new heights.
    */
  def extension(chartForDoc: (String, Seq[Double]) => Future[Flowchart]): Extension = {
    val ready = Libraries.StateEffect.define[Flowchart]()
    // The editor's line height when a chart is shown: lines grow only beyond it.
    val normal = Libraries.StateEffect.define[Double]()
    val empty = Flowchart.empty
    val field = Libraries.StateField.define[Flowchart](js.Dynamic.literal(
      create = (() => empty): js.Function0[Flowchart],
      update = ((current: Flowchart, transaction: Transaction) =>
        transaction.effects.find(_.is(ready)).map(_.value.asInstanceOf[Flowchart]).getOrElse(current)
        ): js.Function2[Flowchart, Transaction, Flowchart]))
    // Until the next chart, the decorations follow the edited lines.
    val lineField = Libraries.StateField.define[DecorationSet](js.Dynamic.literal(
      create = (() => Libraries.Decoration.none): js.Function0[DecorationSet],
      update = ((current: DecorationSet, transaction: Transaction) =>
        transaction.effects.find(_.is(ready)).map(_.value.asInstanceOf[Flowchart])
          .fold(current.map(transaction.changes))(decorations(_, transaction.state,
            transaction.effects.find(_.is(normal)).fold(0.0)(_.value.asInstanceOf[Double])))
        ): js.Function2[DecorationSet, Transaction, DecorationSet],
      provide = ((value: Field[DecorationSet]) => Libraries.EditorView.decorations.from(value)): js.Function1[Field[DecorationSet], Extension]))
    val analysis = Libraries.ViewPlugin.define((view: View) => {
      val timer = Var(Option.empty[SetTimeoutHandle])
      val generation = Var(0)
      val destroyed = Var(false)
      // The document and line heights of the latest request; a repeated request would draw the same chart.
      val requested = Var(Option.empty[(String, Seq[Double])])
      // A new chart may change the gutter's width, which shifts the text under the cursor. While a line is being
      // written, its chart is held back and shown once the cursor leaves that line, a new line starts or focus leaves.
      val editedLine = Var(Option.empty[Int])
      val held = Var(Option.empty[(String, Flowchart)])

      def writing(state: State, focused: Boolean): Boolean = focused && {
        val line = state.doc.lineAt(state.selection.main.head)
        editedLine.now().contains(line.number) && state.doc.sliceString(line.from, line.to).trim.nonEmpty
      }

      // The same chart is shown again only if its line heights were dropped: a document replaced in between (the
      // debugger's code is blank while its run is analysed) loses them.
      def show(source: String, next: Flowchart): Unit =
        if !destroyed.now() && view.state.doc.toString() == source && (next != view.state.field(field) ||
          view.state.field(lineField).size < decorations(next, view.state, view.defaultLineHeight).size) then
          view.dispatch(js.Dynamic.literal(effects = js.Array(ready.of(next), normal.of(view.defaultLineHeight))))

      def inputs(): (String, Seq[Double]) = {
        val doc = view.state.doc
        // The header is one line high whether or not it is shown yet.
        (doc.toString(), view.defaultLineHeight +: (1 to doc.lines).map(number => textHeight(view.lineBlockAt(doc.line(number).from))))
      }

      def schedule(delay: Int): Unit = {
        timer.now().foreach(clearTimeout)
        timer.set(Some(setTimeout(delay) {
          val current = inputs()
          if !destroyed.now() && !requested.now().contains(current) then {
            requested.set(Some(current))
            generation.update(_ + 1)
            val requestGeneration = generation.now()
            val (source, heights) = current
            Future(chartForDoc(source, heights)).flatten
              .recover { case _ => empty }
              .foreach { next =>
                if !destroyed.now() && generation.now() == requestGeneration then
                  if writing(view.state, view.hasFocus) then held.set(Some(source -> next)) else show(source, next)
              }
          }
        }))
      }

      schedule(0)
      new js.Object {
        def update(event: ViewUpdate): Unit =
          if event.docChanged then {
            held.set(None)
            // Also a document that comes back is charted again: the one replaced in between dropped its line heights.
            requested.set(None)
            // Only typing holds the chart back; a document set from outside (restoration, conversion) shows it at once.
            val typed = event.transactions.exists(tr => tr.isUserEvent("input") || tr.isUserEvent("delete"))
            editedLine.set(Option.when(typed)(event.state.doc.lineAt(event.state.selection.main.head).number))
            schedule(150)
          } else {
            // Fonts, wrapping and newly measured lines change line heights; the chart is redrawn to match them.
            if event.heightChanged || event.geometryChanged then schedule(150)
            if (event.selectionSet || event.focusChanged) && held.now().nonEmpty &&
              !writing(event.state, event.view.hasFocus) then {
              val chart = held.now()
              held.set(None)
              // A view cannot dispatch while it applies an update; the held chart follows right after it.
              Future.unit.foreach(_ => chart.foreach(show.tupled))
            }
          }

        def destroy(): Unit = {
          destroyed.set(true);
          generation.update(_ + 1);
          timer.now().foreach(clearTimeout)
        }
      }
    }, js.Dynamic.literal())
    js.Array[Extension](field, lineField, analysis, Libraries.gutter(js.Dynamic.literal(
      `class` = "cm-flowchart-gutter", renderEmptyElements = true,
      lineMarker = ((view: View, line: js.Dynamic) => {
        val current = view.state.field(field)
        if current.rows.isEmpty then null else new Marker(current, view.state.doc.lineAt(line.from.asInstanceOf[Int]).number)
      }): js.Function2[View, js.Dynamic, GutterMarker],
      widgetMarker = ((view: View, widget: WidgetType, _: js.Any) => {
        val current = view.state.field(field)
        if widget.isInstanceOf[Header] && current.rows.nonEmpty then new Marker(current, 0) else null
      }): js.Function3[View, WidgetType, js.Any, GutterMarker],
      // The spacer only sets the gutter's width; it shows no line.
      initialSpacer = ((view: View) => new Marker(view.state.field(field), -1)): js.Function1[View, GutterMarker],
      updateSpacer = ((_: GutterMarker, event: ViewUpdate) => new Marker(event.state.field(field), -1)): js.Function2[GutterMarker, ViewUpdate, GutterMarker],
      lineMarkerChange = ((event: ViewUpdate) => event.transactions.exists(_.effects.exists(_.is(ready)))): js.Function1[ViewUpdate, Boolean]
    )))
  }
}
