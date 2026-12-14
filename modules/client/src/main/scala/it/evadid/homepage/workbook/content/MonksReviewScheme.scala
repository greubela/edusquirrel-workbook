package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, LikertScaleInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.grading.GradingImportance.HIDDEN_TEST
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleGraphic}
import it.evadid.workbook.review.*

/** How submissions of [[CreateMonksWorkbook]] are graded (20 points), as the course's grading table lists them.
  *
  *  - Sections 1 and 2: all graded questions finished ([[ReviewFacts.finished]]), and their failed checks together.
  *  - Section 3: an editor task is green when its drawing matches: its program is drawn again with the current shape
  *    grader only, as the version deployed before the update had other graders. Whether a task is solved as asked is
  *    checked by the review's own tests ([[ReviewRegrade.checks]]): `springe` draws nothing; tower, pyramid and stairs
  *    draw the shape also for another size, and only by recursion; the pyramid's `main` is as given. A task whose
  *    drawing and checks pass meets its criterion; any other is the reviewer's, as a renamed method or another valid
  *    approach fails the checks.
  *  - Section 4: the Koch table, its checks (at most two: one failed), the drawing, and the hidden test of other
  *    lengths and depths, which also asks for recursion; whether the idea is recursive is the reviewer's.
  *  - The survey's answers follow as details: consent, the Likert items (1 to 5) and the free text.
  */
object MonksReviewScheme {
  import ProgrammingUnitTestGrader.DrawingTest

  private def label(key: String): LanguageMapContentId = LanguageMapContentId("submissionReview/monks" + key.capitalize)
  private def ids(names: String*): Seq[String] = names.map("monks-" + _)

  val storyQuestions: Seq[String] = ids("a1", "a3", "a4-match", "a2", "an", "a8b", "a8c", "a7", "a6")
  val towerQuestions: Seq[String] = ids("c1-match", "c2", "c2b", "towerCode", "strichliste")
  val editorTasks: Seq[String] = ids("e1", "e3", "e4", "e5", "e6b")
  val kochTable: String = "monks-k1"
  val snowflake: String = "monks-k4"

  private def isShape(grader: WorkbookInteractionGrader[?, ?]): Boolean = grader.isInstanceOf[RecreateShapeGrader]
  private def isHidden(grader: WorkbookInteractionGrader[?, ?]): Boolean = grader.importance == HIDDEN_TEST

  /** A test of the review's own on the program's methods, by their Python names. */
  private def check(id: String, test: String, drawing: Option[DrawingTest] = None): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader("review-monks-" + id, test, sharedProgram = true, drawingTest = drawing)

  /** `method(size)` draws `shape` of that size, and without recursion it does not. */
  private def recursiveDrawing(id: String, method: String, size: Int, shape: List[TurtleCommand[Double]]): ProgrammingUnitTestGrader =
    check(id, s"""assert run_function("$method", [$size])["status"] == "Completed"""",
      Some(DrawingTest.Matches(TurtleGraphic(shape), requireRecursion = true)))

  /** Tests are single assertions, so the pen state before each move is read from the commands before it. */
  val jumpDrawsNothing: ProgrammingUnitTestGrader = check("e3-jump",
    """assert all(command[0] not in ("forward", "backward", "goto", "setx", "sety", "home", "circle")
      |           or [pen[0] for pen in commands[:index] if pen[0] in ("penup", "pendown")][-1:] == ["penup"]
      |           for commands in [run_function("springe", [50])["commands"]] for index, command in enumerate(commands))""".stripMargin)
  val towerRecursive: ProgrammingUnitTestGrader = recursiveDrawing("e4-recursive", "zeichne_turm", 3, CreateMonksWorkbook.Sketch.turm(3))
  val pyramidRecursive: ProgrammingUnitTestGrader =
    recursiveDrawing("e5-recursive", "zeichne_pyramide", 5, CreateMonksWorkbook.Sketch.pyramide(5))
  /** The calls the startup function makes are the traced calls without a parent. */
  val pyramidMain: ProgrammingUnitTestGrader = check("e5-main",
    """assert [(call["name"], call["arguments"]) for call in run_program(trace_calls=True)["calls"] if call["parent"] is None] == \
      |    [("zeichne_pyramide", (4,)), ("springe", (100,)), ("zeichne_pyramide", (3,))]""".stripMargin)
  val stairsRecursive: ProgrammingUnitTestGrader = recursiveDrawing("e6b-recursive", "zeichne_treppe", 5, CreateMonksWorkbook.Sketch.treppe(5))

  /** How each editor task and the snowflake are graded again: the shape grader and the task's checks, or all graders. */
  private val regrade: Map[String, ReviewRegrade] = Map(
    "monks-e1" -> ReviewRegrade(isShape),
    "monks-e3" -> ReviewRegrade(isShape, Seq(jumpDrawsNothing)),
    "monks-e4" -> ReviewRegrade(isShape, Seq(towerRecursive)),
    "monks-e5" -> ReviewRegrade(isShape, Seq(pyramidRecursive, pyramidMain)),
    "monks-e6b" -> ReviewRegrade(isShape, Seq(stairsRecursive)),
    snowflake -> ReviewRegrade(_ => true))

  private def criterion(id: String, points: Int = 1, shows: Seq[String] = Nil)(decide: ReviewFacts => Option[Boolean]): ReviewCriterion =
    ReviewCriterion(id, label(id), points, shows, decide)

  /** At least `needed` of the editor tasks drew the right shape; undecided while a task could not be drawn again and
    * could still tip the balance.
    */
  private def greenAtLeast(needed: Int)(facts: ReviewFacts): Option[Boolean] = {
    val drawn = editorTasks.map(facts.passedAgain(_, isShape))
    val green = drawn.count(_.contains(true))
    if green >= needed then Some(true) else Option.when(green + drawn.count(_.isEmpty) < needed)(false)
  }

  /** The task `id` is solved as asked: its drawing (with `shape`) and all its checks passed; otherwise the reviewer's. */
  private def asAsked(id: String, shape: Boolean = true)(facts: ReviewFacts): Option[Boolean] = {
    val checks = regrade(id).checks
    facts.passedAgain(id, grader => shape && isShape(grader) || checks.contains(grader)).filter(identity)
  }

  private def survey(item: Int): ReviewDetail = ReviewDetail(label(s"survey$item"), _.answer(LikertScaleInteractionFormat, "monks-survey")
    .flatMap(_.selectedRightIndicesByLeftIndex.lift(item).flatten).map(index => ReviewValue.Number(index + 1)))

  val scheme: ReviewScheme = ReviewScheme(
    Seq(
      ReviewSection(label("storySection"), Seq(
        criterion("storyAll", points = 2, shows = storyQuestions)(facts => Some(facts.finished(storyQuestions) == storyQuestions.size)),
        criterion("storyTries", shows = storyQuestions)(facts => Some(facts.failedChecks(storyQuestions) <= 4)))),
      ReviewSection(label("towerSection"), Seq(
        criterion("towerAll", points = 2, shows = towerQuestions)(facts => Some(facts.finished(towerQuestions) == towerQuestions.size)),
        criterion("towerTries", shows = towerQuestions)(facts => Some(facts.failedChecks(towerQuestions) <= 2)))),
      ReviewSection(label("editorSection"), Seq(
        criterion("editorMost", shows = editorTasks)(greenAtLeast(3)),
        criterion("editorAll", shows = editorTasks)(greenAtLeast(editorTasks.size)),
        criterion("editorJump", shows = ids("e3"))(asAsked("monks-e3", shape = false)),
        criterion("editorTower", shows = ids("e4"))(asAsked("monks-e4")),
        criterion("editorPyramid", shows = ids("e5"))(asAsked("monks-e5")),
        criterion("editorStairs", shows = ids("e6b"))(asAsked("monks-e6b")))),
      ReviewSection(label("kochSection"), Seq(
        criterion("kochTable", shows = Seq(kochTable))(facts => Some(facts.finished(Seq(kochTable)) == 1)),
        criterion("kochTries", shows = Seq(kochTable))(facts => Some(facts.failedChecks(Seq(kochTable)) <= 1)),
        criterion("kochDrawing", points = 2, shows = Seq(snowflake))(_.passedAgain(snowflake, isShape)),
        criterion("kochRecursive", points = 2, shows = Seq(snowflake))(_ => None),
        criterion("kochGeneral", points = 2, shows = Seq(snowflake))(_.passedAgain(snowflake, isHidden))))),
    ReviewDetail(label("consent"), _.answer(LabeledCheckboxInteractionFormat, "monks-survey-consent")
      .map(consent => ReviewValue.Text(if consent then "True" else "False"))) +:
      ((0 until 11).map(survey) ++ Seq(
        ReviewDetail(label("surveyFlowchart"), _.answer(LikertScaleInteractionFormat, "monks-survey-flowchart")
          .flatMap(_.selectedRightIndicesByLeftIndex.headOption.flatten).map(index => ReviewValue.Number(index + 1))),
        ReviewDetail(label("feedback"), _.answer(TextInteractionFormat, "free-feedback").filter(_.trim.nonEmpty).map(ReviewValue.Text(_))))),
    regrade)
}
