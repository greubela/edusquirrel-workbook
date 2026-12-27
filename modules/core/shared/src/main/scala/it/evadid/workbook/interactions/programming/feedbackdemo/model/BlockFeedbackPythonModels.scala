package it.evadid.workbook.interactions.programming.feedbackdemo.model

/** A unit test of a demo exercise as the tutor knows it: its name, its assert statements and its hint in the
  * feedback's language, from its grader ([[it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader]]).
  */
final case class BlockFeedbackPythonTest(
    name: String,
    code: String,
    hint: Option[String] = None
)
