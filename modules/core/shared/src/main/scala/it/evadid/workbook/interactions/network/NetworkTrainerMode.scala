package it.evadid.workbook.interactions.network

import upickle.default.ReadWriter
import upickle.implicits.key

/** What the network trainer does with its network, in the order it offers them: changing single weights, training it,
  * or testing it, which leaves it as it is. A task names the ones it offers ([[NetworkTrainingInteraction.modes]]).
  */
enum NetworkTrainerMode derives ReadWriter {
  @key("weights") case Weights
  @key("train") case Train
  @key("test") case Test
}
