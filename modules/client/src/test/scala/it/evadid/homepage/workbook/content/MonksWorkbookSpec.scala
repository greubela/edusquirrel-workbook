package it.evadid.homepage.workbook.content

import it.evadid.workbook.interactions.programming.ProgrammingExercise

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleDrawingGrading, TurtleJsxGraphRenderer}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.workbook.abstractions.grading.GradingImportance.HIDDEN_TEST
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased, ProgrammingStateSnapStructured}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js

class MonksWorkbookSpec extends FunSuite {
  private def shapeGrader(exercise: ProgrammingExercise): it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader =
    exercise.gradingElements.collectFirst {
      case grader: it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader => grader
    }.get

  private given ExecutionContext = ExecutionContext.global
  private lazy val workbook = CreateMonksWorkbook(null).createWorkbook

  /** Language-map keys of the monk workbook in order of first use, read from the element constructors. */
  private def usedKeys(value: Any): List[String] = value match {
    case id: LanguageMapContentId => if id.languageMapId == "monksworkbook" then List(id.entryKey) else Nil
    case values: IterableOnce[?] => values.iterator.toList.flatMap(usedKeys)
    case product: Product => product.productIterator.toList.flatMap(usedKeys)
    case _ => Nil
  }

  /** Keys of a monk language map in file order, lowercased like [[LanguageMapContentId]]. */
  private def mapKeys(language: String): List[String] = {
    val json = js.Dynamic.global.require("fs")
      .readFileSync(s"resources/languageMaps/eva/monksWorkbook/map-$language.json", "utf8").asInstanceOf[String]
    js.Object.keys(js.JSON.parse(json).asInstanceOf[js.Object]).toList.map(_.toLowerCase)
  }

  test("programming exercise IDs, history keys and live format stay fixed") {
    val programming = workbook.allChildrenFullSubtree.collect {
      case task: it.evadid.workbook.abstractions.WorkbookInteractionElement[?]
          if task.defaultValue.isInstanceOf[ProgrammingState] => task
    }
    val ids = Seq("monks-e1", "monks-e3", "monks-e4", "monks-e5", "monks-e6b", "monks-k4")
    assertEquals(programming.map(_.elementId), ids)
    assertEquals(programming.map(_.keyForSerialization), ids.map(_ + "_history"))
    assertEquals(programming.map(_.interactionFormat.name), Seq.fill(ids.size)("TurtleRecreateShapeInteractionFormat"))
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
    * their defaults name (the slideshows' panels). A difference means saved answers no longer reach their exercise;
    * rewrite the file only for a deliberate change with `UPDATE_MONKS_IDS=1 sbt client/testOnly *MonksWorkbookSpec`.
    */
  test("exercise keys and the element IDs answers refer to stay as deployed") {
    val path = "modules/client/src/test/resources/monks-workbook-ids.txt"
    val fs = js.Dynamic.global.require("fs")
    val references = "ElementRef\\([^)]*\\)".r
    val ids = workbook.allInteractionsInThisInstance.flatMap { interaction =>
      val default = InteractionHistoryJson.fromHistory(interaction.interactionFormat, InteractionEntry.defaultHistory(interaction)).serialized
      interaction.keyForSerialization +: references.findAllIn(default).toSeq.map("  " + _)
    }.mkString("", "\n", "\n")
    if js.Dynamic.global.process.env.UPDATE_MONKS_IDS.asInstanceOf[js.UndefOr[String]].contains("1") then fs.writeFileSync(path, ids)
    assertEquals(ids, fs.readFileSync(path, "utf8").asInstanceOf[String])
  }

  test("Monk choices, tables, slideshows and reorder tasks all expose shared graders") {
    import it.evadid.workbook.abstractions.WorkbookInteractionElement
    import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
    import it.evadid.workbook.interactions.table.AnswerTableInteraction
    import it.evadid.workbook.interactions.slideshow.Slideshow
    import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction.ReorderMapIdInteraction
    val exercises = workbook.allChildrenFullSubtree.collect {
      case exercise: WorkbookContentChoiceInteraction => exercise
      case exercise: AnswerTableInteraction => exercise
      case exercise: Slideshow => exercise
      case exercise: ReorderMapIdInteraction => exercise
    }
    assert(exercises.nonEmpty)
    exercises.foreach(exercise => assert(exercise.gradingElements.nonEmpty, exercise.elementId))
  }
  test("the assignment tasks are graded matchings and the survey is an ungraded scale with opt-in consent") {
    import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
    import it.evadid.workbook.interactions.matching.{LikertScaleInteraction, MatchingInteraction}
    val elements = workbook.allChildrenFullSubtree
    val matchings = elements.collect { case matching: MatchingInteraction => matching }
    assertEquals(matchings.map(_.elementId).toSet, Set("monks-a4-match", "monks-c1-match"))
    matchings.foreach { matching =>
      assertEquals(matching.expected.map(_.size), Some(matching.left.size), matching.elementId)
      assertEquals(matching.gradingElements.size, 1, matching.elementId)
    }
    val survey = elements.collect { case scale: LikertScaleInteraction => scale }
    assertEquals(survey.map(scale => (scale.elementId, scale.statements.size, scale.scale.size)), Seq(("monks-survey", 11, 5), ("monks-survey-flowchart", 1, 5)))
    survey.foreach(scale => assert(scale.gradingElements.isEmpty, scale.elementId))
    val consent = elements.collect { case box: LabeledCheckboxInteraction if box.elementId == "monks-survey-consent" => box }
    assertEquals(consent.map(_.defaultValue), Seq(false))
  }

  test("the workbook ends with the submission form") {
    import it.evadid.workbook.elements.display.WorkbookSubmissionElement
    assertEquals(workbook.allChildrenFullSubtree.collect { case form: WorkbookSubmissionElement => form.elementId }, Seq("monks-submission"))
    assertEquals(workbook.sections.last.groupElements.last.childrenOfThisElement.last, WorkbookSubmissionElement("monks-submission"))
  }

  private val editorIds = List("e1", "e3", "e4", "e5", "e6b", "k4")
  /** `code` as the drawing tasks read it, with their libraries. */
  private def read(code: String): ProgrammingStateTextBased =
    ProgrammingStateTextBased.fromRaw(code, Java, ProgrammingExercise.defaultDependencies)
  /** The run of `code` through the one Java pipeline: its structured state's BeExpression. */
  private def checked(code: String): it.evadid.vm.simulation.ProgramExecution = read(code).toBeExpression.programExecution

  test("all drawing tasks retain the workbook's Snap, Python and Java editor choices") {
    val tasks = workbook.allChildrenFullSubtree.collect {
      case task: ProgrammingExercise => task
    }
    assertEquals(tasks.map(_.elementId).toList, editorIds.map("monks-" + _))
    tasks.foreach { task =>
      assertEquals(task.editorConfig.allowedLanguages, Seq(SnapLanguage, Python, Java), task.elementId)
      assert(shapeGrader(task).desiredResult.renderLines.nonEmpty, task.elementId)
      assert(task.initProgram.isInstanceOf[ProgrammingStateTextBased], task.elementId)
    }
  }

  test("the snowflake adds public method checks and a private drawing at a different depth") {
    import ProgrammingUnitTestGrader.DrawingTest
    val tasks = workbook.allChildrenFullSubtree.collect { case task: ProgrammingExercise => task }
    val snowflake = tasks.find(_.elementId == "monks-k4").get
    val checks = snowflake.gradingElements.collect { case test: ProgrammingUnitTestGrader => test }
    val (hidden, visible) = checks.partition(_.importance == HIDDEN_TEST)
    assertEquals(shapeGrader(snowflake).comparisonPolicy, TurtleDrawingPolicy.Coverage)
    assertEquals(visible.map(_.testId).toList, List("monks-k4-base", "monks-k4-curve", "monks-k4-startup", "monks-k4-recursion"))
    assert(visible.forall(_.publicDescription.nonEmpty))
    assertEquals(visible.flatMap(_.drawingTest).collect { case DrawingTest.Matches(target, false) => target.renderLines.size }.toList, List(1, 4))
    assert(visible.flatMap(_.drawingTest).contains(DrawingTest.DrawnBy("koch")))
    assertEquals(hidden.flatMap(_.drawingTest).collect { case DrawingTest.Matches(target, true) => target.renderLines.size }.toList, List(256))
    assert(hidden.forall(_.publicDescription.isEmpty))
    assert(tasks.filterNot(_ == snowflake).forall(task => !task.gradingElements.exists(_.isInstanceOf[ProgrammingUnitTestGrader]) && shapeGrader(task).comparisonPolicy == TurtleDrawingPolicy.Strokes))
  }

  test("the snowflake starts with a koch method drawing one straight line, called by main with 270 and depth 3") {
    val code = CreateMonksWorkbook.EditorCode("k4")
    assert(code.contains("koch(270, 3);") && code.contains("Turtle.forward(laenge);"), code)
    assertEquals(read(code).toBeExpression.turtleCommandExecutionInfo.completedCommands.size, 1)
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
      assert(source.toBeExpression.programExecution.completed, id)
      val snap = ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.getOrElse(fail("No Snap form for " + id))
      assert(snap.isInstanceOf[ProgrammingStateSnapStructured])
      // Parsing the exported blocks must also work; producing XML alone is insufficient.
      snap.toBeExpression
      val fromPython = python(source)
      Seq(Java, SnapLanguage).foreach { target =>
        val result = ProgrammingStateConverter.convertToLanguage(fromPython, target)
        assert(!result.losesFunctionality, s"$id Python -> $target: ${result.messages}")
        result.toOption.getOrElse(fail(s"No $target form for $id: ${result.messages}")).toBeExpression
      }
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
      case (lead: ContentDisplay, task) => assertEquals(task.instructionText, Some(lead.content), task.elementId)
      case (other, task) => fail(s"${task.elementId} follows ${other.elementId} instead of a lead text")
    }
  }

  test("the stairs without the way back miss the target until the turtle returns") {
    def drawing(code: String) = checked(code).moduleCommands(it.evadid.vm.modules.BeModules.Turtle).toSeq
    val code = CreateMonksWorkbook.EditorCode("e6b")
    val expected = CreateMonksWorkbook.editorTarget("e6b").toTurtleProgram
    assertNotEquals(drawing(code), expected)
    assertEquals(drawing(code.replace("zeichneTreppe(n - 1);", "zeichneTreppe(n - 1);\n        runter();")), expected)
  }

  test("a solved recursive pyramid draws the same target after switching through Snap") {
    val body = """if (n == 0) { return; }
                 |stein(n * 20);
                 |hoch();
                 |springe(10);
                 |zeichnePyramide(n - 1);
                 |springe(-10);
                 |runter();""".stripMargin
    val source = read(CreateMonksWorkbook.EditorCode("e5").replace("// TODO", body))
    val execution = checked(source.toString)
    assertEquals(execution.status, it.evadid.vm.simulation.turtle.TurtleExecutionStatus.Completed)
    val expected = CreateMonksWorkbook.editorTarget("e5").toTurtleProgram
    assertEquals(execution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle).toSeq, expected)
    val snap = ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.getOrElse(fail("No Snap form for the pyramid"))
    val fromSnap = snap.toBeExpression.turtleCommandExecutionInfo.completedCommands
    assertEquals(fromSnap.toSeq, expected)
    assert(fromSnap.contains(TurtleCommand.PenUp))
    assert(fromSnap.contains(TurtleCommand.PenDown))
    val viaPython = python(source)
    assertEquals(viaPython.toBeExpression.turtleCommandExecutionInfo.completedCommands.toSeq, expected, "Python draws the pyramid")
    Seq(Java, SnapLanguage).foreach { target =>
      val back = ProgrammingStateConverter.convertToLanguage(viaPython, target).toOption.getOrElse(fail(s"No $target form of the Python pyramid"))
      assertEquals(back.toBeExpression.turtleCommandExecutionInfo.completedCommands.toSeq, expected, s"Python -> $target")
    }
  }

  private val kochBody = """if (tiefe == 0) {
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

  private val snowflakeMain = """koch(270, 2);
                                |Turtle.turnRight(120);
                                |koch(270, 2);
                                |Turtle.turnRight(120);
                                |koch(270, 2);
                                |Turtle.turnRight(120);""".stripMargin

  /** The snowflake's starting code with `curve` as the body of `koch` and `main` as the body of `main`. */
  private def snowflake(curve: String, main: String): String =
    CreateMonksWorkbook.EditorCode("k4").replace("Turtle.forward(laenge);", curve).replace("koch(270, 3);", main)

  test("the snowflake preview colors complete, subdivided and incomplete Java drawings") {
    val target = CreateMonksWorkbook.editorTarget("k4")
    def preview(curve: String) = {
      val source = snowflake(curve, snowflakeMain)
      val analysis = ProgramAnalysis.of(read(source))
      val commands = analysis.completedCommands.fold(fail(_), identity)
      TurtleDrawingGrading.assess(commands, target, TurtleDrawingPolicy.Coverage)
    }
    val split = kochBody.replace("Turtle.forward(laenge);", "Turtle.forward(laenge / 2); Turtle.forward(laenge / 2);")
    for (curve <- List(kochBody, split)) {
      val result = preview(curve)
      assert(result.matches)
      assertEquals(result.scene.lines.map(_.result).distinct, List(TurtleJsxGraphRenderer.LineResult.Correct))
    }
    val wrong = preview(kochBody.replace("Turtle.turnLeft(60);", "Turtle.turnLeft(45);"))
    assert(!wrong.matches)
    assert(wrong.scene.lines.exists(_.result == TurtleJsxGraphRenderer.LineResult.Missing))
  }

  List("k4").foreach { id =>
    test(s"$id solved with the sample Koch method draws the target, also after switching through Snap") {
      val code = snowflake(kochBody, snowflakeMain)
      val execution = checked(code)
      assertEquals(execution.status, it.evadid.vm.simulation.turtle.TurtleExecutionStatus.Completed)
      val expected = CreateMonksWorkbook.editorTarget(id).toTurtleProgram
      assertEquals(execution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle).toSeq, expected)
      val snap = ProgrammingStateConverter.convertToLanguage(read(code), SnapLanguage).toOption
        .getOrElse(fail("No Snap form for the Koch curve"))
      assertEquals(snap.toBeExpression.turtleCommandExecutionInfo.completedCommands.toSeq, expected)
      val viaPython = python(read(code))
      assertEquals(viaPython.toBeExpression.turtleCommandExecutionInfo.completedCommands.toSeq, expected, "Python draws the Koch curve")
      Seq(Java, SnapLanguage).foreach { target =>
        val back = ProgrammingStateConverter.convertToLanguage(viaPython, target).toOption.getOrElse(fail(s"No $target form of the Python Koch curve"))
        assertEquals(back.toBeExpression.turtleCommandExecutionInfo.completedCommands.toSeq, expected, s"Python -> $target")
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
    case task: ProgrammingExercise if task.elementId == s"monks-$id" => task
  }.get

  /** Requests every grader of a drawing task for the Java `source`, as the check button does, except the unit tests:
    * they run Python in the worker, which the browser check `monks-workbook-solution` covers for the snowflake.
    */
  private def grade(id: String, source: String) =
    Future.traverse(drawingTask(id).gradingElements.filterNot(_.isInstanceOf[ProgrammingUnitTestGrader]))(
      _.gradeStateSafe(ProgrammingStateTextBased.fromRaw(source, Java, drawingTask(id).defaultValue.availableDependencies), true, UpdateImportance.MAJOR,
        ExecutionContextInformation.default))

  test("independently authored solutions of every drawing task pass all of its drawing graders") {
    Future.traverse(editorIds)(id => grade(id, Solutions.byTask(id)).map(id -> _)).map(_.foreach { (id, results) =>
      assert(results.nonEmpty, id)
      results.foreach(result => assert(result.gradingStatus.isCorrect, clues(id, result.grader, result.gradingStatus)))
    })
  }
}
