package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German, Python}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.interactions.table.EditableTableCell
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.workbook.content.SharedHeadings
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.{ContentView, WorkbookContent}
import it.evadid.workbook.interactions.clustering.{NearestNeighbours, NeighbourGroup, PointGroupsInteraction}
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction

/** Martin Jakobs' workbook "Wie „erkennt“ ein Computer Gesichter?" (`20251117ArbeitsheftGesichtserkennung.zip`) in the
  * language map `faceRecognitionWorkbook`, its chapters as sections `s1` … `s9`:
  * [face recognition workbook](docs/lookandfeel/workbooks/face-recognition.md).
  */
case class CreateFaceRecognitionWorkbook() extends WorkbookFactory {
  import CreateFaceRecognitionWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("workbookFaceRecognition")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  override def createWorkbook: Workbook = workbook(key("title"), List(introduction, society, machines, vectors,
    neighbours, clustering, implementation, realImages, reflection), User("Martin Jakobs", UserId("author-face-recognition-martin-jakobs"), ""))

  private def introduction = {
    WorkbookSection.titled(ElementId("face-s1"), key("s1Title"), List(
      ExerciseContainer(ElementId("face-s1-overview-box"), SharedHeadings.overview, List(
        ContentDisplay.text(ElementId("face-s1-title-image"), key("s1TitleImage")),
        ContentDisplay.text(ElementId("face-s1-question"), key("s1Question")),
        ContentDisplay.text(ElementId("face-s1-goal"), key("s1Goal")),
        ContentDisplay.text(ElementId("face-s1-influence"), key("s1Influence"))))))
  }

  private def society = {
    WorkbookSection.titled(ElementId("face-s2"), key("s2Title"), List(
      ExerciseContainer.text(ElementId("face-s2-examples"), SharedHeadings.overview, key("s2Examples")),
      ExerciseContainer(ElementId("face-s2-everyday-box"), key("s2EverydayTitle"), List(
        ContentDisplay.text(ElementId("face-s2-everyday"), key("s2Everyday")),
        TextInteraction(ElementId("face-s2-everyday-answer")))),
      ExerciseContainer(ElementId("face-s2-problems-box"), key("s2ProblemsTitle"), List(
        ContentDisplay.text(ElementId("face-s2-problems"), key("s2Problems")),
        AnswerTableInteraction.editable(ElementId("face-s2-problems-table"), key("s2ProblemsTitle"), List(key("discrimination"), key("misclassification"), key("surveillance"), key("privacy"), key("manipulation")), List(key("s2Example")), Some(key("s2Field"))))),
      ExerciseContainer(ElementId("face-s2-cases-box"), key("s2CasesTitle"), List(
        ContentDisplay.text(ElementId("face-s2-controversial"), key("s2Controversial")),
        ContentDisplay.text(ElementId("face-s2-cases"), key("s2Cases")),
        LabeledWorkbookElement.text(ElementId("face-s2-case1-box"), key("s2Case1Title"), key("s2Case1"), StoryLabel),
        ContentDisplay.text(ElementId("face-s2-case1-question"), key("s2Case1Question")),
        TextInteraction(ElementId("face-s2-case1-answer")),
        LabeledWorkbookElement.text(ElementId("face-s2-case2-box"), key("s2Case2Title"), key("s2Case2"), StoryLabel),
        ContentDisplay.text(ElementId("face-s2-case2-security"), key("s2Case2Security")),
        TextInteraction(ElementId("face-s2-case2-security-answer")),
        ContentDisplay.text(ElementId("face-s2-case2-concerns"), key("s2Case2Concerns")),
        TextInteraction(ElementId("face-s2-case2-concerns-answer"))))))
  }

  private def machines = {
    WorkbookSection.titled(ElementId("face-s3"), key("s3Title"), List(
      ExerciseContainer(ElementId("face-s3-intro-box"), SharedHeadings.overview, List(
        ContentDisplay.text(ElementId("face-s3-intro"), key("s3Intro")),
        ContentDisplay.text(ElementId("face-s3-vector-image"), key("s3VectorImage")),
        ContentDisplay.text(ElementId("face-s3-grid-image"), key("s3GridImage")))),
      ExerciseContainer(ElementId("face-s3-observe-box"), key("s3ObserveTitle"), List(
        ContentDisplay.text(ElementId("face-s3-observe"), key("s3Observe")),
        TextInteraction(ElementId("face-s3-observe-answer")))),
      ExerciseContainer(ElementId("face-s3-compare-box"), key("s3CompareTitle"), List(
        ContentDisplay.text(ElementId("face-s3-compare"), key("s3Compare")),
        ContentDisplay.text(ElementId("face-s3-two-grids"), key("s3TwoGrids")),
        ContentDisplay.text(ElementId("face-s3-points"), key("s3Points")),
        ContentDisplay.text(ElementId("face-s3-points-image"), key("s3PointsImage")),
        ContentDisplay.text(ElementId("face-s3-points-meaning"), key("s3PointsMeaning")))),
      ExerciseContainer(ElementId("face-s3-count-box"), key("s3CountTitle"), List(
        ContentDisplay.text(ElementId("face-s3-count"), key("s3Count")),
        PointGroupsInteraction(ElementId("face-s3-count-groups"), people))),
      ExerciseContainer(ElementId("face-s3-assign-box"), key("s3AssignTitle"), List(
        ContentDisplay.text(ElementId("face-s3-new-point"), key("s3NewPoint")),
        ContentDisplay.text(ElementId("face-s3-assign"), key("s3Assign")),
        ContentDisplay.text(ElementId("face-s3-assign-image"), key("s3AssignImage")),
        WorkbookContentChoiceInteraction.ticked(ElementId("face-s3-assign-choice"), key("s3AssignChoice"), List(key("red"), key("blue"), key("orange")), List(key("orange"))),
        TextInteraction(ElementId("face-s3-assign-answer")))),
      ExerciseContainer.text(ElementId("face-s3-steps"), SharedHeadings.learned, key("s3Steps"))))
  }

  private def vectors = {
    WorkbookSection.titled(ElementId("face-s4"), key("s4Title"), List(
      ExerciseContainer(ElementId("face-s4-intro-box"), SharedHeadings.overview, List(
        ContentDisplay.text(ElementId("face-s4-intro"), key("s4Intro")),
        ContentDisplay.text(ElementId("face-s4-portraits"), key("s4Portraits")))),
      ExerciseContainer(ElementId("face-s4-common-box"), key("s4CommonTitle"), List(
        ContentDisplay.text(ElementId("face-s4-common"), key("s4Common")),
        TextInteraction(ElementId("face-s4-common-answer")))),
      ExerciseContainer(ElementId("face-s4-similar-box"), key("s4SimilarTitle"), List(
        ContentDisplay.text(ElementId("face-s4-similar"), key("s4Similar")),
        TextInteraction(ElementId("face-s4-similar-answer")))),
      ExerciseContainer(ElementId("face-s4-failed-box"), key("s4FailedTitle"), List(
        ContentDisplay.text(ElementId("face-s4-condition"), key("s4Condition")),
        ContentDisplay.text(ElementId("face-s4-failed"), key("s4Failed")),
        TextInteraction(ElementId("face-s4-failed-answer"))))))
  }

  private def neighbours = {
    val points = List("point1", "point2", "point3", "point4")
    val votes = List("red", "blue", "tie")
    val assigned = List("red", "blue", "notUnique")
    // Measured on the figures: k = 3 finds blue, red, red; k = 5 blue, red, red, blue, red; k = 2 one of each.
    // Each figure of the original is followed by the table rows it answers, so that figure and answer stay together.
    def votesFor(figureId: ElementId, figure: String, rows: (String, String, String)*): Seq[WorkbookElement] = List(ContentDisplay.text(figureId, key(figure)),
      AnswerTableInteraction(ElementId(s"${figureId.text}-table"), key(s"${figure}Title"), rows.map(row => key(row._1)),
        List(key("s5NeighbourColours"), key("s5MostFrequent"), key("s5Assigned")), rows.map((_, vote, assignment) => List(EditableTableCell(), EditableTableCell.choice(votes.map(key), Some(key(vote))), EditableTableCell.choice(assigned.map(key), Some(key(assignment))))), Some(key("s5K"))))
    WorkbookSection.titled(ElementId("face-s5"), key("s5Title"), List(
      ExerciseContainer.text(ElementId("face-s5-intro"), SharedHeadings.overview, key("s5Intro")),
      ExerciseContainer(ElementId("face-s5-nearest-box"), key("s5NearestTitle"), List(
        ContentDisplay.text(ElementId("face-s5-nearest"), key("s5Nearest")),
        ContentDisplay.text(ElementId("face-s5-nearest-image"), key("s5NearestImage")),
        AnswerTableInteraction(ElementId("face-s5-nearest-table"), key("s5NearestTitle"), List(key("nearest"), key("secondNearest"), key("thirdNearest")), List(key("s5Number")), List("point3", "point2", "point4").map(expected => List(EditableTableCell.choice(points.map(key), Some(key(expected)))))))),
      ExerciseContainer(ElementId("face-s5-guess-box"), key("s5GuessTitle"), List(
        ContentDisplay.text(ElementId("face-s5-guess"), key("s5Guess")),
        WorkbookContentChoiceInteraction.ticked(ElementId("face-s5-guess-choice"), key("s5GuessChoice"), List(key("red"), key("green"), key("yellow")), List(key("red"))),
        TextInteraction(ElementId("face-s5-guess-answer")))),
      ExerciseContainer(ElementId("face-s5-votes-box"), key("s5VotesTitle"), List(
        ContentDisplay.text(ElementId("face-s5-colours-lead"), key("s5ColoursLead")),
        ContentDisplay.text(ElementId("face-s5-votes"), key("s5Votes"))) ++ (votesFor(ElementId("face-s5-votes-k3-k1"), "s5VotesK3K1", ("k3", "red", "red"), ("k1", "blue", "blue")) ++
        votesFor(ElementId("face-s5-votes-k5"), "s5VotesK5", ("k5", "red", "red")) ++ votesFor(ElementId("face-s5-votes-k2"), "s5VotesK2", ("k2", "tie", "notUnique")))),
      ExerciseContainer(ElementId("face-s5-unique-box"), key("s5UniqueTitle"), List(
        ContentDisplay.text(ElementId("face-s5-unique"), key("s5Unique")),
        Slideshow(ElementId("face-s5-unique-slides"), (1 to 7).map(k =>
          ContentDisplay(ElementId(s"face-s5-unique-k$k"), WorkbookContent.DerivedContent(WorkbookContent(key("s5Steps")), ContentView.Neighbours(colouredNeighbours, k))))),
        TextInteraction(ElementId("face-s5-unique-answer")))),
      ExerciseContainer(ElementId("face-s5-tie-box"), key("s5TieTitle"), List(
        ContentDisplay.text(ElementId("face-s5-tie"), key("s5Tie")),
        TextInteraction(ElementId("face-s5-tie-answer")))),
      ExerciseContainer.text(ElementId("face-s5-outlook"), key("s5OutlookTitle"), key("s5Outlook"))))
  }

  private def clustering = {
    WorkbookSection.titled(ElementId("face-s6"), key("s6Title"), List(
      ExerciseContainer.text(ElementId("face-s6-intro"), SharedHeadings.overview, key("s6Intro")),
      ExerciseContainer(ElementId("face-s6-k-means-box"), key("s6KMeansTitle"), List(
        LabeledWorkbookElement.group(ElementId("face-s6-advanced-box"), key("s6AdvancedTitle"), HintLabel, List(
          ContentDisplay.text(ElementId("face-s6-k-means"), key("s6KMeans")),
          ContentDisplay.text(ElementId("face-s6-k-means-image"), key("s6KMeansImage")),
          ContentDisplay.text(ElementId("face-s6-pseudocode"), key("s6Pseudocode")),
          ContentDisplay.text(ElementId("face-s6-stop"), key("s6Stop")),
          TextInteraction(ElementId("face-s6-stop-answer")),
          ContentDisplay.text(ElementId("face-s6-k-means-note"), key("s6KMeansNote")))))),
      ExerciseContainer(ElementId("face-s6-unknown-box"), key("s6UnknownTitle"), List(
        ContentDisplay.text(ElementId("face-s6-known"), key("s6Known")),
        ContentDisplay.text(ElementId("face-s6-unknown"), key("s6Unknown")),
        TextInteraction(ElementId("face-s6-unknown-answer")))),
      ExerciseContainer(ElementId("face-s6-unequal-box"), key("s6UnequalTitle"), List(
        ContentDisplay.text(ElementId("face-s6-unequal"), key("s6Unequal")),
        ContentDisplay.text(ElementId("face-s6-unequal-image"), key("s6UnequalImage")),
        TextInteraction(ElementId("face-s6-unequal-answer")))),
      ExerciseContainer(ElementId("face-s6-database-box"), key("s6DatabaseTitle"), List(
        ContentDisplay.text(ElementId("face-s6-database"), key("s6Database")),
        TextInteraction(ElementId("face-s6-database-answer"))))))
  }

  private def implementation = {
    WorkbookSection.titled(ElementId("face-s7"), key("s7Title"), List(
      ExerciseContainer(ElementId("face-s7-intro-box"), SharedHeadings.overview, List(
        ContentDisplay.text(ElementId("face-s7-intro"), key("s7Intro")),
        LabeledWorkbookElement.text(ElementId("face-s7-format-box"), key("s7FormatTitle"), key("s7Format"), TermLabel))),
      ExerciseContainer(ElementId("face-s7-abstand-box"), key("s7AbstandTitle"), List(
        LabeledWorkbookElement.text(ElementId("face-s7-distance-box"), key("s7DistanceTitle"), key("s7Distance"), TermLabel),
        ContentDisplay.text(ElementId("face-s7-abstand-task"), key("s7AbstandTask")),
        abstandStage)),
      ExerciseContainer(ElementId("face-s7-knn-box"), key("s7KnnTitle"), List(
        ContentDisplay.text(ElementId("face-s7-knn-lead"), key("s7KnnLead")),
        ContentDisplay.text(ElementId("face-s7-knn-task"), key("s7KnnTask")), knnStage)),
      ExerciseContainer(ElementId("face-s7-tie-box"), key("s7TieTitle"), List(
        ContentDisplay.text(ElementId("face-s7-tie"), key("s7Tie")),
        TextInteraction(ElementId("face-s7-tie-answer"))))))
  }

  private def realImages = {
    val failures = List("person0", "person1", "person2", "person3", "person5")
    WorkbookSection.titled(ElementId("face-s8"), key("s8Title"), List(
      ExerciseContainer(ElementId("face-s8-intro-box"), SharedHeadings.overview, List(
        ContentDisplay.text(ElementId("face-s8-image"), key("s8Image")),
        ContentDisplay.text(ElementId("face-s8-intro"), key("s8Intro")))),
      ExerciseContainer(ElementId("face-s8-failures-box"), key("s8FailuresTitle"), List(
        ContentDisplay.text(ElementId("face-s8-vectors-lead"), key("s8VectorsLead")),
        ContentDisplay.text(ElementId("face-s8-failures"), key("s8Failures"))) ++ (failures.map(person => ContentDisplay.text(ElementId(s"face-s8-$person-image"), key(s"s8${person.capitalize}Image"))) :+
        AnswerTableInteraction.editable(ElementId("face-s8-failures-table"), key("s8FailuresTitle"), failures.map(key), List(key("s8Cause")), Some(key("s8Picture"))))),
      ExerciseContainer(ElementId("face-s8-more-box"), key("s8MoreTitle"), List(
        ContentDisplay.text(ElementId("face-s8-more"), key("s8More")),
        TextInteraction(ElementId("face-s8-more-answer")))),
      ExerciseContainer.text(ElementId("face-s8-assign"), key("s8AssignTitle"), key("s8AssignLead")),
      ExerciseContainer(ElementId("face-s8-observe-box"), key("s8ObserveTitle"), List(
        ContentDisplay.text(ElementId("face-s8-observe"), key("s8Observe")),
        Slideshow(ElementId("face-s8-assign-slides"), (List(1, 3, 5, 9, 15, 25, 50, 100, 300).map(k => s"K$k") :+ "Overview").map(slide =>
          ContentDisplay.text(ElementId(s"face-s8-assign-${slide.toLowerCase}"), key(s"s8Assign$slide")))),
        TextInteraction(ElementId("face-s8-observe-answer")))),
      ExerciseContainer.text(ElementId("face-s8-reasons"), key("s8ReasonsTitle"), key("s8Reasons"))))
  }

  private def reflection = {
    WorkbookSection.titled(ElementId("face-s9"), key("s9Title"), List(
      ExerciseContainer.text(ElementId("face-s9-uses"), SharedHeadings.overview, key("s9Uses")),
      ExerciseContainer(ElementId("face-s9-order-box"), key("s9OrderTitle"), List(
        ContentDisplay.text(ElementId("face-s9-order-lead"), key("s9OrderLead")),
        ContentDisplay.text(ElementId("face-s9-order"), key("s9Order")),
        ReorderInteraction.texts(ElementId("face-s9-order-reorder"), (1 to 5).map(i => key(s"s9Step$i")), seed = 2))),
      ExerciseContainer(ElementId("face-s9-causes-box"), key("s9CausesTitle"), List(
        ContentDisplay.text(ElementId("face-s9-causes"), key("s9Causes")),
        TextInteraction(ElementId("face-s9-causes-answer")))),
      ExerciseContainer(ElementId("face-s9-databases-box"), key("s9DatabasesTitle"), List(
        ContentDisplay.text(ElementId("face-s9-databases"), key("s9Databases")),
        TextInteraction(ElementId("face-s9-databases-answer")))),
      ExerciseContainer(ElementId("face-s9-compare-box"), key("s9CompareTitle"), List(
        LabeledWorkbookElement.text(ElementId("face-s9-material-a-box"), key("s9MaterialATitle"), key("s9MaterialA"), TermLabel),
        LabeledWorkbookElement.text(ElementId("face-s9-material-b-box"), key("s9MaterialBTitle"), key("s9MaterialB"), TermLabel),
        ContentDisplay.text(ElementId("face-s9-compare"), key("s9Compare")),
        TextInteraction(ElementId("face-s9-compare-answer")))),
      ExerciseContainer(ElementId("face-s9-judge-box"), key("s9JudgeTitle"), List(
        ContentDisplay.text(ElementId("face-s9-judge"), key("s9Judge")),
        TextInteraction(ElementId("face-s9-judge-answer")))),
      ExerciseContainer.text(ElementId("face-s9-end"), key("s9EndTitle"), key("s9End"))))
  }
}

object CreateFaceRecognitionWorkbook {
  val group = "faceRecognitionWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  /** Places measured in a picture's pixels, where y runs downwards, as points of a plane, where it runs upwards. */
  private def at(places: (Int, Int)*): Seq[Point[Double]] = places.map((x, y) => Point(x.toDouble, -y.toDouble))

  /** The points of the figure `punkte-2d.png` by the person they belong to, measured in its pixels. */
  private val people: Seq[Seq[Point[Double]]] = Seq(
    at((145, 24), (71, 55), (134, 90), (62, 126)),
    at((801, 426), (871, 432), (762, 473), (836, 488)),
    at((307, 469), (240, 471), (151, 489), (291, 532), (223, 534)))

  /** The red and blue points and the black one of the figure `knn-k5.png`, measured in its pixels. */
  private val colouredNeighbours: NearestNeighbours = NearestNeighbours(Seq(
    NeighbourGroup(key("red"), 3, at((843, 47), (727, 55), (582, 94), (949, 96), (830, 126), (584, 151), (897, 200), (735, 214), (554, 238))),
    NeighbourGroup(key("blue"), 0, at((252, 57), (99, 75), (201, 151), (344, 158), (120, 164), (172, 227), (342, 239), (68, 262)))), Point(458.0, -161.0))

  /** The two functions learners complete. The original's data, a list of `[[x, y], label]`, mixes lists and texts in
    * one list, and its sorting uses a lambda, neither of which the shared program can represent: points and labels are
    * two lists here, typed in the signatures, and the given sorting returns the points' numbers.
    */
  val startingProgram: String =
    """import math
      |
      |
      |# Eingabe: Punkt 1 P1, Punkt 2 P2
      |# Ausgabe: euklidischer Abstand d
      |def abstand(P1: list[int], P2: list[int]) -> float:
      |    d = 0.0
      |    # TODO
      |    return d
      |
      |
      |# Eingabe: Punkte punkte, neuer Punkt neu
      |# Ausgabe: die Nummern der Punkte, sortiert nach ihrem Abstand zu neu
      |def reihenfolge_nach_abstand(punkte: list[list[int]], neu: list[int]) -> list[int]:
      |    rest = []
      |    for i in range(len(punkte)):
      |        rest.append(i)
      |    reihenfolge = []
      |    while len(rest) > 0:
      |        naechster = 0
      |        for j in range(len(rest)):
      |            if abstand(punkte[rest[j]], neu) < abstand(punkte[rest[naechster]], neu):
      |                naechster = j
      |        reihenfolge.append(rest[naechster])
      |        rest.pop(naechster)
      |    return reihenfolge
      |
      |
      |# Eingabe: Punkte punkte mit ihren Kennzeichnungen kennzeichnungen, neuer Punkt neu,
      |#          Anzahl der zu betrachtenden Nachbarn k
      |# Ausgabe: Kennzeichnung, welche der neue Punkt bekommt
      |def knn(punkte: list[list[int]], kennzeichnungen: list[str], neu: list[int], k: int) -> str:
      |    reihenfolge = reihenfolge_nach_abstand(punkte, neu)
      |    kennzeichnung = ""
      |    # TODO
      |    return kennzeichnung
      |""".stripMargin

  private def test(id: String, code: String) =
    ProgrammingUnitTestGrader(s"face-$id", code, publicDescription = Some(key(s"test${id.capitalize}")), sharedProgram = true)

  // The cases of the original's `test()`, with points and labels as two lists.
  private val first = """[[0, 0], [1, 1], [1, 2], [10, 10]], ["A", "A", "A", "B"]"""
  private val second = """[[0, 0], [1, 2], [2, 1], [10, 10], [5, 4], [4, 4], [6, 4]], ["A", "A", "A", "B", "C", "C", "C"]"""

  val abstandTests: Seq[ProgrammingUnitTestGrader] = List(
    test("abstand", """assert [run_function("abstand", arguments)["value"] for arguments in [[[0, 0], [3, 4]], [[1, 2], [4, 6]], [[2, 2], [2, 2]]]] == [5, 5, 0]"""))
  val knnTests: Seq[ProgrammingUnitTestGrader] = List(
    test("knnOne", s"""assert run_function("knn", [$first, [9, 9], 1])["value"] == "B""""),
    test("knnThree", s"""assert run_function("knn", [$first, [9, 9], 3])["value"] == "A""""),
    test("knnThreeLabels", s"""assert run_function("knn", [$second, [5, 5], 3])["value"] == "C""""))

  private lazy val classifier: ProgrammingExercise = {
    val console = Seq(ExercisePreviews.console)
    ProgrammingExercise(ElementId("face-s7-classifier"), ProgrammingStateTextBased.single(Python, startingProgram.trim, Set.empty), ProgrammingEditorConfig.python,
      ProgrammingGraders(abstandTests ++ knnTests), previews = ExercisePreviews.Listed(console, console))
  }

  private val abstandStage = ProgrammingExerciseStage(ElementId("face-s7-abstand-stage"), classifier, key("s7AbstandTask"), abstandTests.map(_.testId))
  private val knnStage = ProgrammingExerciseStage(ElementId("face-s7-knn-stage"), classifier, key("s7KnnTask"), (abstandTests ++ knnTests).map(_.testId))
}
