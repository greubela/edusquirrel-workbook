package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror

import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import it.evadid.core.datastructures.vectorShapes.renderer.{FlowchartGutter, JavaFlowchartGutter, PythonFlowchartGutter}
import scala.scalajs.js.URIUtils.decodeURIComponent
import org.scalajs.dom

class NestedFlowchartGutterSpec extends EditorDomSuite {
  private def svg(image: String): dom.Element = {
    val host = dom.document.createElement("div")
    host.innerHTML = decodeURIComponent(image.drop(image.indexOf(',') + 1))
    host.firstElementChild
  }
  private def paths(element: dom.Element): List[(String, String)] = {
    val nodes = element.querySelectorAll("path")
    (0 until nodes.length).map(index => (nodes(index).getAttribute("d"), nodes(index).getAttribute("stroke"))).toList
  }
  /** Heights of `source`'s lines at index 1 onwards; the header line (index 0) is absent unless `header` is set. */
  private def lines(source: String, height: Double = 20.0, header: Double = 0.0) =
    header :: List.fill(source.count(_ == '\n') + 1)(height)
  private def python(source: String, heights: Seq[Double] = Nil) =
    CodeMirrorFlowchartGutter.render(PythonFlowchartGutter.fromPython(source), if heights.isEmpty then lines(source) else heights)

  test("Python gutter draws the block editor's backgrounds and flow paths without expression text") {
    val rendered = python("if True:\n    print(1)\nelse:\n    print(2)")
    assertEquals(rendered.rows.keySet, Set(1, 2, 3, 4))
    val actual = svg(rendered.rows(1).slices.head.image)
    assertEquals(actual.querySelectorAll("text").length, 0)
    assert(paths(actual).nonEmpty)
    val fills = (0 until actual.querySelectorAll("path").length).map(actual.querySelectorAll("path")(_).getAttribute("fill")).toSet
    assert(fills.exists(fill => fill != null && fill != "none" && !fill.contains("0)")), s"connector backgrounds are filled: $fills")
  }

  test("each line's slice spans exactly the height the editor reports for it where its rows fit") {
    val first = python("while True:\n    print(1)", List(0.0, 60.0, 70.0))
    val second = python("while True:\n    print(123456789)", List(0.0, 60.0, 70.0))
    assertEquals(first.rows.keySet, Set(1, 2))
    assertEquals(first.rows(1).slices.head.image, second.rows(1).slices.head.image, "drawings ignore expression labels")
    assertEquals(first.rows(1).slices.head.span, 60.0)
    assertEquals(first.rows(2).slices.head.span, 70.0)
    val slice = first.rows(2).slices.head
    assertEqualsDouble(slice.top + slice.span, slice.height, 1e-9, "the last line's slice ends with the drawing")
    assertEqualsDouble(first.rows(2).slices.head.top, first.rows(1).slices.head.top + 60.0, 1e-9)
  }

  test("lines too low for their rows take the rows' minimum heights, which the chart reports for the editor") {
    val rendered = python("while True:\n    print(1)\nprint(2)")
    // Five-pixel segments: start (3) and loop split (8); statement (2) and loop union (5); statement (2) and stop (3).
    assertEquals(rendered.minLineHeights, Map(1 -> 55.0, 2 -> 35.0, 3 -> 25.0))
    assertEquals(rendered.rows.toList.sortBy(_._1).map(_._2.slices.head.span), List(55.0, 35.0, 25.0))
  }

  test("flow lines are one pixel wide") {
    val drawn = svg(python("while True:\n    if x:\n        a()").rows(1).slices.head.image)
    val nodes = drawn.querySelectorAll("path")
    val strokes = (0 until nodes.length).map(nodes(_)).filter(node => Option(node.getAttribute("fill")).exists(_.contains("0)")))
      .flatMap(node => Option(node.getAttribute("stroke-width")).map(_.toDouble))
    assert(strokes.nonEmpty && strokes.forall(_ >= 1.0), strokes)
  }

  test("closing rows move onto the closing-brace lines that follow them") {
    val source = "void main() {\n    if (x > y) {\n        a();\n    } else {\n        b();\n    }\n}"
    val rendered = CodeMirrorFlowchartGutter.render(JavaFlowchartGutter.fromJava(source), lines(source))
    assertEquals(rendered.rows.keySet, (1 to 7).toSet)
    rendered.rows.foreach { (line, row) =>
      assertEquals(row.slices.head.span, math.max(20.0, rendered.minLineHeights.getOrElse(line, 0.0)), s"line $line")
    }
    assert(rendered.minLineHeights.get(6).exists(_ > 20.0), s"the closing brace of the if takes its union: ${rendered.minLineHeights}")
  }

  test("function diagrams stay independent and blank source rows do not become content shapes") {
    val rendered = python("def draw():\n    print(1)\n\nprint(2)")
    assertEquals(rendered.rows.keySet, Set(1, 2, 3), "the graph's end takes the blank line after it")
    assertEquals(rendered.rows(2).slices.size, 1)
    assertEquals(rendered.rows(2).slices.head.x, 0.0)
    assert(rendered.rows.values.flatMap(_.slices).forall(slice => svg(slice.image).querySelectorAll("text").length == 0))
    assertEquals(CodeMirrorFlowchartGutter.render(FlowchartGutter.empty, Nil).rows, Map.empty)
  }

  test("nested functions without shared scope bindings have no executable flowchart") {
    val rendered = python("def outer():\n    x = 1\n    def inner():\n        print(x)\n    inner()\nouter()")
    assertEquals(rendered.rows, Map.empty)
  }

  test("a start sharing the first line with a statement moves onto the header line, so the first line needs less height") {
    val source = "while True:\n    print(1)"
    val withoutHeader = python(source)
    val withHeader = python(source, lines(source, header = 20.0))
    assertEquals(withoutHeader.rows.keySet, Set(1, 2))
    assertEquals(withHeader.rows.keySet, Set(0, 1, 2))
    assertEquals(withHeader.rows(0).slices.head.span, 20.0, "the start fits the header line")
    assert(withHeader.minLineHeights(1) < withoutHeader.minLineHeights(1), s"${withHeader.minLineHeights} ${withoutHeader.minLineHeights}")
  }

  test("a start alone on its line, such as a method signature, stays there") {
    val source = "void main() {\n    a();\n}"
    val rendered = CodeMirrorFlowchartGutter.render(JavaFlowchartGutter.fromJava(source), lines(source, header = 20.0))
    assert(!rendered.rows.contains(0), rendered.rows.keySet)
  }
}
