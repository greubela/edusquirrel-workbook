package it.evadid.workbook.interactions.programming

import upickle.default.ReadWriter
import upickle.implicits.key

/** Which scaffolder writes a programming exercise's hints: the standard one, or the feedback demo's tutor, a relic that
  * a later design unifies with the standard one ([[docs/project/feedback-demo/design.md]]).
  */
enum HintScaffolding derives ReadWriter {
  @key("Standard") case Standard
  @key("DemoTutor") case DemoTutor
}
