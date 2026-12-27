package it.evadid.vm.analysis

import it.evadid.vm.analysis.FlowchartGutter.{EdgeKind, RowKind}
import it.evadid.vm.conversion.FlowKind

import it.evadid.vm.state.ProgrammingState

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies

class JavaFlowchartGutterSpec extends FunSuite {
  private def chart(source: String) = FlowchartGutter.of(Java, source)

  private val program =
    """class Main {
      |  static int clamp(int x) {
      |    if (x > 10) {
      |      return 10;
      |    } else if (x < 0) {
      |      x = 0;
      |    } else {
      |      x = x + 1;
      |    }
      |    return x;
      |  }
      |
      |  static void main(String[] args) {
      |    int total = 0;
      |    // counting
      |    for (int i = 0; i < 3; i++) {
      |      total += clamp(i);
      |    }
      |    System.out.println(total);
      |  }
      |}""".stripMargin

  test("each method is its own graph with decisions, else-if chains and loops on their source lines") {
    val result = chart(program)
    assertEquals(result.nodes.filter(_.kind == FlowKind.Decision).map(_.line), List(3, 5))
    assertEquals(result.nodes.filter(_.kind == FlowKind.Loop).map(_.line), List(16))
    assertEquals(result.nodes.filter(_.kind == FlowKind.Output).map(_.line), List(19))
    assert(result.edges.exists(e => e.from == 3 && e.to == 4 && e.kind == EdgeKind.Yes))
    assert(result.edges.exists(e => e.from == 3 && e.to == 5 && e.kind == EdgeKind.No), "else if is the nested decision")
    assert(result.edges.exists(e => e.from == 5 && e.to == 8 && e.kind == EdgeKind.No))
    assert(!result.edges.exists(_.from == 4), "return ends its path")
    assert(result.edges.exists(e => e.from == 17 && e.to == 16), "the loop body returns to the loop")
    assert(result.edges.exists(e => e.from == 16 && e.to == 19 && e.kind == EdgeKind.No))
    assert(!result.nodes.exists(_.line == 15), "comments are not charted")
    // Each method's flow plan starts at its header.
    assertEquals(result.flow.map(_.head), List(FlowchartGutter.FlowLine(2, RowKind.Start), FlowchartGutter.FlowLine(13, RowKind.Start)))
    // The else if row crosses the paths and splits into the nested decision; the final else has a row of its own.
    assertEquals(result.flow(0).filter(row => row.kind == RowKind.ElseIf || row.kind == RowKind.Else).map(row => row.line -> row.kind),
      List(5 -> RowKind.ElseIf, 7 -> RowKind.Else))
  }

  test("a method on its own (the Function Mode editor) is charted on its own lines") {
    val method = program.linesIterator.slice(12, 20).mkString("\n")
    val result = chart(method)
    assertEquals(result.nodes.filter(_.kind == FlowKind.Loop).map(_.line), List(4))
    assertEquals(result.flow.map(_.head), List(FlowchartGutter.FlowLine(1, RowKind.Start)))
    assertEquals(result.nodes.find(_.kind == FlowKind.Function).map(_.depth), Some(0))
  }

  test("unsupported statements, unparsable code and statements sharing a line leave the gutter empty") {
    List(
      "class A { void f() { while (true) { break; } } }",
      "class A {\n  void f() {\n    try {\n      g();\n    } catch (Exception e) {\n    }\n  }\n}",
      "class A {\n  void f() {\n    int x = 1; x++;\n  }\n}",
      "class A {\n  void f() {\n    if (",
    ).foreach(source => assertEquals(chart(source), FlowchartGutter.empty, source))
  }

  test("verbatim library definitions are not charted") {
    val source = ProgrammingState.fromRaw("forward(10)", Python).toJavaCode + "\n\n" + KnownDependencies.turtle.definition(AppLanguage.Java).get
    val result = chart(source)
    assert(result.nodes.nonEmpty)
    val turtleStart = source.linesIterator.indexWhere(_.startsWith("class Turtle")) + 1
    assert(result.nodes.forall(_.line < turtleStart), result.nodes)
  }

  test("charts are chosen by language") {
    assertEquals(FlowchartGutter.of(Java, program), chart(program))
    assertEquals(FlowchartGutter.of(Python, "print(1)").nodes.map(_.line), List(1))
    assertEquals(upickle.default.write[ProgrammingLanguage](Java), "\"Java\"")
  }
}
