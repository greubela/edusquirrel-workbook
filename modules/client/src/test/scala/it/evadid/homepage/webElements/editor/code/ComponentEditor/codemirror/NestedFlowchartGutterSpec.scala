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

  test("each line's slice spans exactly the height the editor reports for it") {
    val first = python("while True:\n    print(1)", List(0.0, 20.0, 30.0))
    val second = python("while True:\n    print(123456789)", List(0.0, 20.0, 30.0))
    assertEquals(first.rows.keySet, Set(1, 2))
    assertEquals(first.rows(1).slices.head.image, second.rows(1).slices.head.image, "drawings ignore expression labels")
    assertEquals(first.rows(1).slices.head.span, 20.0)
    assertEquals(first.rows(2).slices.head.span, 30.0)
    val slice = first.rows(2).slices.head
    assertEqualsDouble(slice.top + slice.span, slice.height, 1e-9, "the last line's slice ends with the drawing")
    assertEqualsDouble(first.rows(2).slices.head.top, first.rows(1).slices.head.top + 20.0, 1e-9)
  }

  test("flow lines stay at least one pixel wide when a crowded line shrinks the segments") {
    val source = "while True:\n    if x:\n        a()"
    val rendered = python(source)
    val drawn = svg(rendered.rows(1).slices.head.image)
    val nodes = drawn.querySelectorAll("path")
    val strokes = (0 until nodes.length).map(nodes(_)).filter(node => Option(node.getAttribute("fill")).exists(_.contains("0)")))
      .flatMap(node => Option(node.getAttribute("stroke-width")).map(_.toDouble))
    assert(strokes.nonEmpty, "the flow lines carry a stroke width")
    assert(strokes.forall(_ >= 1.0), strokes)
  }

  test("closing rows move onto the closing-brace lines that follow them") {
    val source = "void main() {\n    if (x > y) {\n        a();\n    } else {\n        b();\n    }\n}"
    val rendered = CodeMirrorFlowchartGutter.render(JavaFlowchartGutter.fromJava(source), lines(source))
    assertEquals(rendered.rows.keySet, (1 to 7).toSet)
    val spans = rendered.rows.toList.sortBy(_._1).map(_._2.slices.head.span)
    assert(spans.forall(_ == 20.0), spans)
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

  test("a start sharing the first line with a statement moves onto the header line and leaves room to draw larger") {
    val source = "while True:\n    print(1)"
    val withoutHeader = python(source)
    val withHeader = python(source, lines(source, header = 20.0))
    assertEquals(withoutHeader.rows.keySet, Set(1, 2))
    assertEquals(withHeader.rows.keySet, Set(0, 1, 2))
    assertEquals(withHeader.rows(0).slices.head.span, 20.0)
    assert(withHeader.width > withoutHeader.width, s"${withHeader.width} > ${withoutHeader.width}")
  }

  test("a start alone on its line, such as a method signature, stays there") {
    val source = "void main() {\n    a();\n}"
    val rendered = CodeMirrorFlowchartGutter.render(JavaFlowchartGutter.fromJava(source), lines(source, header = 20.0))
    assert(!rendered.rows.contains(0), rendered.rows.keySet)
  }
}
