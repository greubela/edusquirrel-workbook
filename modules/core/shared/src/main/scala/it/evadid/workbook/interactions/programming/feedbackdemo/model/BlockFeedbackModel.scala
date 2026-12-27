package it.evadid.workbook.interactions.programming.feedbackdemo.model

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage

/** What the demo tutor writes a hint about ([[it.evadid.workbook.interactions.programming.feedbackdemo.DemoTutorScaffolder]]):
  * the exercise `exerciseId` with its task in `humanLanguage`, the answer's Python source, whether the task asks for a
  * script rather than a function, and the exercise's tests.
  */
final case class BlockFeedbackRequest(
    exerciseId: String,
    exerciseText: String,
    pythonSource: String,
    humanLanguage: HumanLanguage,
    isScriptExercise: Boolean = false,
    visibleTests: Seq[BlockFeedbackPythonTest] = Nil,
    hiddenTests: Seq[BlockFeedbackPythonTest] = Nil
)
