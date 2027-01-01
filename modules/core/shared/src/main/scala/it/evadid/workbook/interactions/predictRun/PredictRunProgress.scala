package it.evadid.workbook.interactions.predictRun

import upickle.default.ReadWriter
import upickle.implicits.key

/** How far a [[PredictRunInteraction]] is; its `result` only follows a prediction. */
enum PredictRunProgress derives ReadWriter {
  /** The prediction is at its start. */
  @key("Open") case Open
  /** There is a prediction, and no result yet. */
  @key("Predicted") case Predicted
  /** The result of the run is there; this is final. */
  @key("ResultGenerated") case ResultGenerated

  /** After the prediction changed to one that is `predicted` or back to its start. */
  def withPrediction(predicted: Boolean): PredictRunProgress =
    if this == ResultGenerated then this else if predicted then Predicted else Open

  /** After the program's result is there, which counts only for a prediction. */
  def withResult: PredictRunProgress = if this == Open then this else ResultGenerated
}
