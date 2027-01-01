package it.evadid.workbook.interactions.predictRun

import munit.FunSuite

class PredictRunAnswerSpec extends FunSuite {
  private val start = PredictRunAnswer(PredictionKind.Text.start)

  test("a program runs only after a prediction, and running settles the prediction") {
    assertEquals(start.run, start)
    assertEquals(start.predict(Prediction.Text(" \n")).run.wasRun, false)
    val ran = start.predict(Prediction.Text("a square")).run
    assertEquals(ran, PredictRunAnswer(Prediction.Text("a square"), wasRun = true))
    assertEquals(ran.predict(Prediction.Text("a circle")), ran)
    intercept[IllegalArgumentException](start.copy(wasRun = true))
  }
}
