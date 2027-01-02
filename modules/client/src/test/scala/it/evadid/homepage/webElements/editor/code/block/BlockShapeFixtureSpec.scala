package it.evadid.homepage.webElements.editor.code.block

import it.evadid.vm.state.ProgramFixtures.pythonProgram

import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement
import it.evadid.vm.blocks.*
import it.evadid.core.datastructures.vectorShapes.renderer.SvgLaminarRenderer
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathParser
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.basic.CssColors
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorFlowchartGutter
import it.evadid.core.datastructures.language.{AppLanguage}
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.core.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.editing.tree.{BeNodePath, BeProgramEditing}
import it.evadid.vm.types.BeChildRole.{BodySequence, ExpressionInSequence}
import org.scalajs.dom

import scala.scalajs.js
import it.evadid.core.util.io.Base64Text

/** The block drawings match those of the replaced legacy shape renderer, recorded with the same text metrics. */
class BlockShapeFixtureSpec extends EditorDomSuite {
  override def beforeAll(): Unit = {
    super.beforeAll()
    // Deterministic text metrics: jsdom has no canvas implementation.
    val context = js.Dynamic.literal(font = "", measureText = ((text: String) => js.Dynamic.literal(
      width = text.length * 7.0, actualBoundingBoxAscent = 10.0, actualBoundingBoxDescent = 2.0)): js.Function1[String, js.Dynamic])
    js.Dynamic.global.window.HTMLCanvasElement.prototype.getContext = ((_: js.Any) => context): js.Function1[js.Any, js.Dynamic]
    // The page's colours: the legacy drawings' colours are those of colors.css.
    val colors = dom.document.createElement("style")
    colors.textContent = js.Dynamic.global.selectDynamic("require")("fs").readFileSync("homepage/css/generic/colors.css", "utf8")
      .asInstanceOf[String]
    dom.document.head.appendChild(colors)
  }

  private def rendering = BlockRenderingConfig(CssColors.blockPalette)

  private lazy val legacy: Map[String, List[String]] = upickle.default.read[Map[String, List[String]]](
    js.Dynamic.global.selectDynamic("require")("fs").readFileSync("modules/client/src/test/resources/blocks/legacy-block-drawings.json", "utf8")
      .asInstanceOf[String])
  private val logger = Logger.withNameAndPrefixes(Some("BlockShapeFixtureSpec"))

  /** Absolute path points: equal for absolute and relative encodings of one outline. */
  private def geometry(d: String): String =
    SvgPathParser.parseString(d).map(_.pathPoints.map(p => f"${p.x}%.6f,${p.y}%.6f").mkString(" ")).getOrElse(s"unparsable $d")

  /** Tag, geometry and normalized colours of every drawn element, in document order. */
  private def drawn(root: dom.Element): List[String] = {
    def color(value: String | Null, absent: String): String = Option(value).filter(_.nonEmpty).map { raw =>
      val rgba = "rgba?\\((\\d+), (\\d+), (\\d+), ([\\d.]+)\\)".r
      raw match {
        case rgba(r, g, b, a) => if a.toDouble == 0 then "none" else "#%02x%02x%02x".format(r.toInt, g.toInt, b.toInt)
        case "transparent" | "none" => "none"
        case "white" => "#ffffff"
        case hex => hex.toLowerCase
      }
    }.getOrElse(absent)

    val nodes = root.querySelectorAll("path, text")
    (0 until nodes.length).toList.map(nodes(_)).map { node =>
      val fill = color(node.getAttribute("fill"), "#000000")
      val stroke = color(node.getAttribute("stroke"), "none")
      val dash = Option(node.getAttribute("stroke-dasharray")).getOrElse("")
      if node.tagName.toLowerCase == "text" then s"text ${node.getAttribute("x")} ${node.getAttribute("y")} ${node.textContent} $fill $stroke"
      else s"path ${geometry(node.getAttribute("d"))} $fill $stroke $dash"
    }
  }

  private def drawing(element: AppShapeElement[Double]): List[String] =
    drawn(SvgLaminarRenderer.renderElementAsSvg(logger, BlockElements.layout(element)).ref)

  private val nested = pythonProgram("from turtle import *\nforward(100)\nwhile True:\n    right(90)\nif True:\n    left(45)\nelse:\n    backward(10)\n")

  test("commands draw the legacy outlines, text and colours") {
    val forward = pythonProgram("from turtle import *\nforward(100)\n")
    val call = BeProgramEditing.find(forward, BeNodePath.root / BodySequence(0) / ExpressionInSequence(0)).get.asInstanceOf[BeFunctionCall]
    assertEquals(drawing(BeExpressionBlocks.program(BeProgram(call), BlockView.library, rendering)), legacy("forward-command"))
  }

  test("sequences, loops, branches and placeholders nest like the legacy blocks") {
    val actual = drawing(BeExpressionBlocks.program(nested, BlockView(SlotDisplay.Hidden, ControlFlowDisplay.Backgrounds), rendering))
    assertEquals(actual, legacy("nested-program"))
    assert(actual.size > 20, actual)
    assertEquals(drawing(BeExpressionBlocks.program(BeProgram.empty, BlockView(SlotDisplay.Always, ControlFlowDisplay.Backgrounds), rendering)),
      legacy("placeholder-program"))
  }

  test("the control-flow overlay draws the legacy paths and decorations") {
    val lines = List(FlowLine.Plain(FlowShape.ProgramStarter), FlowLine.Plain(FlowShape.FunctionCall),
      FlowLine.Increase(FlowShape.RepetitionSplit, FlowShape.DownUp(false)), FlowLine.Plain(FlowShape.Directed(true, true)),
      FlowLine.Decrease(FlowShape.RepetitionUnion), FlowLine.Increase(FlowShape.IfElseSplit, FlowShape.Directed(true, false)),
      FlowLine.Plain(FlowShape.Empty), FlowLine.Replace(FlowShape.IfElseCross, FlowShape.Directed(true, false)),
      FlowLine.Plain(FlowShape.Directed(true, false)), FlowLine.Decrease(FlowShape.IfElseUnion), FlowLine.Plain(FlowShape.ProgramStopper))
    List("overlay-uniform-rows" -> List.fill(lines.size)(16.0),
      "overlay-mixed-rows" -> List(30.0, 25.0, 80.0, 41.0, 50.0, 95.0, 20.0, 50.0, 33.0, 70.0, 30.0)).foreach { (name, heights) =>
      assertEquals(drawing(FlowLayout(lines).overlay(rendering, heights).toShape(rendering)), legacy(name))
    }
  }

  test("the CodeMirror gutter draws the flow backgrounds and overlay of its rows at the editor's line heights") {
    val chart = FlowchartGutter.of(AppLanguage.Python, "if True:\n    x = 1\nelse:\n    x = 2")
    val image = CodeMirrorFlowchartGutter.render(chart, 0.0 :: List.fill(4)(20.0)).rows(1).slices.head.image
    val host = dom.document.createElement("div")
    host.innerHTML = String(Base64Text.read(image.drop(image.indexOf(',') + 1)), "UTF-8")
    assertEquals(drawn(host.firstElementChild), legacy("gutter-if-else"))
  }
}
