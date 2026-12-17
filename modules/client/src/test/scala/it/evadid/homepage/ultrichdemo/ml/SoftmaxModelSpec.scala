package it.evadid.homepage.ultrichdemo.ml

import munit.FunSuite

class SoftmaxModelSpec extends FunSuite {
  private val model = SoftmaxModel(
    labels = Vector("CORRECT", "LOGIC_EDGE_CASE"),
    featureIndex = Map("tests_failed" -> 0, "lines" -> 1),
    weights = Array(Array(-2.0, 0.0), Array(2.0, 0.5)),
    bias = Array(1.0, 0.0),
    mean = Some(Array(0.0, 10.0)),
    std = Some(Array(1.0, 0.0))
  )

  test("predictions are a softmax over the standardized features") {
    val probs = model.predictProbs(Map("tests_failed" -> 1.0, "lines" -> 12.0, "unknown" -> 5.0))
    // standardized: tests_failed = 1, lines = (12 - 10) / 1 (a zero std counts as 1) = 2
    val logits = Seq(1.0 - 2.0, 2.0 + 1.0)
    val expected = logits.map(math.exp).map(_ / logits.map(math.exp).sum)
    assertEqualsDouble(probs(0), expected(0), 1e-9)
    assertEqualsDouble(probs(1), expected(1), 1e-9)
    assertEquals(model.predictLabel(Map("tests_failed" -> 1.0, "lines" -> 12.0))._1, "LOGIC_EDGE_CASE")
    assertEquals(model.predictLabel(Map.empty)._1, "CORRECT")
  }

  test("top contributors rank features by their weighted share for a class") {
    val top = model.topContributors(Map("tests_failed" -> 1.0, "lines" -> 12.0), "LOGIC_EDGE_CASE", k = 1)
    assertEquals(top, Seq("tests_failed" -> 2.0))
    assertEquals(model.topContributors(Map.empty, "MISSING"), Nil)
  }
}
