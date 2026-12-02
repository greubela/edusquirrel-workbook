package it.evadid.vm.conversion.snapcode

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.neutral.{NeutralCountDirection, NeutralListOperation, NeutralOperator, NeutralProgram}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import munit.FunSuite

class SnapToNeutralSpec extends FunSuite {
  private def project(scripts: String, variables: String = "", blocks: String = "") =
    s"""<project><scenes select="1"><scene><blocks>$blocks</blocks><stage><sprites select="1"><sprite><scripts>$scripts</scripts></sprite></sprites></stage><variables>$variables</variables></scene></scenes></project>"""

  private def lowered(xml: String): SnapToNeutral.Lowered = it.evadid.vm.conversion.Pipelines.snapToNeutral(SnapProgram.fromProject(SourceParsing.parse(xml, SourceLanguage.Snap).project.toTry.get)).toOption.get

  private def entry(program: NeutralProgram): Seq[S] = program.statements.collectFirst { case main: S.FunctionDef if main.name == "main" => main.body }.get

  private type S = it.evadid.vm.conversion.neutral.NeutralStatement

  test("the green flag becomes the entry function, a detached script an uncalled function, with the canvas layout") {
    val result = lowered(project("""<script x="20" y="30"><block s="receiveGo"/><block s="forward"><l>10</l></block></script>""" +
      """<script x="300" y="40"><block s="turn"><l>90</l></block></script>"""))
    val names = result.program.statements.collect { case function: S.FunctionDef => function.name }
    assertEquals(names, Seq("unused_code", "main"))
    assertEquals(result.program.statements.last, S.Evaluate(E.Call(Seq("main"), Nil)))
    assertEquals(entry(result.program), Seq(S.Evaluate(E.Call(Seq("forward"), Seq(E.Literal("10"))))))
    assertEquals(result.canvasLayout.scripts.map(script => (script.x, script.callCount, script.hasReceiveGo)), Seq((20, 1, true), (300, 1, false)))
  }

  test("Snap's for counts towards its end, unless the writer's guard fixes its direction; positions count from 1") {
    val loop = """<block s="doFor"><l>i</l><l>1</l><block var="n"/><script><block s="doAddToList"><block s="reportListItem"><block var="i"/><block var="xs"/></block><block var="xs"/></block></script></block>"""
    val guarded = s"""<block s="doIf"><block s="reportVariadicLessThanOrEquals"><list><l>1</l><block var="n"/></list></block><script>$loop</script></block>"""
    val variables = """<variable name="n"><l>3</l></variable><variable name="xs"/>"""
    def loops(blocks: String) = entry(lowered(project(s"""<script><block s="receiveGo"/>$blocks</script>""", variables)).program)
      .collect { case loop: S.For => loop }
    assertEquals(loops(loop).map(_.direction), Seq(NeutralCountDirection.Either))
    val up = loops(guarded)
    assertEquals(up.map(_.direction), Seq(NeutralCountDirection.Up))
    assertEquals(up.head.body, Seq(S.Evaluate(E.ListOperation(NeutralListOperation.Append, E.Name("xs"),
      Seq(E.ListOperation(NeutralListOperation.Get, E.Name("xs"), Seq(E.Binary(NeutralOperator.Minus, E.Name("i"), E.Literal("1")))))))))
  }

  test("a custom block uses project variables as the program's, and its script variables as its own") {
    val block = """<block-definition s="grow %'by'" type="command"><inputs><input type="%n"></input></inputs><script>""" +
      """<block s="doDeclareVariables"><list><l>size</l></list></block><block s="doSetVar"><l>size</l><block var="by"/></block>""" +
      """<block s="doChangeVar"><l>total</l><block var="size"/></block></script></block-definition>"""
    val program = lowered(project("""<script><block s="receiveGo"/><custom-block s="grow %n"><l>2</l></custom-block></script>""",
      """<variable name="total"><l>0</l></variable><variable name="size"><l>1</l></variable>""", block)).program
    val grow = program.statements.collectFirst { case function: S.FunctionDef if function.name == "grow" => function }.get
    assertEquals(grow.body.head, S.Global(Seq("total")))
    assert(grow.body.contains(S.Assign("size", Some(it.evadid.vm.conversion.neutral.NeutralType.Numeric), E.Name("by"))), grow.body)
    assert(program.statements.contains(S.Assign("total", Some(it.evadid.vm.conversion.neutral.NeutralType.Numeric), E.Literal("0"))), program)
  }
}
