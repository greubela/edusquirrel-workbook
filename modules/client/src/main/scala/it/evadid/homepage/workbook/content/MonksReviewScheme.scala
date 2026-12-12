package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, LikertScaleInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.grading.GradingImportance.HIDDEN_TEST
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
import it.evadid.workbook.review.*

/** How submissions of [[CreateMonksWorkbook]] are graded (20 points), as the course's grading table lists them.
  *
  *  - Sections 1 and 2: the graded questions finished ([[ReviewFacts.finished]]) and their failed checks together.
  *  - Section 3: an editor task is green when its drawing matches: its program is drawn again with the current shape
  *    grader only, as the version deployed before the update had other graders. Style criteria are the reviewer's.
  *  - Section 4: the Koch table, its checks (at most two: one failed), the drawing, and the hidden test of other
  *    lengths and depths, which also asks for recursion; whether the idea is recursive is the reviewer's.
  *  - The survey's answers follow as details: consent, the Likert items (1 to 5) and the free text.
  */
object MonksReviewScheme {
  private def label(key: String): LanguageMapContentId = LanguageMapContentId("submissionReview/monks" + key.capitalize)
  private def ids(names: String*): Seq[String] = names.map("monks-" + _)

  val storyQuestions: Seq[String] = ids("a1", "a3", "a4-match", "a2", "an", "a8b", "a8c", "a7", "a6")
  val towerQuestions: Seq[String] = ids("c1-match", "c2", "c2b", "towerCode", "strichliste")
  val editorTasks: Seq[String] = ids("e1", "e3", "e4", "e5", "e6b")
  val kochTable: String = "monks-k1"
  val snowflake: String = "monks-k4"

  private def isShape(grader: WorkbookInteractionGrader[?, ?]): Boolean = grader.isInstanceOf[RecreateShapeGrader]
  private def isHidden(grader: WorkbookInteractionGrader[?, ?]): Boolean = grader.importance == HIDDEN_TEST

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

  private def survey(item: Int): ReviewDetail = ReviewDetail(label(s"survey$item"), _.answer(LikertScaleInteractionFormat, "monks-survey")
    .flatMap(_.selectedRightIndicesByLeftIndex.lift(item).flatten).map(index => ReviewValue.Number(index + 1)))

  val scheme: ReviewScheme = ReviewScheme(
    Seq(
      ReviewSection(label("storySection"), Seq(
        criterion("storyMost", shows = storyQuestions)(facts => Some(facts.finished(storyQuestions) >= 7)),
        criterion("storyAll", shows = storyQuestions)(facts => Some(facts.finished(storyQuestions) == storyQuestions.size)),
        criterion("storyTries", shows = storyQuestions)(facts => Some(facts.failedChecks(storyQuestions) <= 4)))),
      ReviewSection(label("towerSection"), Seq(
        criterion("towerMost", shows = towerQuestions)(facts => Some(facts.finished(towerQuestions) >= 3)),
        criterion("towerAll", shows = towerQuestions)(facts => Some(facts.finished(towerQuestions) == towerQuestions.size)),
        criterion("towerTries", shows = towerQuestions)(facts => Some(facts.failedChecks(towerQuestions) <= 2)))),
      ReviewSection(label("editorSection"), Seq(
        criterion("editorMost", shows = editorTasks)(greenAtLeast(3)),
        criterion("editorAll", shows = editorTasks)(greenAtLeast(editorTasks.size)),
        criterion("editorJump", shows = ids("e3"))(_ => None),
        criterion("editorTower", shows = ids("e4"))(_ => None),
        criterion("editorPyramid", shows = ids("e5"))(_ => None),
        criterion("editorStairs", shows = ids("e6b"))(_ => None))),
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
    (editorTasks.map(_ -> (isShape: WorkbookInteractionGrader[?, ?] => Boolean)) :+ (snowflake -> ((_: WorkbookInteractionGrader[?, ?]) => true))).toMap)
}
