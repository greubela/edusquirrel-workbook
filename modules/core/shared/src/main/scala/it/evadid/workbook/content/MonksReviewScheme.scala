package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.{
  LabeledCheckboxInteractionFormat, LikertScaleInteractionFormat, TextInteractionFormat,
  TurtleRecreateShapeInteractionFormat
}
import it.evadid.workbook.abstractions.grading.GradingImportance.HIDDEN_TEST
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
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
  private def label(key: String): LanguageMapContentId = LanguageMapContentId("submissionReview/monks" + key.capitalize)

  private def ids(names: String*): Seq[ElementId] = names.map(name => ElementId("monks-" + name))

  val storyQuestions: Seq[ElementId] = ids("a1", "a3", "a4-match", "a2", "an", "a8b", "a8c", "a7", "a6")
  val towerQuestions: Seq[ElementId] = ids("c1-match", "c2", "c2b", "towerCode", "strichliste")
  val editorTasks: Seq[ElementId] = ids("e1", "e3", "e4", "e5", "e6b")
  val kochTable: ElementId = ElementId("monks-k1")
  val snowflake: ElementId = ElementId("monks-k4")

  private def isShape(grader: WorkbookInteractionGrader[?, ?]): Boolean = grader.isInstanceOf[RecreateShapeGrader]

  private def isHidden(grader: WorkbookInteractionGrader[?, ?]): Boolean = grader.importance == HIDDEN_TEST

  private val jumpDrawsNothing: ProgrammingUnitTestGrader = ReviewChecks.drawsNothing("monks-e3-jump", "springe", Seq(50))
  private val towerRecursive: ProgrammingUnitTestGrader =
    ReviewChecks.drawsRecursively("monks-e4-recursive", "zeichne_turm", 3, CreateMonksWorkbook.Sketch.turm(3))
  private val pyramidRecursive: ProgrammingUnitTestGrader =
    ReviewChecks.drawsRecursively("monks-e5-recursive", "zeichne_pyramide", 5, CreateMonksWorkbook.Sketch.pyramide(5))
  private val pyramidMain: ProgrammingUnitTestGrader = ReviewChecks.startCalls("monks-e5-main",
    Seq("zeichne_pyramide" -> Seq(4), "springe" -> Seq(100), "zeichne_pyramide" -> Seq(3)))
  private val stairsRecursive: ProgrammingUnitTestGrader =
    ReviewChecks.drawsRecursively("monks-e6b-recursive", "zeichne_treppe", 5, CreateMonksWorkbook.Sketch.treppe(5))

  private def drawing(select: WorkbookInteractionGrader[?, ?] => Boolean, checks: ProgrammingUnitTestGrader*) =
    ReviewRegrade(TurtleRecreateShapeInteractionFormat, select, checks)

  /** How each editor task and the snowflake are graded again: the shape grader and the task's checks, or all graders. */
  private val regrade: Map[ElementId, ReviewRegrade[?]] = Map(
    ElementId("monks-e1") -> drawing(isShape),
    ElementId("monks-e3") -> drawing(isShape, jumpDrawsNothing),
    ElementId("monks-e4") -> drawing(isShape, towerRecursive),
    ElementId("monks-e5") -> drawing(isShape, pyramidRecursive, pyramidMain),
    ElementId("monks-e6b") -> drawing(isShape, stairsRecursive),
    snowflake -> drawing(_ => true))

  private def criterion(id: String, points: Int = 1, shows: Seq[ElementId] = Nil)(decide: ReviewFacts => Option[Boolean]): ReviewCriterion =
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
  private def asAsked(id: ElementId, shape: Boolean = true)(facts: ReviewFacts): Option[Boolean] = {
    val checks = regrade(id).checks
    facts.passedAgain(id, grader => shape && isShape(grader) || checks.contains(grader)).filter(identity)
  }

  private def survey(item: Int): ReviewDetail = ReviewDetail(label(s"survey$item"), _.answer(LikertScaleInteractionFormat, ElementId("monks-survey"))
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
        criterion("editorJump", shows = ids("e3"))(asAsked(ElementId("monks-e3"), shape = false)),
        criterion("editorTower", shows = ids("e4"))(asAsked(ElementId("monks-e4"))),
        criterion("editorPyramid", shows = ids("e5"))(asAsked(ElementId("monks-e5"))),
        criterion("editorStairs", shows = ids("e6b"))(asAsked(ElementId("monks-e6b"))))),
      ReviewSection(label("kochSection"), Seq(
        criterion("kochTable", shows = Seq(kochTable))(facts => Some(facts.finished(Seq(kochTable)) == 1)),
        criterion("kochTries", shows = Seq(kochTable))(facts => Some(facts.failedChecks(Seq(kochTable)) <= 1)),
        criterion("kochDrawing", points = 2, shows = Seq(snowflake))(_.passedAgain(snowflake, isShape)),
        criterion("kochRecursive", points = 2, shows = Seq(snowflake))(_ => None),
        criterion("kochGeneral", points = 2, shows = Seq(snowflake))(_.passedAgain(snowflake, isHidden))))),
    ReviewDetail(label("consent"), _.answer(LabeledCheckboxInteractionFormat, ElementId("monks-survey-consent"))
      .map(consent => ReviewValue.Text(if consent then "True" else "False"))) +:
      ((0 until 11).map(survey) ++ Seq(
        ReviewDetail(label("surveyFlowchart"), _.answer(LikertScaleInteractionFormat, ElementId("monks-survey-flowchart"))
          .flatMap(_.selectedRightIndicesByLeftIndex.headOption.flatten).map(index => ReviewValue.Number(index + 1))),
        ReviewDetail(label("feedback"), _.answer(TextInteractionFormat, ElementId("free-feedback")).filter(_.trim.nonEmpty).map(ReviewValue.Text(_))))),
    regrade)
}
