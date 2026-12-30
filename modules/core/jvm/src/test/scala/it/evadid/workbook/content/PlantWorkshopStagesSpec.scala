package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.elements.structure.{LevelVariants, WorkbookLevel}
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

/** The plant workshop on levels and stages (docs/architecture/workbooks/plant-workshop.md): each code section offers
  * ordering at the entry level and a stage of the one sketch at the advanced level; the stages' unit tests fail the
  * starting sketch and pass a solution, run in Python as Pyodide runs them (here a local CPython).
  */
class PlantWorkshopStagesSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val workbook = CreatePlantworkshopWorkbook().createWorkbook
  private val tasks = workbook.sections.flatMap(_.tasks).collect { case variants: LevelVariants => variants }
  private val stages = workbook.partsInReadingOrder(WorkbookLevel.Advanced).map(_._2.element).collect { case stage: ProgrammingExerciseStage => stage }

  private val solution =
    """const int SENSOR_PIN = A0;
      |const int SENSOR_POWER_PIN = 2;
      |const int PUMP_PIN = 8;
      |int feuchtigkeitsGrenze = 400;
      |
      |void setup() {
      |    Serial.begin(9600);
      |    pinMode(SENSOR_POWER_PIN, OUTPUT);
      |    pinMode(PUMP_PIN, OUTPUT);
      |    digitalWrite(SENSOR_POWER_PIN, LOW);
      |    digitalWrite(PUMP_PIN, LOW);
      |}
      |
      |int messen() {
      |    digitalWrite(SENSOR_POWER_PIN, HIGH);
      |    delay(10);
      |    int messwert = analogRead(SENSOR_PIN);
      |    digitalWrite(SENSOR_POWER_PIN, LOW);
      |    Serial.print("Analoger Wert: ");
      |    Serial.println(messwert);
      |    return messwert;
      |}
      |
      |bool istTrocken(int messwert) {
      |    if (messwert < feuchtigkeitsGrenze) {
      |        Serial.println("Boden ist TROCKEN!");
      |        return true;
      |    }
      |    Serial.println("Boden ist FEUCHT");
      |    return false;
      |}
      |
      |void giessen() {
      |    digitalWrite(PUMP_PIN, HIGH);
      |    delay(2000);
      |    digitalWrite(PUMP_PIN, LOW);
      |}
      |
      |void loop() {
      |    int messwert = messen();
      |    if (istTrocken(messwert)) {
      |        giessen();
      |    }
      |    delay(10000);
      |}""".stripMargin

  test("each of the four code sections is one task: ordering at the entry level, a stage of the one sketch at the advanced level") {
    assertEquals(tasks.size, 4)
    assert(tasks.forall(task => task.variant(WorkbookLevel.Entry).allInteractionsInThisInstance.exists(_.isInstanceOf[ReorderInteraction])))
    assertEquals(stages.size, 4)
    assertEquals(stages.map(_.exercise).distinct.size, 1)
    // Each stage checks the tests of the stages before it as well.
    assert(stages.zip(stages.drop(1)).forall((before, after) => before.checkedTests.toSet.subsetOf(after.checkedTests.toSet)))
  }

  /** Each test's verdict on `state`, by its id. */
  private def verdicts(state: ProgrammingState): Future[Map[String, Verdict]] = Future.traverse(stages.last.exercise.graders.availableGraders.collect {
    case grader: ProgrammingUnitTestGrader => grader
  })(grader => grader.gradeState(state, CPythonRuntime.client).map(grader.testId -> _.verdict)).map(_.toMap)

  test("the starting sketch solves no stage, a solution solves them all") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val start = stages.head.exercise.initProgram
    val solved = ProgrammingState.fromRaw(solution, ArduinoC, Set(KnownDependencies.arduino, KnownDependencies.system))
    for {
      failed <- verdicts(start)
      passed <- verdicts(solved)
    } yield {
      assert(stages.forall(_.checkedTests.exists(failed(_) != Verdict.Correct)), failed.toString)
      assert(passed.values.forall(_ == Verdict.Correct), passed.toString)
    }
  }
}
