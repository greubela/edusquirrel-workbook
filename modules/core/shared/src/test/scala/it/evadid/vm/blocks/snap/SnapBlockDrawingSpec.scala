package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.snap.SnapBlockMarks
import munit.FunSuite

class SnapBlockDrawingSpec extends FunSuite {
  private def document(scripts: String, blocks: String = "") = ProgrammingStateConverter.snapDocument(
    s"""<project name="p" app="Snap! 12" version="2"><scenes select="1"><scene name="p"><stage name="Stage"><scripts/><sprites select="1">
       |<sprite name="Sprite" idx="1"><blocks>$blocks</blocks><scripts>$scripts</scripts></sprite></sprites></stage></scene></scenes></project>""".stripMargin)
    .fold(failure => fail(failure.message), identity)

  private def words(image: SnapBlockImage): Vector[String] = """<text [^>]*>([^<]*)</text>""".r.findAllMatchIn(image.svg).map(_.group(1)).toVector.distinct

  private def drawn(scripts: String, language: HumanLanguage = English, blocks: String = ""): SnapBlockImage =
    SnapBlockDrawing.image(document(scripts, blocks), language)

  private val loop = """<script x="0" y="0"><block s="receiveGo"/><block s="doRepeat"><l>4</l><script><block s="forward"><l>70</l></block></script></block><block s="turn"><l>90</l></block></script>"""

  test("blocks are labeled in the asked language, with Snap's own translations") {
    assert(Seq("repeat", "move", "steps", "70").forall(words(drawn(loop)).contains), words(drawn(loop)))
    assert(Seq("wiederhole", "gehe", "Schritte", "70").forall(words(drawn(loop, German)).contains), words(drawn(loop, German)))
  }

  test("each numbered block has its place, a block in a slot within the block around it, and no number is drawn") {
    val (marked, count) = SnapBlockMarks.marked(document(loop))
    val image = SnapBlockDrawing.image(marked, English)
    assertEquals(image.regions.map(_.number).sorted, (1 to count).toVector)
    assertEquals(image.copy(regions = Vector.empty), drawn(loop), "the marks change nothing on the image")
    val Seq(repeat, forward, turn) = image.regions.sortBy(_.number): @unchecked
    assertEquals(SnapBlockRegion.innermostAt(image.regions, forward.left + forward.width / 2, forward.top + forward.height / 2), Some(forward))
    assertEquals(SnapBlockRegion.innermostAt(image.regions, repeat.left + 0.001, repeat.top + repeat.height / 2), Some(repeat))
    assertEquals(SnapBlockRegion.innermostAt(image.regions, turn.left + turn.width / 2, turn.top + turn.height / 2), Some(turn))
  }

  test("green-flag scripts stand first, then the program's own blocks, then the others") {
    def script(y: Int, blocks: String) = s"""<script x="0" y="$y">$blocks</script>"""

    val image = drawn(script(0, """<block s="forward"><l>1</l></block>""") + script(50, """<block s="receiveGo"/><block s="forward"><l>2</l></block>"""),
      blocks = """<block-definition s="spin" type="command" category="motion"><inputs/><script><block s="forward"><l>3</l></block></script></block-definition>""")
    assertEquals(words(image).filter(_.matches("\\d")), Vector("2", "3", "1"))
  }

  test("the innermost block at a point is the smallest one holding it") {
    val regions = Seq(SnapBlockRegion(1, left = 0.1, top = 0.1, width = 0.6, height = 0.5), SnapBlockRegion(2, left = 0.2, top = 0.25, width = 0.3, height = 0.1))
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.3, 0.3).map(_.number), Some(2))
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.15, 0.15).map(_.number), Some(1))
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.9, 0.9), None)
  }
}
