package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German, Python}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement, WorkbookId}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.Number
import it.evadid.workbook.content.NativeEditionFactory
import it.evadid.workbook.elements.{ContentView, ProgramSource, WorkbookContent}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.table.{AnswerTableCell, EditableTableCell}
import it.evadid.workbook.session.user.{User, UserId}

/** Martin Jakobs' workbook "Wie „erkennt“ ein Computer Gesichter?" (`20251117ArbeitsheftGesichtserkennung.zip`), word
  * for word in the language map `faceRecognitionWorkbook`. Its nine chapters are sections `s1` … `s9`; every box of the
  * original is a box, a task box titled by its topic with the task sentence as its text. The point figures are graded
  * where their answer is clear; the implementation chapter is one Python program written in two stages. What differs
  * from the original: [face recognition workbook](docs/lookandfeel/workbooks/face-recognition.md).
  */
case class CreateFaceRecognitionWorkbook() extends NativeEditionFactory {
  import CreateFaceRecognitionWorkbook.*

  override protected def group: String = CreateFaceRecognitionWorkbook.group

  override protected def idPrefix: String = "face"

  override val workbookId: WorkbookId = WorkbookId("workbookFaceRecognition")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** The figure `key` under the name `name`, for a figure shown again in a later task. */
  private def figureAs(scope: String, name: String, key: String): WorkbookElement = contentDisplay(eid(scope, name), group + "/" + key)

  /** A task box: a short title over the task's text `name`, after the texts `lead` the original puts before it. */
  private def task(scope: String, name: String, lead: Seq[String], elements: WorkbookElement*): WorkbookElement =
    box(scope, name, s"${name}Title", (lead.map(text(scope, _)) ++ (text(scope, name) +: elements))*)

  /** A task answered in free text. */
  private def written(scope: String, name: String, lead: String*): WorkbookElement =
    task(scope, name, lead, answer(scope, name))

  /** A choice among the colours `colours` of a figure, right where `expected` is given. */
  private def colour(scope: String, name: String, colours: Seq[String], expected: Option[String]): WorkbookElement =
    contentChoice(eid(scope, s"$name-choice"), id(s"${name}Choice"), colours.map(id), expected = expected.map(c => List(colours.indexOf(c))))

  private def choice(options: Seq[String], expected: String): EditableTableCell =
    EditableTableCell.choice(options.map(id), Some(id(expected)))

  override def createWorkbook: Workbook = workbook(group + "/title", List(introduction, society, machines, vectors,
    neighbours, clustering, implementation, realImages, reflection), User("Martin Jakobs", UserId("author-face-recognition-martin-jakobs"), ""))

  private def introduction = {
    val s = "s1"
    section(s, text(s, "s1TitleImage"), text(s, "s1Question"), text(s, "s1Goal"), text(s, "s1Influence"))
  }

  private def society = {
    val s = "s2"
    section(s,
      text(s, "s2Examples"),
      written(s, "s2Everyday"),
      task(s, "s2Problems", Nil,
        table(s, "s2Problems", Some("s2Field"), List("discrimination", "misclassification", "surveillance", "privacy", "manipulation"),
          List("s2Example"))),
      text(s, "s2Controversial"),
      task(s, "s2Cases", Nil,
        info(s, "case1", "s2Case1Title", "s2Case1", StoryLabel), text(s, "s2Case1Question"), answer(s, "s2Case1"),
        info(s, "case2", "s2Case2Title", "s2Case2", StoryLabel), text(s, "s2Case2Security"), answer(s, "s2Case2Security"),
        text(s, "s2Case2Concerns"), answer(s, "s2Case2Concerns")))
  }

  private def machines = {
    val s = "s3"
    section(s,
      text(s, "s3Intro"), text(s, "s3VectorImage"), text(s, "s3GridImage"),
      written(s, "s3Observe"),
      text(s, "s3Compare"), text(s, "s3TwoGrids"), text(s, "s3Points"), text(s, "s3PointsImage"), text(s, "s3PointsMeaning"),
      task(s, "s3Count", Nil, figureAs(s, "count-figure", "s3PointsImage"), answer(s, "s3Count", Some(TextCheck(List(Number(3)))))),
      text(s, "s3NewPoint"),
      task(s, "s3Assign", Nil, text(s, "s3AssignImage"), colour(s, "s3Assign", List("red", "blue", "orange"), Some("orange")),
        answer(s, "s3Assign")),
      text(s, "s3Steps"))
  }

  private def vectors = {
    val s = "s4"
    section(s,
      text(s, "s4Intro"), text(s, "s4Portraits"),
      written(s, "s4Common"),
      written(s, "s4Similar"),
      text(s, "s4Condition"),
      written(s, "s4Failed"))
  }

  private def neighbours = {
    val s = "s5"
    val points = List("point1", "point2", "point3", "point4")
    val votes = List("red", "blue", "tie")
    val assigned = List("red", "blue", "notUnique")
    // Measured on the figures: k = 3 finds blue, red, red; k = 5 blue, red, red, blue, red; k = 2 one of each.
    val voteCells: Seq[Seq[AnswerTableCell]] = List(("red", "red"), ("blue", "blue"), ("red", "red"), ("tie", "notUnique")).map {
      (vote, assignment) => List(EditableTableCell(), choice(votes, vote), choice(assigned, assignment))
    }
    section(s,
      text(s, "s5Intro"),
      task(s, "s5Nearest", Nil, text(s, "s5NearestImage"),
        table(s, "s5Nearest", None, List("nearest", "secondNearest", "thirdNearest"), List("s5Number"),
          List("point3", "point2", "point4").map(expected => List(choice(points, expected))))),
      task(s, "s5Guess", Nil, colour(s, "s5Guess", List("red", "green", "yellow"), Some("red")), answer(s, "s5Guess")),
      text(s, "s5ColoursLead"),
      task(s, "s5Votes", Nil, text(s, "s5VotesK3K1"), text(s, "s5VotesK5"), text(s, "s5VotesK2"),
        table(s, "s5Votes", Some("s5K"), List("k3", "k1", "k5", "k2"), List("s5NeighbourColours", "s5MostFrequent", "s5Assigned"),
          voteCells)),
      written(s, "s5Unique"),
      written(s, "s5Tie"),
      text(s, "s5Outlook"))
  }

  private def clustering = {
    val s = "s6"
    section(s,
      text(s, "s6Intro"),
      infoOf(s, "advanced", "s6AdvancedTitle", HintLabel,
        text(s, "s6KMeans"), text(s, "s6KMeansImage"), text(s, "s6Pseudocode"), text(s, "s6Stop"), answer(s, "s6Stop"),
        text(s, "s6KMeansNote")),
      text(s, "s6Known"),
      written(s, "s6Unknown"),
      task(s, "s6Unequal", Nil, text(s, "s6UnequalImage"), answer(s, "s6Unequal")),
      written(s, "s6Database"))
  }

  private def implementation = {
    val s = "s7"
    section(s,
      text(s, "s7Intro"),
      info(s, "format", "s7FormatTitle", "s7Format"),
      info(s, "distance", "s7DistanceTitle", "s7Distance"),
      box(s, "s7Abstand", "s7AbstandTitle", text(s, "s7AbstandTask"), abstandStage),
      text(s, "s7KnnLead"),
      box(s, "s7Knn", "s7KnnTitle", text(s, "s7KnnTask"), knnStage),
      written(s, "s7Tie"))
  }

  private def realImages = {
    val s = "s8"
    val failures = List("person0", "person1", "person2", "person3", "person5")
    section(s,
      text(s, "s8Image"), text(s, "s8Intro"), text(s, "s8VectorsLead"),
      task(s, "s8Failures", Nil, (failures.map(person => text(s, s"s8${person.capitalize}Image")) :+
        table(s, "s8Failures", Some("s8Picture"), failures, List("s8Cause")))*),
      written(s, "s8More"))
  }

  private def reflection = {
    val s = "s9"
    section(s,
      text(s, "s9Uses"),
      task(s, "s9Order", List("s9OrderLead"), ReorderInteraction.texts(eid(s, "s9Order-reorder"), (1 to 5).map(i => id(s"s9Step$i")), seed = 2)),
      written(s, "s9Causes"),
      written(s, "s9Databases"),
      info(s, "material-a", "s9MaterialATitle", "s9MaterialA", TermLabel),
      info(s, "material-b", "s9MaterialBTitle", "s9MaterialB", TermLabel),
      written(s, "s9Compare"),
      written(s, "s9Judge"),
      text(s, "s9End"))
  }
}

object CreateFaceRecognitionWorkbook {
  val group = "faceRecognitionWorkbook"

  private def key(name: String) = LanguageMapContentId(s"$group/$name")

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
    val console = Seq(DerivedContent(WorkbookContent(InteractionEditorLabel.ProgramExecution("Console")), ContentView.Console(ProgramSource.OwnAnswer)))
    ProgrammingExercise(ElementId("face-s7-classifier"), ProgrammingState.fromRaw(startingProgram, Python), ProgrammingEditorConfig.python,
      ProgrammingGraders(abstandTests ++ knnTests), previews = ExercisePreviews.Listed(console, console))
  }

  private val abstandStage = ProgrammingExerciseStage(ElementId("face-s7-abstand-stage"), classifier, key("s7AbstandTask"), abstandTests.map(_.testId))
  private val knnStage = ProgrammingExerciseStage(ElementId("face-s7-knn-stage"), classifier, key("s7KnnTask"), (abstandTests ++ knnTests).map(_.testId))
}
