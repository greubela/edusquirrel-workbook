package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.elements.display.ColumnPanel
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{GoalLabel, HintLabel, SafetyLabel, TaskLabel}
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.elements.structure.{LevelConfig, LevelVariants, WorkbookLevel}
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection, ExerciseGroup}
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.CollapsibleInstructionElement

case class CreatePlantworkshopWorkbook() extends WorkbookFactory {

  override val workbookId: WorkbookId = WorkbookId("PlantWorkshop") // todo: Lang map should automatically prefix this

  /** Beginners order a section's lines, advanced learners write its function of the shared sketch ([workbook levels](docs/architecture/workbook-levels.md)). */
  override val levels: LevelConfig = LevelConfig(Seq(WorkbookLevel.Entry, WorkbookLevel.Advanced), Some(WorkbookLevel.Entry))

  /** One checkbox per key, named `check-<key>` after its text (`componentArduino` gives `check-component-arduino`). */
  private def checklist(keys: Seq[String]): Seq[WorkbookElement] =
    keys.map(name => LabeledCheckboxInteraction(ElementId("check-" + nameFromKey(name)), key(name)))

  private lazy val workbook: Workbook = {
    val sections = List(
      motivationSection,
      componentsSection,
      sensorExploreSection,
      moistureSection,
      pumpControlSection,
      combinedSection,
      testSection
    )

    Workbook(
      workbookId,
      WorkbookMetadata(
        Set(User.YanneckDimitrov),
        Set(),
        key("workbookTitle"),
        languages,
        levels
      ),
      sections
    )
  }

  override def createWorkbook: Workbook = workbook

  private def buildWiringPanel(i: Int): WorkbookDisplayElement = {
    val image = ContentDisplay.text(ElementId(s"wiring-slide-$i-image"), key(s"fileWiringSlide$i"))
    val description = if (Set(3, 4, 8).contains(i)) {
      ColumnPanel(ElementId(s"wiring-slide-$i-columns"), List(
        LabeledWorkbookElement.text(ElementId(s"wiring-slide-$i-wiring"), key("leftColumnLabel"), key(s"wiringSlideTextL$i"), HintLabel),
        LabeledWorkbookElement.text(ElementId(s"wiring-slide-$i-purpose"), key("rightColumnLabel"), key(s"wiringSlideTextR$i"), HintLabel)
      ))
    } else {
      LabeledWorkbookElement.text(ElementId(s"wiring-slide-$i-note"),
        LanguageMapContentId(if (i == 5) "plantWorkshop/wiringSlideCurrentStatus" else "plantWorkshop/wiringSlideHelp"),
        key(s"wiringSlideText$i"), HintLabel
      )
    }
    ExerciseGroup(ElementId(s"wiring-slide-$i"), List(image, description))
  }

  // Phase A: Arduino, Sensor, Relais verdrahten (Slides 1–5)
  private lazy val wiringSlideshowPhaseA: Slideshow =
    Slideshow(ElementId("plant-wiring-slideshow-a"), (1 to 5).toList.map(buildWiringPanel))

  // Phase B: Pumpe und Schläuche anschließen (Slides 6–11)
  private lazy val wiringSlideshowPhaseB: Slideshow =
    Slideshow(ElementId("plant-wiring-slideshow-b"), (6 to 11).toList.map(buildWiringPanel))

  private lazy val motivationSection: WorkbookSection = {
    val intro = ExerciseContainer(ElementId("plant-watering-motivation"), key("section0Title"),
      List(
        ContentDisplay.text(ElementId("plant-watering-intro"), key("section0IntroMarkdown")),
        ContentDisplay.text(ElementId("plant-watering-safety"), key("section0SafetyMarkdown"))
      )
    )

    WorkbookSection.titled(ElementId("section0"), key("section0Title"), List(intro))
  }

  private lazy val componentsSection: WorkbookSection = {
    val componentChecklist = checklist(
      List(
        "componentArduino",
        "componentMoistureSensor",
        "componentPump",
        "componentRelay",
        "componentPowerSupply",
        "componentWires",
        "componentHoses",
        "componentConnectionCable",
        "componentUsbCable"
      )
    )

    val container1 = ExerciseContainer(ElementId("components"), key("section1Title"),
      List(
        LabeledWorkbookElement.text(ElementId("components-checklist-intro"), key("section1ChecklistIntro"), key("section1WiringHint"), TaskLabel)
      ) ++ componentChecklist
    )

    val container2 = ExerciseContainer(ElementId("wiring-sensor-relay"), key("section1Subtitle1"),
      List(
        LabeledWorkbookElement.text(ElementId("wiring-safety"), key("safetyTitle"), key("section1SafetyText"), SafetyLabel),
        wiringSlideshowPhaseA
      )
    )

    WorkbookSection.titled(ElementId("section1"), key("section1Title"), List(container1, container2))
  }

  private val key = LanguageMapContentId.inGroup("plantWorkshop")

  /** The one sketch advanced learners write in stages (docs/architecture/workbooks/plant-workshop.md): each code
    * section fills in one function; `loop()` puts them together at the end.
    */
  private val startingSketch: String =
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
      |    return 0;
      |}
      |
      |bool istTrocken(int messwert) {
      |    return false;
      |}
      |
      |void giessen() {
      |}
      |
      |void loop() {
      |}""".stripMargin

  // Tests call the sketch's functions by their names in its Python form (`istTrocken` as `ist_trocken`).
  private def test(id: String, code: String) =
    ProgrammingUnitTestGrader(s"plant-$id", code, publicDescription = Some(key(s"test${id.capitalize}")), sharedProgram = true)

  // The recorded Arduino calls of a measurement: sensor on, wait, read A0 (pin 14), sensor off.
  private val measured = """["digitalWrite", 2, 1], ["delay", 10], ["analogRead", 14], ["digitalWrite", 2, 0]"""
  private val watered = """["digitalWrite", 8, 1], ["delay", 2000], ["digitalWrite", 8, 0]"""

  private val messenTests = Seq(
    test("messenValue", """assert run_function("messen", pins={"A0": 312})["value"] == 312"""),
    test("messenCalls", s"""assert run_function("messen", pins={"A0": 312})["commands"] == [$measured]"""))
  private val istTrockenTests = Seq(
    test("istTrockenDry", """assert run_function("ist_trocken", [300])["value"] == True"""),
    test("istTrockenWet", """assert run_function("ist_trocken", [500])["value"] == False"""))
  private val giessenTests = Seq(
    test("giessenCalls", s"""assert run_function("giessen")["commands"] == [$watered]"""))
  private val loopTests = Seq(
    test("loopDry", s"""assert run_function("loop", pins={"A0": 300})["commands"] == [$measured, $watered, ["delay", 10000]]"""),
    test("loopWet", s"""assert run_function("loop", pins={"A0": 700})["commands"] == [$measured, ["delay", 10000]]"""))

  private lazy val plantSketch: ProgrammingExercise = {
    val console = Seq(ExercisePreviews.console)
    ProgrammingExercise(ElementId("plant-sketch"),
      ProgrammingState.fromRaw(startingSketch, AppLanguage.ArduinoC, Set(KnownDependencies.arduino, KnownDependencies.system)),
      ProgrammingEditorConfig(allowedLanguages = Seq(AppLanguage.ArduinoC), allowedDependencies = Seq(KnownDependencies.arduino, KnownDependencies.system)),
      ProgrammingGraders(messenTests ++ istTrockenTests ++ giessenTests ++ loopTests), previews = ExercisePreviews.Listed(console, console))
  }

  /** The stage of section `section`, writing `function`: it checks its own tests and those of the stages before. */
  private def stage(id: String, taskKey: String, tests: Seq[ProgrammingUnitTestGrader]): ProgrammingExerciseStage =
    ProgrammingExerciseStage(ElementId(id), plantSketch, key(taskKey), tests.map(_.testId))

  /** A section's code task per level: beginners order its lines (with the instruction and the hint how), advanced
    * learners write its function (with the stage's task, which the editor shows too).
    */
  private def codeTask(id: String, orderTitle: String, instruction: String, orderHint: String, reorder: ReorderInteraction,
      written: ProgrammingExerciseStage): LevelVariants =
    LevelVariants(ElementId(id), Seq(
      LevelVariants.Variant(WorkbookLevel.Entry, ExerciseContainer(ElementId(s"$id-order"), LanguageMapContentId(orderTitle), List(
        LabeledWorkbookElement.text(ElementId(s"$id-order-instructions"), key("instructionTitle"), LanguageMapContentId(instruction), TaskLabel),
        CollapsibleInstructionElement(ElementId(s"$id-order-hint"), key("reorderHintTitle"), LanguageMapContentId(orderHint)),
        reorder))),
      LevelVariants.Variant(WorkbookLevel.Advanced, ExerciseContainer(ElementId(s"$id-write"), key("codeWriteTitle"), List(
        LabeledWorkbookElement.text(ElementId(s"$id-write-instructions"), key("instructionTitle"), LanguageMapContentId(written.instructionText.fullId), TaskLabel),
        written)))))

  /** The section's download per level, each button enabled once its level's part is solved
    * ([plant workshop](docs/architecture/workbooks/plant-workshop.md)).
    */
  private def download(id: String, labelKey: String, name: String, entry: SketchDownload.Source,
      advanced: SketchDownload.Source): LevelVariants =
    LevelVariants(ElementId(id), Seq(
      LevelVariants.Variant(WorkbookLevel.Entry, SketchDownload(ElementId(s"$id-entry"), LanguageMapContentId(labelKey), name, entry)),
      LevelVariants.Variant(WorkbookLevel.Advanced, SketchDownload(ElementId(s"$id-advanced"), LanguageMapContentId(labelKey), name, advanced))))

  /** The download of a section before the last: the section's reference sketch at both levels. */
  private def referenceDownload(id: String, labelKey: String, name: String, reference: String, reorder: ReorderInteraction,
      written: ProgrammingExerciseStage): LevelVariants =
    download(id, labelKey, name, SketchDownload.Source.Reference(reference, reorder.elementId),
      SketchDownload.Source.Reference(reference, written.elementId))

  private val sensorExploreSketch: String =
    """|/*
       | * Girls Day - Automatische Pflanzen-Bewässerung
       | * Modul 2: Sensor auslesen
       | */
       |
       |const int SENSOR_PIN = A0;
       |const int SENSOR_POWER_PIN = 2;
       |
       |void setup() {
       |  Serial.begin(9600);
       |  pinMode(SENSOR_POWER_PIN, OUTPUT);
       |  digitalWrite(SENSOR_POWER_PIN, LOW);
       |}
       |
       |void loop() {
       |  digitalWrite(SENSOR_POWER_PIN, HIGH);
       |  delay(10);
       |  int messwert = analogRead(SENSOR_PIN);
       |  digitalWrite(SENSOR_POWER_PIN, LOW);
       |
       |  Serial.print("Analoger Wert: ");
       |  Serial.println(messwert);
       |
       |  delay(1000);
       |}
       |""".stripMargin

  private val pumpTestSketch: String =
    """|/*
       | * Girls Day - Automatische Pflanzen-Bewässerung
       | * Modul 4: Pumpe testen
       | */
       |
       |const int PUMP_PIN = 8;
       |
       |void setup() {
       |  Serial.begin(9600);
       |  pinMode(PUMP_PIN, OUTPUT);
       |  digitalWrite(PUMP_PIN, LOW);
       |}
       |
       |void loop() {
       |  digitalWrite(PUMP_PIN, HIGH);
       |  delay(2000);
       |  digitalWrite(PUMP_PIN, LOW);
       |  delay(5000);
       |}
       |""".stripMargin

  private val moistureTestSketch: String =
    """|/*
       | * Girls Day - Automatische Pflanzen-Bewässerung
       | * Modul 3: Fallunterscheidung zum Gießen
       | */
       |
       |const int SENSOR_PIN = A0;
       |const int SENSOR_POWER_PIN = 2;
       |int feuchtigkeitsGrenze = 400;
       |
       |void setup() {
       |  Serial.begin(9600);
       |  pinMode(SENSOR_POWER_PIN, OUTPUT);
       |  digitalWrite(SENSOR_POWER_PIN, LOW);
       |}
       |
       |void loop() {
       |  digitalWrite(SENSOR_POWER_PIN, HIGH);
       |  delay(10);
       |  int messwert = analogRead(SENSOR_PIN);
       |  digitalWrite(SENSOR_POWER_PIN, LOW);
       |
       |  Serial.print("Analoger Wert: ");
       |  Serial.println(messwert);
       |
       |  if (messwert < feuchtigkeitsGrenze) {
       |    Serial.println("Boden ist TROCKEN!");
       |  } else {
       |    Serial.println("Boden ist FEUCHT");
       |  }
       |
       |  delay(1000);
       |}
       |""".stripMargin

  private val combinedSketch: String =
    """|/*
       | * Girls Day - Automatische Pflanzen-Bewässerung
       | * Kompletter Arduino Sketch (alle Module kombiniert)
       | */
       |
       |const int SENSOR_PIN = A0;
       |const int SENSOR_POWER_PIN = 2;
       |const int PUMP_PIN = 8;
       |int feuchtigkeitsGrenze = 400;
       |
       |void setup() {
       |  Serial.begin(9600);
       |  pinMode(SENSOR_POWER_PIN, OUTPUT);
       |  pinMode(PUMP_PIN, OUTPUT);
       |  digitalWrite(SENSOR_POWER_PIN, LOW);
       |  digitalWrite(PUMP_PIN, LOW);
       |}
       |
       |void loop() {
       |  digitalWrite(SENSOR_POWER_PIN, HIGH);
       |  delay(10);
       |  int messwert = analogRead(SENSOR_PIN);
       |  digitalWrite(SENSOR_POWER_PIN, LOW);
       |
       |  Serial.print("Analoger Wert: ");
       |  Serial.println(messwert);
       |
       |  if (messwert < feuchtigkeitsGrenze) {
       |    digitalWrite(PUMP_PIN, HIGH);
       |    delay(2000);
       |    digitalWrite(PUMP_PIN, LOW);
       |  } else {
       |    Serial.println("Boden feucht - keine Bewässerung nötig");
       |  }
       |
       |  delay(10000);
       |}
       |""".stripMargin

  private lazy val sensorExploreSection: WorkbookSection = {
    val exploreChecklistItems = checklist(
      List("sensorExploreDone1", "sensorExploreDone2", "sensorExploreDone3")
    )

    val reorder = ReorderInteraction.codeLines(ElementId("plant-section2-sensor-read-reorder"),
      List(
        "digitalWrite(SENSOR_POWER_PIN, HIGH);",
        "delay(10);",
        "int messwert = analogRead(SENSOR_PIN);",
        "digitalWrite(SENSOR_POWER_PIN, LOW);",
        "Serial.print(\"Analoger Wert: \");",
        "Serial.println(messwert);"
      ),
      AppLanguage.ArduinoC,
      hints = List(
        key("reorderHintSensorPowerHigh"),
        key("reorderHintDelay10"),
        key("reorderHintAnalogRead"),
        key("reorderHintSensorPowerLow"),
        key("reorderHintSerialPrint"),
        key("reorderHintSerialPrintln")
      ),
      orderConstraints = List(
        0 -> 1,
        1 -> 2,
        2 -> 3,
        3 -> 4,
        4 -> 5
      ))
    val written = stage("plant-stage-messen", "stageMessenTask", messenTests)

    val downloadContainer = ExerciseContainer(ElementId("sensor-read-upload"), key("section2Subtitle3"),
      List(
        LabeledWorkbookElement.text(ElementId("sensor-read-upload-safety"), key("safetyTitle"), key("section6SafetyWarningText"), SafetyLabel),
        ContentDisplay.text(ElementId("sensor-read-upload-steps"), key("section2DownloadSteps")),
        referenceDownload("plant-section2-download", "plantWorkshop/section2DownloadButton", "sensor-auslesen", sensorExploreSketch, reorder, written)
      )
    )

    val measurementContainer = ExerciseContainer(ElementId("sensor-read-measurements"), key("section2Subtitle4"),
      List(
        LabeledWorkbookElement.text(ElementId("sensor-read-measurement-task"), key("section2MeasurementTitle"), key("section2MeasurementText"), TaskLabel)
      )
    )

    val selfCheckContainer2 = ExerciseContainer(ElementId("sensor-read-self-check"), key("section2Subtitle5"), exploreChecklistItems)

    WorkbookSection.titled(ElementId("section2"),
      key("section2Title"),
      List(
        ExerciseContainer(ElementId("sensor-read-description"), key("section2Subtitle1"),
          List(
            LabeledWorkbookElement.text(ElementId("sensor-read-goal"), key("goalTitle"), key("section2GoalText"), GoalLabel),
            LabeledWorkbookElement.text(ElementId("sensor-read-hint"), key("hintTitle"), key("section2HintText"), HintLabel)
          )
        ),
        codeTask("plant-section2-task", "plantWorkshop/section2Subtitle2", "plantWorkshop/section2InstructionText",
          "plantWorkshop/section2ReorderHintBody", reorder, written),
        downloadContainer,
        measurementContainer,
        selfCheckContainer2
      )
    )
  }

  private lazy val pumpControlSection: WorkbookSection = {
    val checklistItems = checklist(
      List("pumpDone1", "pumpDone2", "pumpDone3")
    )

    val reorder = ReorderInteraction.codeLines(ElementId("plant-section4-pump-reorder"),
      List(
        "digitalWrite(PUMP_PIN, HIGH);",
        "delay(2000);",
        "digitalWrite(PUMP_PIN, LOW);"
      ),
      AppLanguage.ArduinoC,
      hints = List(
        key("reorderHintPumpHigh"),
        key("reorderHintDelay2000"),
        key("reorderHintPumpLow")
      ))
    val written = stage("plant-stage-giessen", "stageGiessenTask", messenTests ++ istTrockenTests ++ giessenTests)

    val wiringPhaseBContainer = ExerciseContainer(ElementId("wiring-pump-hoses"), key("section4WiringPhaseBTitle"),
      List(
        LabeledWorkbookElement.text(ElementId("wiring-pump-hoses-instructions"), key("instructionTitle"), key("section4WiringPhaseBHint"), TaskLabel),
        wiringSlideshowPhaseB
      )
    )

    val downloadContainer = ExerciseContainer(ElementId("pump-upload"), key("section4DownloadTitle"),
      List(
        LabeledWorkbookElement.text(ElementId("pump-upload-safety"), key("safetyTitle"), key("section6SafetyWarningText"), SafetyLabel),
        ContentDisplay.text(ElementId("pump-upload-steps"), key("section4DownloadSteps")),
        referenceDownload("plant-section4-download", "plantWorkshop/section4DownloadButton", "pumpe-test", pumpTestSketch, reorder, written)
      )
    )

    WorkbookSection.titled(ElementId("section4"),
      key("section4Title"),
      List(
        wiringPhaseBContainer,
        ExerciseContainer(ElementId("pump-description"), key("section4Subtitle1"),
          List(
            LabeledWorkbookElement.text(ElementId("pump-goal"), key("goalTitle"), key("section4GoalText"), GoalLabel),
            LabeledWorkbookElement.text(ElementId("pump-hint"), key("hintTitle"), key("section4HintText"), HintLabel)
          )
        ),
        codeTask("plant-section4-task", "plantWorkshop/section4Subtitle2", "plantWorkshop/section4InstructionText",
          "plantWorkshop/section4ReorderHintBody", reorder, written),
        downloadContainer,
        ExerciseContainer(ElementId("pump-self-check"), key("section4Subtitle3"), checklistItems)
      )
    )
  }

  private lazy val moistureSection: WorkbookSection = {
    val checklistItems = checklist(
      List("moistureDone1", "moistureDone2", "moistureDone3")
    )

    val reorder = ReorderInteraction.codeLines(ElementId("plant-section3-sensor-reorder"),
      List(
        "int feuchtigkeitsGrenze = 400;",
        "digitalWrite(SENSOR_POWER_PIN, HIGH);",
        "delay(10);",
        "int messwert = analogRead(SENSOR_PIN);",
        "digitalWrite(SENSOR_POWER_PIN, LOW);",
        "if (messwert < feuchtigkeitsGrenze) {",
        "  Serial.println(\"Boden ist TROCKEN!\");",
        "} else {",
        "  Serial.println(\"Boden ist FEUCHT\");",
        "}"
      ),
      AppLanguage.ArduinoC,
      hints = List(
        key("reorderHintFeuchtigkeitsGrenze"),
        key("reorderHintSensorPowerHigh"),
        key("reorderHintDelay10"),
        key("reorderHintAnalogRead"),
        key("reorderHintSensorPowerLow"),
        key("reorderHintMesswertCheck"),
        key("reorderHintSerialPrintln"),
        key("reorderHintElseBlock"),
        key("reorderHintSerialPrintln"),
        key("reorderHintCloseBrace")
      ),
      orderConstraints = List(
        1 -> 2,
        2 -> 3,
        3 -> 4,
        0 -> 5,
        4 -> 5,
        5 -> 6,
        6 -> 7,
        7 -> 8,
        8 -> 9
      ))
    val written = stage("plant-stage-ist-trocken", "stageIstTrockenTask", messenTests ++ istTrockenTests)

    val moistureDownloadContainer = ExerciseContainer(ElementId("moisture-upload"), key("section3Subtitle4"),
      List(
        LabeledWorkbookElement.text(ElementId("moisture-upload-safety"), key("safetyTitle"), key("section6SafetyWarningText"), SafetyLabel),
        ContentDisplay.text(ElementId("moisture-upload-steps"), key("section3DownloadSteps")),
        referenceDownload("plant-section3-download", "plantWorkshop/section3DownloadButton", "feuchtigkeit-messen", moistureTestSketch, reorder, written)
      )
    )

    WorkbookSection.titled(ElementId("section3"),
      key("section3Title"),
      List(
        ExerciseContainer(ElementId("moisture-description"), key("section3Subtitle1"),
          List(
            LabeledWorkbookElement.text(ElementId("moisture-goal"), key("goalTitle"), key("section3GoalText"), GoalLabel),
            LabeledWorkbookElement.text(ElementId("moisture-hint"), key("hintTitle"), key("section3HintText"), HintLabel)
          )
        ),
        codeTask("plant-section3-task", "plantWorkshop/section3Subtitle2", "plantWorkshop/section3InstructionText",
          "plantWorkshop/section3ReorderHintBody", reorder, written),
        moistureDownloadContainer,
        ExerciseContainer(ElementId("moisture-self-check"), key("section3Subtitle3"), checklistItems)
      )
    )
  }

  private lazy val combinedSection: WorkbookSection = {
    val checklistItems = checklist(
      List("combinedDone1", "combinedDone2", "combinedDone3")
    )

    val reorder = ReorderInteraction.codeLines(ElementId("plant-combined-reorder"),
      List(
        "int feuchtigkeitsGrenze = 400;",
        "digitalWrite(SENSOR_POWER_PIN, HIGH);",
        "delay(10);",
        "int messwert = analogRead(SENSOR_PIN);",
        "digitalWrite(SENSOR_POWER_PIN, LOW);",
        "if (messwert < feuchtigkeitsGrenze) {",
        "  digitalWrite(PUMP_PIN, HIGH);",
        "  delay(2000);",
        "  digitalWrite(PUMP_PIN, LOW);",
        "} else {",
        "  Serial.println(\"Boden feucht - keine Bewässerung nötig\");",
        "}",
        "delay(10000);"
      ),
      AppLanguage.ArduinoC,
      hints = List(
        key("reorderHintFeuchtigkeitsGrenze"),
        key("reorderHintSensorPowerHigh"),
        key("reorderHintDelay10"),
        key("reorderHintAnalogRead"),
        key("reorderHintSensorPowerLow"),
        key("reorderHintMesswertCheck"),
        key("reorderHintPumpHigh"),
        key("reorderHintDelay2000"),
        key("reorderHintPumpLow"),
        key("reorderHintElseBlock"),
        key("reorderHintSerialPrintln"),
        key("reorderHintCloseBrace"),
        key("reorderHintDelay10000")
      ),
      orderConstraints = List(
        1 -> 2,
        2 -> 3,
        3 -> 4,
        0 -> 5,
        4 -> 5,
        5 -> 6,
        6 -> 7,
        7 -> 8,
        8 -> 9,
        9 -> 10,
        10 -> 11,
        11 -> 12
      ))
    val written = stage("plant-stage-loop", "stageLoopTask", messenTests ++ istTrockenTests ++ giessenTests ++ loopTests)

    val combinedDownloadContainer = ExerciseContainer(ElementId("watering-upload"), key("section5Subtitle4"),
      List(
        LabeledWorkbookElement.text(ElementId("watering-upload-safety"), key("safetyTitle"), key("section6SafetyWarningText"), SafetyLabel),
        ContentDisplay.text(ElementId("watering-upload-steps"), key("section6DownloadSteps")),
        download("plant-section5-download", "plantWorkshop/section6DownloadButton", "plantworkshop",
          SketchDownload.Source.Reference(combinedSketch, reorder.elementId), SketchDownload.Source.OwnProgram(written.elementId))
      )
    )

    WorkbookSection.titled(ElementId("section5"),
      key("section5Title"),
      List(
        ExerciseContainer(ElementId("watering-description"), key("section5Subtitle1"),
          List(
            LabeledWorkbookElement.text(ElementId("watering-goal"), key("goalTitle"), key("section5GoalText"), GoalLabel),
            LabeledWorkbookElement.text(ElementId("watering-hint"), key("hintTitle"), key("section5HintText"), HintLabel)
          )
        ),
        codeTask("plant-section5-task", "plantWorkshop/section5Subtitle2", "plantWorkshop/section5InstructionText",
          "plantWorkshop/section5ReorderHintBody", reorder, written),
        combinedDownloadContainer,
        ExerciseContainer(ElementId("watering-self-check"), key("section5Subtitle3"), checklistItems)
      )
    )
  }

  private lazy val testSection: WorkbookSection = {
    val testChecklistItems = checklist(
      List(
        "testChecklistSensorDry",
        "testChecklistSensorWet",
        "testChecklistPumpDry",
        "testChecklistPumpStopsShortly",
        "testChecklistMoistNoPump"
      )
    )

    val testChecklistContainer = ExerciseContainer(ElementId("system-test"), key("section6TestChecklistTitle"),
      testChecklistItems
    )

    val troubleshootingContainer = ExerciseContainer(ElementId("common-errors"), key("section6TroubleshootingTitle"),
      List(
        ContentDisplay.text(ElementId("common-errors-list"), key("section6TroubleshootingText"))
      )
    )

    val bonusContainer = ExerciseContainer(ElementId("bonus-tasks"), key("section6BonusTitle"),
      List(
        ContentDisplay.text(ElementId("bonus-tasks-list"), key("section6BonusText"))
      )
    )

    val congratulationsContainer = ExerciseContainer(ElementId("congratulations"), key("section6Congratulations"),
      List.empty[WorkbookElement]
    )

    WorkbookSection.titled(ElementId("section6"), key("section6Title"), List(
      testChecklistContainer,
      troubleshootingContainer,
      bonusContainer,
      congratulationsContainer
    ))
  }
}
