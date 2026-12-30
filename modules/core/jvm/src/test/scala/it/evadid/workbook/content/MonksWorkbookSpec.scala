package it.evadid.workbook.content

import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.ProgrammingExercise

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.abstractions.grading.GradingImportance.HIDDEN_TEST
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleDrawingPolicy}
import it.evadid.vm.state.{ProgramFixtures, ProgrammingState, ProgrammingStateTextBased, ProgrammingStateSnapStructured}
import it.evadid.core.util.io.{JsonText, Snapshots, TestFiles}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}
import it.evadid.vm.modules.BeModules
import java.time.Instant
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramValue}
import it.evadid.vm.execution.ProgramExecution
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader

class MonksWorkbookSpec extends FunSuite {
  private def shapeGrader(exercise: ProgrammingExercise): RecreateShapeGrader =
    exercise.gradingElements.collectFirst {
      case grader: RecreateShapeGrader => grader
    }.get

  private given ExecutionContext = ExecutionContext.global

  private lazy val workbook = CreateMonksWorkbook().createWorkbook

  /** Language-map keys of the monk workbook in order of first use, read from the element constructors. */
  private def usedKeys(value: Any): List[String] = value match {
    case id: LanguageMapContentId => if id.languageMapId == "monksworkbook" then List(id.entryKey) else Nil
    case values: IterableOnce[?] => values.iterator.toList.flatMap(usedKeys)
    case product: Product => product.productIterator.toList.flatMap(usedKeys)
    case _ => Nil
  }

  /** Keys of a monk language map in file order, lowercased like [[LanguageMapContentId]]. */
  private def mapKeys(language: String): List[String] = {
    ujson.read(TestFiles.read(s"resources/languageMaps/eva/monksWorkbook/map-$language.json")).obj.keys.toList.map(_.toLowerCase)
  }

  test("programming exercise IDs, history keys and live format stay fixed") {
    val programming = workbook.allChildrenFullSubtree.collect {
      case task: WorkbookInteractionElement[?]
        if task.defaultValue.isInstanceOf[ProgrammingState] => task
    }
    val ids = Seq("monks-e1", "monks-e3", "monks-e4", "monks-e5", "monks-e6b", "monks-k4").map(ElementId(_))
    assertEquals(programming.map(_.elementId), ids)
    assertEquals(programming.map(_.keyForSerialization), ids.map(_.text + "_history"))
    assertEquals(programming.map(_.interactionFormat.persistedName), Seq.fill(ids.size)("ProgrammingExerciseFormat"))
  }

  test("each language map holds exactly the keys the workbook uses, in order of first use") {
    val used = usedKeys(workbook).distinct
    val universal = mapKeys("universal")
    // File paths are language independent; every other key is translated.
    assertEquals(universal, used.filter(universal.contains), "universal map")
    val translated = used.filterNot(universal.contains)
    List("de", "en", "dk").foreach { language =>
      val keys = mapKeys(language)
      assertEquals(keys.diff(used), Nil, s"$language: unused keys")
      assertEquals(translated.diff(keys), Nil, s"$language: missing keys")
      assertEquals(keys, translated, s"$language: key order")
    }
  }

  /** The Monks workbook has real answers behind it: they are stored under its exercises' keys and refer to the elements
    * their defaults and graders name (the slideshows' panels). A difference means saved answers no longer reach their exercise;
    * rewrite the file only for a deliberate change with `UPDATE_PERSISTED_SNAPSHOTS=1 sbt "coreJVM/testOnly *MonksWorkbookSpec"`.
    */
  test("exercise keys and the element IDs answers refer to stay as deployed") {
    val references = "ElementRef\\([^)]*\\)".r
    val ids = workbook.allInteractionsInThisInstance.flatMap { interaction =>
      val default = InteractionHistoryJson.fromHistory(interaction.interactionFormat, InteractionEntry.defaultHistory(interaction)).serialized
      // A slideshow's answer names the slide it shows; its grader names all slides an answer may show.
      val graders = interaction.gradingElements.map(grader => JsonText.write(
        grader.asInstanceOf[WorkbookInteractionGrader[Any, Any]])).mkString
      interaction.keyForSerialization +: (references.findAllIn(default) ++ references.findAllIn(graders)).toSeq.distinct.map("  " + _)
    }.mkString("", "\n", "\n")
    assert(Snapshots.matches("modules/core/shared/src/test/resources/monks-workbook-ids.txt", ids), ids)
  }

  test("Monk choices, tables, slideshows and reorder tasks all expose shared graders") {
    import it.evadid.workbook.abstractions.WorkbookInteractionElement
    import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
    import it.evadid.workbook.interactions.table.AnswerTableInteraction
    import it.evadid.workbook.interactions.slideshow.Slideshow
    import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
    val exercises = workbook.allChildrenFullSubtree.collect {
      case exercise: WorkbookContentChoiceInteraction => exercise
      case exercise: AnswerTableInteraction => exercise
      case exercise: Slideshow => exercise
      case exercise: ReorderInteraction => exercise
    }
    assert(exercises.nonEmpty)
    exercises.foreach(exercise => assert(exercise.gradingElements.nonEmpty, exercise.elementId))
  }
  test("the assignment tasks are graded matchings and the survey is an ungraded scale with opt-in consent") {
    import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
    import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentLayout}
    val elements = workbook.allChildrenFullSubtree
    val matchings = elements.collect { case matching: AssignmentInteraction if matching.layout == AssignmentLayout.Lines => matching }
    assertEquals(matchings.map(_.elementId).toSet, Set(ElementId("monks-a4-match"), ElementId("monks-c1-match")))
    matchings.foreach { matching =>
      assertEquals(matching.expected.map(_.size), Some(matching.items.size), matching.elementId)
      assertEquals(matching.gradingElements.size, 1, matching.elementId)
    }
    val survey = elements.collect { case scale: AssignmentInteraction if scale.layout == AssignmentLayout.Scale => scale }
    assertEquals(survey.map(scale => (scale.elementId, scale.items.size, scale.categories.size)), Seq((ElementId("monks-survey"), 11, 5), (ElementId("monks-survey-flowchart"), 1, 5)))
    survey.foreach(scale => assert(scale.gradingElements.isEmpty, scale.elementId))
    val consent = elements.collect { case box: LabeledCheckboxInteraction if box.elementId == ElementId("monks-survey-consent") => box }
    assertEquals(consent.map(_.defaultValue), Seq(false))
  }

  test("the workbook ends with the submission form") {
    import it.evadid.workbook.elements.display.WorkbookSubmissionElement
    assertEquals(workbook.allChildrenFullSubtree.collect { case form: WorkbookSubmissionElement => form.elementId }, Seq(ElementId("monks-submission")))
    assertEquals(workbook.sections.last.groupElements.last.childrenOfThisElement.last, WorkbookSubmissionElement(ElementId("monks-submission")))
  }

  private val editorIds = List("e1", "e3", "e4", "e5", "e6b", "k4")

  /** `code` as the drawing tasks read it, with their libraries. */
  private def read(code: String): ProgrammingStateTextBased =
    ProgrammingStateTextBased.fromRaw(code, Java, ProgrammingExercise.defaultDependencies)

  /** The run of `code` through the one Java pipeline: its structured state's BeExpression. */
  private def checked(code: String): ProgramExecution = read(code).toBeExpression.startupRun

  test("all drawing tasks retain the workbook's Snap, Python and Java editor choices") {
    val tasks = workbook.allChildrenFullSubtree.collect {
      case task: ProgrammingExercise => task
    }
    assertEquals(tasks.map(_.elementId).toList, editorIds.map(id => ElementId("monks-" + id)))
    tasks.foreach { task =>
      assertEquals(task.editorConfig.allowedLanguages, Seq(SnapLanguage, Python, Java), task.elementId)
      assert(shapeGrader(task).target match { case ShapeTarget.Drawing(graphic) => graphic.renderLines.nonEmpty; case _ => false }, task.elementId)
      assert(task.initProgram.isInstanceOf[ProgrammingStateTextBased], task.elementId)
    }
  }

  test("the snowflake adds public curve and call checks and private ones at a different depth") {
    import ProgrammingUnitTestGrader.DrawingTest
    val tasks = workbook.allChildrenFullSubtree.collect { case task: ProgrammingExercise => task }
    val snowflake = tasks.find(_.elementId == ElementId("monks-k4")).get
    val checks = snowflake.gradingElements.collect { case test: ProgrammingUnitTestGrader => test }
    val (hidden, visible) = checks.partition(_.importance == HIDDEN_TEST)
    assertEquals(shapeGrader(snowflake).comparisonPolicy, TurtleDrawingPolicy.Coverage)
    // The single curves are shape tests of a call, each against its curve; the last one is private.
    val curves = snowflake.shapeGraders.drop(1)
    assertEquals(curves.map(_.testId).toList, List("monks-k4-base", "monks-k4-curve", "monks-k4-transfer"))
    assertEquals(curves.map(_.entry).toList, List(ProgramEntry.call("koch", ProgramValue.Number(90), ProgramValue.Integer(0)),
      ProgramEntry.call("koch", ProgramValue.Number(135), ProgramValue.Integer(1)),
      ProgramEntry.call("koch", ProgramValue.Number(137.5), ProgramValue.Integer(4))))
    assertEquals(curves.collect { case RecreateShapeGrader(ShapeTarget.Drawing(target), _, _, _, _, _, _) => target.renderLines.size }.toList, List(1, 4, 256))
    assertEquals(curves.map(_.importance == HIDDEN_TEST).toList, List(false, false, true))
    assertEquals(curves.map(_.publicDescription.nonEmpty).toList, List(true, true, false))
    // Recursion is a call test: the calls of koch from one call, counted, and the first ones as expected.
    assertEquals(visible.map(_.testId).toList, List("monks-k4-startup", "monks-k4-recursion"))
    assert(visible.forall(_.publicDescription.nonEmpty))
    assert(visible.flatMap(_.drawingTest).contains(DrawingTest.DrawnBy("koch")))
    assertEquals(hidden.map(_.testId).toList, List("monks-k4-transfer-calls"))
    assertEquals(checks.map(_.entry).collect { case call: ProgramEntry.Call => call.written.getOrElse("") }.toList,
      List("koch(135.0, 3)", "koch(162.0, 4)"))
    assert(hidden.forall(_.publicDescription.isEmpty))
    assert(tasks.filterNot(_ == snowflake).forall(task => !task.gradingElements.exists(_.isInstanceOf[ProgrammingUnitTestGrader]) && shapeGrader(task).comparisonPolicy == TurtleDrawingPolicy.Strokes))
  }

  test("the snowflake starts with a koch method drawing one straight line, called by main with 270 and depth 3") {
    val code = CreateMonksWorkbook.EditorCode("k4")
    assert(code.contains("koch(270, 3);") && code.contains("Turtle.forward(laenge);"), code)
    assertEquals(read(code).toBeExpression.startupTurtleRun.completedCommands.size, 1)
  }

  /** Functions of Python's standard turtle module that the shared turtle commands print. */
  private val standardPythonTurtle = Set("forward", "backward", "left", "right", "penup", "pendown", "setheading", "goto",
    "setx", "sety", "dot", "pensize", "speed", "home", "reset", "clear", "circle", "color", "showturtle", "hideturtle", "towards")

  private def python(source: ProgrammingState): ProgrammingState = {
    // Java's int parameters widen to shared numbers with a warning, as in the switch to Snap.
    val result = ProgrammingStateConverter.convertToLanguage(source, Python)
    val python = result.toOption.getOrElse(fail(s"No Python form: ${result.messages}"))
    val called = "turtle\\.(\\w+)\\(".r.findAllMatchIn(python.toString).map(_.group(1)).toSet
    assert(called.subsetOf(standardPythonTurtle), s"not in Python's turtle module: ${called -- standardPythonTurtle}\n$python")
    python
  }

  editorIds.foreach { id =>
    test(s"$id starting code runs, converts to Snap and to standard Python, and the Python back to Java and Snap") {
      val code = CreateMonksWorkbook.EditorCode(id)
      val source = read(code)
      assert(source.toBeExpression.startupRun.completed, id)
      val snap = ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.getOrElse(fail("No Snap form for " + id))
      assert(snap.isInstanceOf[ProgrammingStateSnapStructured])
      // Parsing the exported blocks must also work; producing XML alone is insufficient.
      snap.toBeExpression
      val fromPython = python(source)
      Seq(Java, SnapLanguage).foreach(target => ProgramFixtures.converted(fromPython, target).toBeExpression)
    }
  }

  test("each editor shows the lead text that precedes it in the workbook as its instruction") {
    import it.evadid.workbook.elements.display.ContentDisplay
    import it.evadid.workbook.elements.structure.ExerciseContainer
    val pairs = workbook.allChildrenFullSubtree.collect { case container: ExerciseContainer => container.containerContent }
      .flatMap(content => content.zip(content.drop(1)))
      .collect { case (lead, task: ProgrammingExercise) => (lead, task) }
    assertEquals(pairs.map(_._2.elementId).toSet, editorIds.map("monks-" + _).toSet)
    pairs.foreach {
      case (lead: ContentDisplay, task) => assertEquals(task.instructionText.map(WorkbookContent(_)), Some(lead.content), task.elementId)
      case (other, task) => fail(s"${task.elementId} follows ${other.elementId} instead of a lead text")
    }
  }

  test("the stairs without the way back miss the target until the turtle returns") {
    def drawing(code: String) = checked(code).moduleCommands(BeModules.Turtle).toSeq

    val code = CreateMonksWorkbook.EditorCode("e6b")
    val expected = CreateMonksWorkbook.editorTarget("e6b").toTurtleProgram
    assertNotEquals(drawing(code), expected)
    assertEquals(drawing(code.replace("zeichneTreppe(n - 1);", "zeichneTreppe(n - 1);\n        runter();")), expected)
  }

  test("a solved recursive pyramid draws the same target after switching through Snap") {
    val body =
      """if (n == 0) { return; }
        |stein(n * 20);
        |hoch();
        |springe(10);
        |zeichnePyramide(n - 1);
        |springe(-10);
        |runter();""".stripMargin
    val source = read(CreateMonksWorkbook.EditorCode("e5").replace("// TODO", body))
    val execution = checked(source.toString)
    assertEquals(execution.status, ExecutionOutcome.Completed)
    val expected = CreateMonksWorkbook.editorTarget("e5").toTurtleProgram
    assertEquals(execution.moduleCommands(BeModules.Turtle).toSeq, expected)
    val snap = ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.getOrElse(fail("No Snap form for the pyramid"))
    val fromSnap = snap.toBeExpression.startupTurtleRun.completedCommands
    assertEquals(fromSnap.toSeq, expected)
    assert(fromSnap.contains(TurtleCommand.PenUp))
    assert(fromSnap.contains(TurtleCommand.PenDown))
    val viaPython = python(source)
    assertEquals(viaPython.toBeExpression.startupTurtleRun.completedCommands.toSeq, expected, "Python draws the pyramid")
    Seq(Java, SnapLanguage).foreach { target =>
      val back = ProgrammingStateConverter.convertToLanguage(viaPython, target).toOption.getOrElse(fail(s"No $target form of the Python pyramid"))
      assertEquals(back.toBeExpression.startupTurtleRun.completedCommands.toSeq, expected, s"Python -> $target")
    }
  }

  private val kochBody =
    """if (tiefe == 0) {
      |    Turtle.forward(laenge);
      |    return;
      |}
      |koch(laenge / 3, tiefe - 1);
      |Turtle.turnLeft(60);
      |koch(laenge / 3, tiefe - 1);
      |Turtle.turnRight(120);
      |koch(laenge / 3, tiefe - 1);
      |Turtle.turnLeft(60);
      |koch(laenge / 3, tiefe - 1);""".stripMargin

  private val snowflakeMain =
    """koch(270, 2);
      |Turtle.turnRight(120);
      |koch(270, 2);
      |Turtle.turnRight(120);
      |koch(270, 2);
      |Turtle.turnRight(120);""".stripMargin

  /** The snowflake's starting code with `curve` as the body of `koch` and `main` as the body of `main`. */
  private def snowflake(curve: String, main: String): String =
    CreateMonksWorkbook.EditorCode("k4").replace("Turtle.forward(laenge);", curve).replace("koch(270, 3);", main)

  List("k4").foreach { id =>
    test(s"$id solved with the sample Koch method draws the target, also after switching through Snap") {
      val code = snowflake(kochBody, snowflakeMain)
      val execution = checked(code)
      assertEquals(execution.status, ExecutionOutcome.Completed)
      val expected = CreateMonksWorkbook.editorTarget(id).toTurtleProgram
      assertEquals(execution.moduleCommands(BeModules.Turtle).toSeq, expected)
      val snap = ProgrammingStateConverter.convertToLanguage(read(code), SnapLanguage).toOption
        .getOrElse(fail("No Snap form for the Koch curve"))
      assertEquals(snap.toBeExpression.startupTurtleRun.completedCommands.toSeq, expected)
      val viaPython = python(read(code))
      assertEquals(viaPython.toBeExpression.startupTurtleRun.completedCommands.toSeq, expected, "Python draws the Koch curve")
      Seq(Java, SnapLanguage).foreach { target =>
        val back = ProgrammingStateConverter.convertToLanguage(viaPython, target).toOption.getOrElse(fail(s"No $target form of the Python Koch curve"))
        assertEquals(back.toBeExpression.startupTurtleRun.completedCommands.toSeq, expected, s"Python -> $target")
      }
    }
  }

  /** Independently authored sample solutions, written as complete classes. */
  private object Solutions {
    private val helpers =
      """  static void stein(double breite) {
        |    Turtle.forward(breite); Turtle.turnLeft(90); Turtle.forward(20); Turtle.turnLeft(90);
        |    Turtle.forward(breite); Turtle.turnLeft(90); Turtle.forward(20); Turtle.turnLeft(90);
        |  }
        |  static void hoch() { Turtle.penUp(); Turtle.turnLeft(90); Turtle.forward(20); Turtle.turnRight(90); Turtle.penDown(); }
        |  static void runter() { Turtle.penUp(); Turtle.turnRight(90); Turtle.forward(20); Turtle.turnLeft(90); Turtle.penDown(); }
        |  static void springe(double weite) { Turtle.penUp(); Turtle.forward(weite); Turtle.penDown(); }
        |""".stripMargin
    val koch =
      """  static void koch(double laenge, int tiefe) {
        |    if (tiefe == 0) { Turtle.forward(laenge); return; }
        |    koch(laenge / 3, tiefe - 1); Turtle.turnLeft(60);
        |    koch(laenge / 3, tiefe - 1); Turtle.turnRight(120);
        |    koch(laenge / 3, tiefe - 1); Turtle.turnLeft(60);
        |    koch(laenge / 3, tiefe - 1);
        |  }
        |""".stripMargin

    def program(body: String, main: String): String =
      s"public class Zeichnung {\n$body\n  public static void main(String[] args) {\n    $main\n  }\n}\n"

    val byTask: Map[String, String] = Map(
      "e1" -> program("", "Turtle.forward(60); Turtle.turnLeft(90); Turtle.forward(20); Turtle.turnLeft(90); " +
        "Turtle.forward(60); Turtle.turnLeft(90); Turtle.forward(20);"),
      "e3" -> program(
        """  static void vieleck(int ecken, double laenge) {
          |    for (int i = 0; i < ecken; i++) { Turtle.forward(laenge); Turtle.turnLeft(360.0 / ecken); }
          |  }
          |  static void springe(double weite) { Turtle.penUp(); Turtle.forward(weite); Turtle.penDown(); }
          |""".stripMargin, "vieleck(4, 60); springe(100); vieleck(6, 40);"),
      "e4" -> program(helpers + "  static void zeichneTurm(int n) {\n    if (n == 0) { return; }\n    stein(40); hoch(); zeichneTurm(n - 1);\n  }\n",
        "zeichneTurm(5);"),
      "e5" -> program(helpers + "  static void zeichnePyramide(int n) {\n    if (n == 0) { return; }\n" +
        "    stein(n * 20); hoch(); springe(10); zeichnePyramide(n - 1); springe(-10); runter();\n  }\n",
        "zeichnePyramide(4); springe(100); zeichnePyramide(3);"),
      "e6b" -> program(helpers + "  static void zeichneTreppe(int n) {\n    if (n == 0) { return; }\n" +
        "    stein(n * 20); hoch(); zeichneTreppe(n - 1); runter();\n  }\n",
        "zeichneTreppe(4); springe(120); zeichneTreppe(3);"),
      "k4" -> program(koch, "for (int i = 0; i < 3; i++) { koch(270, 2); Turtle.turnRight(120); }"))
  }

  private def drawingTask(id: String) = workbook.allChildrenFullSubtree.collectFirst {
    case task: ProgrammingExercise if task.elementId == ElementId(s"monks-$id") => task
  }.get

  /** The checks the Monks grading scheme adds for drawing task `id`. */
  private def reviewChecks(id: String): Seq[ProgrammingUnitTestGrader] =
    MonksReviewScheme.scheme.regrade.get(ElementId(s"monks-$id")).toSeq.flatMap(_.checks).collect { case check: ProgrammingUnitTestGrader => check }

  /** Requests every grader of a drawing task for the Java `source`, as the check button does, and the grading scheme's
    * checks; unit tests run on CPython.
    */
  private def grade(id: String, source: String) = {
    val state = ProgrammingStateTextBased.fromRaw(source, Java, drawingTask(id).defaultValue.availableDependencies)
    val context = TestExecutionContext(CPythonRuntime.client)
    Future.traverse(drawingTask(id).gradingElements ++ reviewChecks(id))(_.resultFor(state, context))
  }

  test("independently authored solutions of every drawing task pass all of its graders and the grading scheme's checks") {
    assume(CPythonRuntime.available, "needs CPython")
    Future.traverse(editorIds)(id => grade(id, Solutions.byTask(id)).map(id -> _)).map(_.foreach { (id, results) =>
      assert(results.nonEmpty, id)
      results.foreach(result => assert(result.isCorrect, clues(id, result.grader, result.state)))
    })
  }

  test("the grading scheme counts an editor task green by its drawing alone; its checks decide only whether it is solved as asked") {
    import it.evadid.workbook.session.user.User
    import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
    import it.evadid.workbook.history.{InteractionHistory, InteractionState}
    import it.evadid.workbook.review.{ReviewFacts, ReviewedSubmission, Submission}
    import it.evadid.workbook.session.SessionData
    import it.evadid.workbook.sync.SyncContext
    assume(CPythonRuntime.available, "needs CPython")
    val recursive = "    if (n == 0) { return; }\n    stein(40); hoch(); zeichneTurm(n - 1);\n"
    assert(Solutions.byTask("e4").contains(recursive))
    // The tower drawn by a loop: the same drawing, not solved as asked.
    val answers = Solutions.byTask.updated("e4", Solutions.byTask("e4").replace(recursive, "    for (int i = 0; i < n; i++) { stein(40); hoch(); }\n"))
    val monks = CreateMonksWorkbook()
    val user = User("Alex Muster", UserId("alex"), "alex@example.invalid")
    val time = Instant.parse("2026-12-01T10:00:00Z")
    val histories = MonksReviewScheme.editorTasks.map { id =>
      val task = drawingTask(id.text.stripPrefix("monks-"))
      val answer = ProgrammingStateTextBased.fromRaw(answers(id.text.stripPrefix("monks-")), Java, task.defaultValue.availableDependencies)
      val history = InteractionHistory.empty(ProgrammingExerciseFormat).addState(InteractionState(answer, UpdateImportance.MAJOR, time))
      SyncContext(Application.Edusquirrel, Some(monks.workbookId), user.id, task.keyForSerialization) -> InteractionHistoryJson.fromHistory(ProgrammingExerciseFormat, history)
    }.toMap
    val submission = Submission("alex.eva", SessionData(time, histories, user, None, monks.createEverything))
    val scheme = MonksReviewScheme.scheme
    Future.traverse(MonksReviewScheme.editorTasks)(id =>
      submission.interaction(id).get.regrade(scheme.regrade(id), TestExecutionContext(CPythonRuntime.client)).map(id -> _)
    ).map { regraded =>
      val decided = ReviewedSubmission(ReviewFacts(submission, regraded.toMap), scheme).automatic
      assertEquals(Seq("editorMost", "editorAll", "editorJump", "editorTower", "editorPyramid", "editorStairs").map(decided),
        Seq(Some(true), Some(true), Some(true), None, Some(true), Some(true)))
    }
  }
}
