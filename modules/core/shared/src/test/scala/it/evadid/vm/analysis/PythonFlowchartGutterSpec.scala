package it.evadid.vm.analysis

import it.evadid.vm.analysis.FlowchartGutter.{EdgeKind, RowKind}
import it.evadid.vm.conversion.FlowKind

import it.evadid.core.datastructures.language.AppLanguage
import munit.FunSuite

class PythonFlowchartGutterSpec extends FunSuite {
  private def chart(source: String) = FlowchartGutter.of(AppLanguage.Python, source)

  test("physical rows survive blank lines, inline comments, pass and normalized assignments") {
    val result = chart("# heading\nx = 1 # value\n\npass\nx += 2\nprint(x)\n")
    assertEquals(result.nodes.map(_.line), List(2, 5, 6))
    assertEquals(result.nodes.map(_.kind), List(FlowKind.Process, FlowKind.Process, FlowKind.Process))
    assertEquals(result.edges.map(e => e.from -> e.to).toSet, Set(2 -> 5, 5 -> 6))
    assertEquals(result.entries, List(2))
  }

  test("if branches join after the else body rather than falling through it") {
    val result = chart("x = 3\nif x < 5:\n    print(x)\nelse:\n    print(5)\nprint(9)")
    assertEquals(result.nodes.map(_.line), List(1, 2, 3, 5, 6))
    assert(result.edges.exists(e => e.from == 2 && e.to == 3 && e.kind == EdgeKind.Yes))
    assert(result.edges.exists(e => e.from == 2 && e.to == 5 && e.kind == EdgeKind.No))
    assert(result.edges.exists(e => e.from == 3 && e.to == 6))
    assert(!result.edges.exists(e => e.from == 3 && e.to == 5))
  }

  test("elif decisions keep their original rows after normalization") {
    val result = chart("x = 2\nif x == 1:\n    print(1)\nelif x == 2:\n    print(2)\nelse:\n    print(3)\nprint(4)")
    assertEquals(result.nodes.filter(_.kind == FlowKind.Decision).map(_.line), List(2, 4))
    assert(result.edges.exists(e => e.from == 2 && e.to == 4 && e.kind == EdgeKind.No))
    assert(result.edges.exists(e => e.from == 4 && e.to == 7 && e.kind == EdgeKind.No))
  }

  test("nested loops have back edges and a false exit to the next statement") {
    val result = chart("x = 0\nwhile x < 3:\n    for _ in range(2):\n        print(x)\n    x += 1\nprint(x)")
    assertEquals(result.nodes.filter(_.kind == FlowKind.Loop).map(_.line), List(2, 3))
    assert(result.edges.exists(e => e.from == 4 && e.to == 3))
    assert(result.edges.exists(e => e.from == 5 && e.to == 2))
    assert(result.edges.exists(e => e.from == 2 && e.to == 6 && e.kind == EdgeKind.No))
  }

  test("function bodies are separate and return has no fall-through") {
    val result = chart("def answer():\n    return 42\n    print(0)\nprint(answer())")
    assertEquals(result.nodes.map(_.line), List(1, 2, 4))
    assertEquals(result.entries.toSet, Set(1, 2))
    assert(result.edges.exists(e => e.from == 1 && e.to == 4))
    assert(!result.edges.exists(_.from == 2))
    assert(!result.edges.exists(e => e.from == 1 && e.to == 2))
  }

  test("a conditional at the end has an explicit false termination") {
    val result = chart("if True:\n    print(1)")
    assert(result.edges.exists(e => e.from == 1 && e.to == 1 && e.kind == EdgeKind.NoEnd))
    assert(result.edges.exists(e => e.from == 1 && e.to == 2 && e.kind == EdgeKind.Yes))
  }

  test("class attributes and methods retain their physical rows") {
    val result = chart("class Example:\n    value: int = 1\n    def get(self):\n        return 42\nx = 2")
    assertEquals(result.nodes.map(_.line), List(1, 2, 3, 4, 5))
    assertEquals(result.nodes.filter(_.kind == FlowKind.Function).map(_.line), List(3))
    assert(!result.edges.exists(e => e.from == 3 && e.to == 4))
  }

  test("tabs, CRLF and comment-only programs are safe") {
    val result = chart("if True:\r\n\tprint(1)\r\nprint(2)")
    assertEquals(result.nodes.map(_.line), List(1, 2, 3))
    assertEquals(chart("# nothing\n\n"), FlowchartGutter.empty)
    assertEquals(chart(""), FlowchartGutter.empty)
  }

  test("incomplete code clears the chart instead of showing a recovered prefix") {
    Seq("if True:", "for i in range(3):", "x = 0\nfor i in range(3):\n    print(i",
      "x = 0\nfor i in range(3):\n    print(i)\n    for j in").foreach(source =>
      assertEquals(chart(source), FlowchartGutter.empty))
  }

  test("an error above the last few code lines clears the chart") {
    assertEquals(
      chart("???\nx = 1\ny = 2\nz = 3\nw = 4"),
      FlowchartGutter.empty
    )
  }

  test("unsupported programs clear the chart") {
    assertEquals(chart("try:\n    print(1)\nexcept:\n    print(2)"), FlowchartGutter.empty)
    assertEquals(chart("break"), FlowchartGutter.empty)
    assertEquals(chart("print(1)\nbreak"), FlowchartGutter.empty)
    assertEquals(chart("continue"), FlowchartGutter.empty)
  }
  test("Python generated from Java with typed cells is unsupported and clears the chart") {
    val shapes = (0 until 8).map(index =>
      s"def shape$index(edges: int, size: float, zigzag: bool) -> None:\n" +
        "    edges = java_turtle.cell(edges)\n    size = java_turtle.cell(size)\n    zigzag = java_turtle.cell(zigzag)\n" +
        "    if java_turtle.compare(\"le\", edges[0], 0, False):\n        return\n" +
        "    i = java_turtle.cell(0)\n    while java_turtle.compare(\"lt\", i[0], edges[0], False):\n" +
        "        step = java_turtle.cell(java_turtle.double_op(\"add\", size[0], float(i[0])))\n" +
        "        if (zigzag[0] and java_turtle.compare(\"eq\", java_turtle.int_op(\"rem\", i[0], 2), 0, False)):\n" +
        "            step[0] = java_turtle.double_op(\"add\", step[0], 1.0)\n" +
        "        turtle.forward(step[0])\n        turtle.right(java_turtle.double_op(\"div\", 360.0, float(edges[0])))\n" +
        "        java_turtle.update(i, 1, False, False)\n")
    assertEquals(chart("import turtle\nimport java_turtle\n\n" + shapes.mkString("\n") + "\nshape0(4, 10.0, True)\n"), FlowchartGutter.empty)
  }
  test("nested overlay rows retain else locations and close blocks on existing source lines") {
    val result = chart("while True:\n    if True:\n        print(1)\n    else:\n        print(2)\nprint(3)")
    assertEquals(result.flow.head.map(row => row.line -> row.kind), List(
      1 -> RowKind.Start, 1 -> RowKind.Loop, 2 -> RowKind.If, 3 -> RowKind.Process, 4 -> RowKind.Else,
      5 -> RowKind.Process, 5 -> RowKind.EndIf, 5 -> RowKind.EndLoop, 6 -> RowKind.Process, 6 -> RowKind.Stop
    ))
    // Blocks close on their last statement, even a pass without a row, not on the blank line after it.
    val passing = chart("def main():\n    if a < 3:\n        print(1)\n    else:\n        pass\n\nmain()")
    assertEquals(passing.flow.head.map(row => row.line -> row.kind), List(
      1 -> RowKind.Start, 2 -> RowKind.If, 3 -> RowKind.Process, 4 -> RowKind.Else, 5 -> RowKind.EndIf, 5 -> RowKind.Stop
    ))
  }

  test("overlay scopes separate declarations from bodies and omit unreachable statements") {
    val result = chart("def answer():\n    return 42\n    print(0)\nprint(answer())")
    // The stop lies on the body's last line, as Java's lies on its closing brace.
    assertEquals(result.flow.map(_.map(_.line).distinct), List(List(1, 2, 3)))
    assert(result.flow.forall(rows => rows.head.kind == RowKind.Start && rows.last.kind == RowKind.Stop))
  }

  test("function graphs start at each definition and never cross another function") {
    val result = chart("import turtle\n\ndef do_stuff():\n    pass\ndef main():\n    turtle.forward(100)\n    print(1)\nmain()")
    assert(!result.nodes.exists(_.line == 1), "an import is no step")
    assertEquals(result.flow.map(rows => (rows.head.line, rows.head.kind, rows.last.line, rows.last.kind)),
      List((3, RowKind.Start, 4, RowKind.Stop), (5, RowKind.Start, 7, RowKind.Stop)))
  }

  test("nested functions without shared scope do not advertise runnable graphs") {
    val result = chart("def outer():\n    x = 1\n    def inner():\n        print(x)\n    inner()\nouter()")
    assert(result.flow.isEmpty, "unsupported nested scopes have no shared flowchart")
  }
}
