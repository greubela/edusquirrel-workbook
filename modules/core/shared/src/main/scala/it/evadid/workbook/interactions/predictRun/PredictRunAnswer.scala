package it.evadid.workbook.interactions.predictRun

import it.evadid.workbook.elements.WorkbookContent
import upickle.default.ReadWriter
import upickle.implicits.key

/** How a [[PredictRunInteraction]] asks for its prediction; its author chooses. */
enum PredictionKind derives ReadWriter {
  /** In the learner's own words. */
  @key("Text") case Text

  /** The prediction before the learner made one. */
  def start: Prediction = this match {
    case Text => Prediction.Text("")
  }

  /** Whether `prediction` is one of this kind. */
  def accepts(prediction: Prediction): Boolean = (this, prediction) match {
    case (Text, _: Prediction.Text) => true
  }
}

/** What a learner predicts, one case for each [[PredictionKind]]. */
enum Prediction derives ReadWriter {
  @key("Text") case Text(text: String)

  /** Whether the learner predicted anything, right or wrong. */
  def isGiven: Boolean = this match {
    case Text(text) => !text.isBlank
  }

  /** The prediction as it is read once it is made. */
  def content: WorkbookContent = this match {
    case Text(text) => WorkbookContent.HardcodedContent(text)
  }
}

/** The learner's prediction and whether they ran the program after it. Running needs a prediction and settles it: both
  * transitions leave an answer unchanged where they do not apply.
  */
case class PredictRunAnswer(prediction: Prediction, wasRun: Boolean = false) derives ReadWriter {
  require(!wasRun || prediction.isGiven, "A program runs only after a prediction")

  def predict(changed: Prediction): PredictRunAnswer = if wasRun then this else copy(prediction = changed)

  def run: PredictRunAnswer = if prediction.isGiven then copy(wasRun = true) else this
}
