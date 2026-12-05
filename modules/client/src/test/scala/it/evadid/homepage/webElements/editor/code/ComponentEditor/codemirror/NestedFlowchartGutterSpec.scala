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
    // The last call shares its line with the union and the stop, yet keeps the three segments its arrow needs.
    assertEquals(rendered.minLineHeights.get(4), Some(78.0), "one segment more than with the call's own two")
    val actual = svg(rendered.rows(1).slices.head.image)
    assertEquals(actual.querySelectorAll("text").length, 0)
    assert(paths(actual).nonEmpty)
    val fills = (0 until actual.querySelectorAll("path").length).map(actual.querySelectorAll("path")(_).getAttribute("fill")).toSet
    assert(fills.exists(fill => fill != null && fill != "none" && !fill.contains("0)")), s"connector backgrounds are filled: $fills")
  }

  test("a return ends its path like the method's end; the path goes on hidden, so later rows keep their shapes") {
    val source = "def f(x):\n    if x > 3:\n        return 1\n    return 2\n\nf(3)"
    val chart = PythonFlowchartGutter.fromPython(source)
    assertEquals(chart.flow.head.map(row => row.line -> row.kind),
      List(1 -> "start", 2 -> "if", 3 -> "return", 3 -> "endif", 4 -> "return", 4 -> "stop"))
    val rendered = python(source)
    val drawn = rendered.rows.values.flatMap(_.slices).map(_.image).toSet.toList.flatMap { image =>
      val nodes = svg(image).querySelectorAll("path")
      (0 until nodes.length).map(index => (nodes(index).getAttribute("fill"), nodes(index).getAttribute("stroke")))
    }
    // The hidden path after each return is not drawn at all: no path is both unfilled and unstroked.
    assert(drawn.nonEmpty && !drawn.exists((fill, stroke) => fill == stroke && fill.contains(", 0)")), drawn)
  }

  test("each line's slice spans exactly the height the editor reports for it where its rows fit") {
    val first = python("while True:\n    print(1)", List(0.0, 70.0, 70.0))
    val second = python("while True:\n    print(123456789)", List(0.0, 70.0, 70.0))
    assertEquals(first.rows.keySet, Set(1, 2))
    assertEquals(first.rows(1).slices.head.image, second.rows(1).slices.head.image, "drawings ignore expression labels")
    assertEquals(first.rows(1).slices.head.span, 70.0)
    assertEquals(first.rows(2).slices.head.span, 70.0)
    val slice = first.rows(2).slices.head
    assertEqualsDouble(slice.top + slice.span, slice.height, 1e-9, "the last line's slice ends with the drawing")
    assertEqualsDouble(first.rows(2).slices.head.top, first.rows(1).slices.head.top + 70.0, 1e-9)
  }

  test("a program with calls, a loop and decisions draws its rows on their lines with 2 px flow lines") {
    val source = """void main() {
                   |    a();
                   |    while (x > 0) {
                   |        if (x > 3) {
                   |            b();
                   |        }
                   |        if (y) {
                   |            c();
                   |        } else if (z) {
                   |            d();
                   |        } else if (w) {
                   |
                   |        } else {
                   |            f();
                   |        }
                   |    }
                   |}""".stripMargin
    val chart = JavaFlowchartGutter.fromJava(source)
    val rendered = CodeMirrorFlowchartGutter.render(chart, lines(source))
    // Only decisions with an else cross; the first else if crosses and splits on its own line, the next splits again,
    // and the chain ends in one union. Ends lie on their closing braces, even after an empty body.
    assertEquals(chart.flow.head.filter(row => Set("if", "elseif", "nextelseif", "else", "endif", "endelseif")(row.kind))
      .map(row => row.line -> row.kind),
      List(4 -> "if", 6 -> "endif", 7 -> "if", 9 -> "elseif", 11 -> "nextelseif", 13 -> "else", 15 -> "endelseif"))
    assertEquals(rendered.rows.keySet, (1 to 17).toSet)
    // Lines are as high as their rows in 6 px segments: start (3), calls (2), loop split (8), decision splits (6), the
    // else ifs' splits (6), the cross on the else line (4); the ends move onto the closing braces: if (7), the else if
    // chain's union (5), loop (5), stop (3).
    assertEquals(rendered.minLineHeights, Map(1 -> 18.0, 2 -> 12.0, 3 -> 48.0, 4 -> 36.0, 5 -> 12.0, 6 -> 42.0, 7 -> 36.0,
      8 -> 12.0, 9 -> 36.0, 10 -> 12.0, 11 -> 36.0, 12 -> 12.0, 13 -> 24.0, 14 -> 12.0, 15 -> 30.0, 16 -> 30.0, 17 -> 18.0))
    val drawn = svg(rendered.rows(1).slices.head.image)
    val nodes = drawn.querySelectorAll("path")
    val strokes = (0 until nodes.length).map(nodes(_)).filter(node => Option(node.getAttribute("fill")).exists(_.contains("0)")))
      .flatMap(node => Option(node.getAttribute("stroke-width")).map(_.toDouble))
    assert(strokes.nonEmpty && strokes.forall(_ == 2.0), strokes)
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
    assertEquals(rendered.rows.keySet, Set(1, 2), "the graph ends on its last statement, not the blank line after it")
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
