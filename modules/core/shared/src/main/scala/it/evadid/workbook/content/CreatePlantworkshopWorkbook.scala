package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.elements.display.TwoColumnPanel
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{GoalLabel, HintLabel, SafetyLabel, TaskLabel}
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.elements.{ContentView, ProgramSource, WorkbookContent}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.elements.structure.{LevelConfig, LevelVariants, WorkbookLevel}
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection, ExerciseGroup}

case class CreatePlantworkshopWorkbook() extends WorkbookFactory {

  override val workbookId: WorkbookId = WorkbookId("PlantWorkshop") // todo: Lang map should automatically prefix this

  /** Beginners order a section's lines, advanced learners write its function of the shared sketch ([workbook levels](docs/architecture/workbook-levels.md)). */
  override val levels: LevelConfig = LevelConfig(Seq(WorkbookLevel.Entry, WorkbookLevel.Advanced), Some(WorkbookLevel.Entry))

  /** One checkbox per key, named `check-<key>` after its text (`componentArduino` gives `check-component-arduino`). */
  private def checklist(keys: Seq[String]): Seq[WorkbookElement] =
    keys.map(key => LabeledCheckboxInteraction(ElementId("check-" + nameFromKey(key)), LanguageMapContentId(s"plantWorkshop/$key")))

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
        LanguageMapContentId("plantWorkshop/workbookTitle"),
        languages,
        levels
      ),
      sections
    )
  }

  override def createWorkbook: Workbook = workbook

  private def buildWiringPanel(i: Int): WorkbookDisplayElement = {
    val image = contentDisplay(ElementId(s"wiring-slide-$i-image"), s"plantWorkshop/fileWiringSlide$i")
    val description = if (Set(3, 4, 8).contains(i)) {
      TwoColumnPanel(ElementId(s"wiring-slide-$i-columns"),
        labeledInstruction(ElementId(s"wiring-slide-$i-wiring"), "plantWorkshop/leftColumnLabel", s"plantWorkshop/wiringSlideTextL$i", HintLabel),
        labeledInstruction(ElementId(s"wiring-slide-$i-purpose"), "plantWorkshop/rightColumnLabel", s"plantWorkshop/wiringSlideTextR$i", HintLabel)
      )
    } else {
      labeledInstruction(ElementId(s"wiring-slide-$i-note"),
        if (i == 5) "plantWorkshop/wiringSlideCurrentStatus" else "plantWorkshop/wiringSlideHelp",
        s"plantWorkshop/wiringSlideText$i", HintLabel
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
    val intro = container(
      ElementId("plant-watering-motivation"), "plantWorkshop/section0Title",
      List(
        contentDisplay(ElementId("plant-watering-intro"), "plantWorkshop/section0IntroMarkdown"),
        contentDisplay(ElementId("plant-watering-safety"), "plantWorkshop/section0SafetyMarkdown")
      )
    )

    section(ElementId("section0"), "plantWorkshop/section0Title", List(intro))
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

    val container1 = container(
      ElementId("components"), "plantWorkshop/section1Title",
      List(
        labeledInstruction(ElementId("components-checklist-intro"), "plantWorkshop/section1ChecklistIntro", "plantWorkshop/section1WiringHint", TaskLabel)
      ) ++ componentChecklist
    )

    val container2 = container(
      ElementId("wiring-sensor-relay"), "plantWorkshop/section1Subtitle1",
      List(
        labeledInstruction(ElementId("wiring-safety"), "plantWorkshop/safetyTitle", "plantWorkshop/section1SafetyText", SafetyLabel),
        wiringSlideshowPhaseA
      )
    )

    section(ElementId("section1"), "plantWorkshop/section1Title", List(container1, container2))
  }

  private def key(name: String) = LanguageMapContentId(s"plantWorkshop/$name")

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
    val console = Seq(DerivedContent(WorkbookContent(InteractionEditorLabel.ProgramExecution("Console")), ContentView.Console(ProgramSource.OwnAnswer)))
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
      LevelVariants.Variant(WorkbookLevel.Entry, container(ElementId(s"$id-order"), orderTitle, List(
        labeledInstruction(ElementId(s"$id-order-instructions"), "plantWorkshop/instructionTitle", instruction, TaskLabel),
        instructionCollapsibleHint(ElementId(s"$id-order-hint"), "plantWorkshop/reorderHintTitle", orderHint),
        reorder))),
      LevelVariants.Variant(WorkbookLevel.Advanced, container(ElementId(s"$id-write"), "plantWorkshop/codeWriteTitle", List(
        labeledInstruction(ElementId(s"$id-write-instructions"), "plantWorkshop/instructionTitle", written.instructionText.fullId, TaskLabel),
        written)))))

  /** The section's download per level, each button enabled once its level's part is solved. Sections 2 to 4 offer
    * the section's reference sketch at both levels, as the shared sketch's `loop()` stays empty until section 5;
    * section 5 offers advanced learners their own sketch ([plant workshop](docs/architecture/workbooks/plant-workshop.md)).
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

    val reorder = codeReorder(
      ElementId("plant-section2-sensor-read-reorder"),
      List(
        "digitalWrite(SENSOR_POWER_PIN, HIGH);",
        "delay(10);",
        "int messwert = analogRead(SENSOR_PIN);",
        "digitalWrite(SENSOR_POWER_PIN, LOW);",
        "Serial.print(\"Analoger Wert: \");",
        "Serial.println(messwert);"
      ),
      AppLanguage.ArduinoC,
      List(
        LanguageMapContentId("plantWorkshop/reorderHintSensorPowerHigh"),
        LanguageMapContentId("plantWorkshop/reorderHintDelay10"),
        LanguageMapContentId("plantWorkshop/reorderHintAnalogRead"),
        LanguageMapContentId("plantWorkshop/reorderHintSensorPowerLow"),
        LanguageMapContentId("plantWorkshop/reorderHintSerialPrint"),
        LanguageMapContentId("plantWorkshop/reorderHintSerialPrintln")
      ),
      orderConstraints = List(
        0 -> 1,
        1 -> 2,
        2 -> 3,
        3 -> 4,
        4 -> 5
      )
    )
    val written = stage("plant-stage-messen", "stageMessenTask", messenTests)

    val downloadContainer = container(
      ElementId("sensor-read-upload"), "plantWorkshop/section2Subtitle3",
      List(
        labeledInstruction(ElementId("sensor-read-upload-safety"), "plantWorkshop/safetyTitle", "plantWorkshop/section6SafetyWarningText", SafetyLabel),
        contentDisplay(ElementId("sensor-read-upload-steps"), "plantWorkshop/section2DownloadSteps"),
        referenceDownload("plant-section2-download", "plantWorkshop/section2DownloadButton", "sensor-auslesen", sensorExploreSketch, reorder, written)
      )
    )

    val measurementContainer = container(
      ElementId("sensor-read-measurements"), "plantWorkshop/section2Subtitle4",
      List(
        labeledInstruction(ElementId("sensor-read-measurement-task"), "plantWorkshop/section2MeasurementTitle", "plantWorkshop/section2MeasurementText", TaskLabel)
      )
    )

    val selfCheckContainer2 = container(ElementId("sensor-read-self-check"), "plantWorkshop/section2Subtitle5", exploreChecklistItems)

    section(
      ElementId("section2"),
      "plantWorkshop/section2Title",
      List(
        container(
          ElementId("sensor-read-description"), "plantWorkshop/section2Subtitle1",
          List(
            labeledInstruction(ElementId("sensor-read-goal"), "plantWorkshop/goalTitle", "plantWorkshop/section2GoalText", GoalLabel),
            labeledInstruction(ElementId("sensor-read-hint"), "plantWorkshop/hintTitle", "plantWorkshop/section2HintText", HintLabel)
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

    val reorder = codeReorder(
      ElementId("plant-section4-pump-reorder"),
      List(
        "digitalWrite(PUMP_PIN, HIGH);",
        "delay(2000);",
        "digitalWrite(PUMP_PIN, LOW);"
      ),
      AppLanguage.ArduinoC,
      List(
        LanguageMapContentId("plantWorkshop/reorderHintPumpHigh"),
        LanguageMapContentId("plantWorkshop/reorderHintDelay2000"),
        LanguageMapContentId("plantWorkshop/reorderHintPumpLow")
      )
    )
    val written = stage("plant-stage-giessen", "stageGiessenTask", messenTests ++ istTrockenTests ++ giessenTests)

    val wiringPhaseBContainer = container(
      ElementId("wiring-pump-hoses"), "plantWorkshop/section4WiringPhaseBTitle",
      List(
        labeledInstruction(ElementId("wiring-pump-hoses-instructions"), "plantWorkshop/instructionTitle", "plantWorkshop/section4WiringPhaseBHint", TaskLabel),
        wiringSlideshowPhaseB
      )
    )

    val downloadContainer = container(
      ElementId("pump-upload"), "plantWorkshop/section4DownloadTitle",
      List(
        labeledInstruction(ElementId("pump-upload-safety"), "plantWorkshop/safetyTitle", "plantWorkshop/section6SafetyWarningText", SafetyLabel),
        contentDisplay(ElementId("pump-upload-steps"), "plantWorkshop/section4DownloadSteps"),
        referenceDownload("plant-section4-download", "plantWorkshop/section4DownloadButton", "pumpe-test", pumpTestSketch, reorder, written)
      )
    )

    section(
      ElementId("section4"),
      "plantWorkshop/section4Title",
      List(
        wiringPhaseBContainer,
        container(
          ElementId("pump-description"), "plantWorkshop/section4Subtitle1",
          List(
            labeledInstruction(ElementId("pump-goal"), "plantWorkshop/goalTitle", "plantWorkshop/section4GoalText", GoalLabel),
            labeledInstruction(ElementId("pump-hint"), "plantWorkshop/hintTitle", "plantWorkshop/section4HintText", HintLabel)
          )
        ),
        codeTask("plant-section4-task", "plantWorkshop/section4Subtitle2", "plantWorkshop/section4InstructionText",
          "plantWorkshop/section4ReorderHintBody", reorder, written),
        downloadContainer,
        container(ElementId("pump-self-check"), "plantWorkshop/section4Subtitle3", checklistItems)
      )
    )
  }

  private lazy val moistureSection: WorkbookSection = {
    val checklistItems = checklist(
      List("moistureDone1", "moistureDone2", "moistureDone3")
    )

    val reorder = codeReorder(
      ElementId("plant-section3-sensor-reorder"),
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
      List(
        LanguageMapContentId("plantWorkshop/reorderHintFeuchtigkeitsGrenze"),
        LanguageMapContentId("plantWorkshop/reorderHintSensorPowerHigh"),
        LanguageMapContentId("plantWorkshop/reorderHintDelay10"),
        LanguageMapContentId("plantWorkshop/reorderHintAnalogRead"),
        LanguageMapContentId("plantWorkshop/reorderHintSensorPowerLow"),
        LanguageMapContentId("plantWorkshop/reorderHintMesswertCheck"),
        LanguageMapContentId("plantWorkshop/reorderHintSerialPrintln"),
        LanguageMapContentId("plantWorkshop/reorderHintElseBlock"),
        LanguageMapContentId("plantWorkshop/reorderHintSerialPrintln"),
        LanguageMapContentId("plantWorkshop/reorderHintCloseBrace")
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
      )
    )
    val written = stage("plant-stage-ist-trocken", "stageIstTrockenTask", messenTests ++ istTrockenTests)

    val moistureDownloadContainer = container(
      ElementId("moisture-upload"), "plantWorkshop/section3Subtitle4",
      List(
        labeledInstruction(ElementId("moisture-upload-safety"), "plantWorkshop/safetyTitle", "plantWorkshop/section6SafetyWarningText", SafetyLabel),
        contentDisplay(ElementId("moisture-upload-steps"), "plantWorkshop/section3DownloadSteps"),
        referenceDownload("plant-section3-download", "plantWorkshop/section3DownloadButton", "feuchtigkeit-messen", moistureTestSketch, reorder, written)
      )
    )

    section(
      ElementId("section3"),
      "plantWorkshop/section3Title",
      List(
        container(
          ElementId("moisture-description"), "plantWorkshop/section3Subtitle1",
          List(
            labeledInstruction(ElementId("moisture-goal"), "plantWorkshop/goalTitle", "plantWorkshop/section3GoalText", GoalLabel),
            labeledInstruction(ElementId("moisture-hint"), "plantWorkshop/hintTitle", "plantWorkshop/section3HintText", HintLabel)
          )
        ),
        codeTask("plant-section3-task", "plantWorkshop/section3Subtitle2", "plantWorkshop/section3InstructionText",
          "plantWorkshop/section3ReorderHintBody", reorder, written),
        moistureDownloadContainer,
        container(ElementId("moisture-self-check"), "plantWorkshop/section3Subtitle3", checklistItems)
      )
    )
  }

  private lazy val combinedSection: WorkbookSection = {
    val checklistItems = checklist(
      List("combinedDone1", "combinedDone2", "combinedDone3")
    )

    val reorder = codeReorder(
      ElementId("plant-combined-reorder"),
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
      List(
        LanguageMapContentId("plantWorkshop/reorderHintFeuchtigkeitsGrenze"),
        LanguageMapContentId("plantWorkshop/reorderHintSensorPowerHigh"),
        LanguageMapContentId("plantWorkshop/reorderHintDelay10"),
        LanguageMapContentId("plantWorkshop/reorderHintAnalogRead"),
        LanguageMapContentId("plantWorkshop/reorderHintSensorPowerLow"),
        LanguageMapContentId("plantWorkshop/reorderHintMesswertCheck"),
        LanguageMapContentId("plantWorkshop/reorderHintPumpHigh"),
        LanguageMapContentId("plantWorkshop/reorderHintDelay2000"),
        LanguageMapContentId("plantWorkshop/reorderHintPumpLow"),
        LanguageMapContentId("plantWorkshop/reorderHintElseBlock"),
        LanguageMapContentId("plantWorkshop/reorderHintSerialPrintln"),
        LanguageMapContentId("plantWorkshop/reorderHintCloseBrace"),
        LanguageMapContentId("plantWorkshop/reorderHintDelay10000")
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
      )
    )
    val written = stage("plant-stage-loop", "stageLoopTask", messenTests ++ istTrockenTests ++ giessenTests ++ loopTests)

    val combinedDownloadContainer = container(
      ElementId("watering-upload"), "plantWorkshop/section5Subtitle4",
      List(
        labeledInstruction(ElementId("watering-upload-safety"), "plantWorkshop/safetyTitle", "plantWorkshop/section6SafetyWarningText", SafetyLabel),
        contentDisplay(ElementId("watering-upload-steps"), "plantWorkshop/section6DownloadSteps"),
        download("plant-section5-download", "plantWorkshop/section6DownloadButton", "plantworkshop",
          SketchDownload.Source.Reference(combinedSketch, reorder.elementId), SketchDownload.Source.OwnProgram(written.elementId))
      )
    )

    section(
      ElementId("section5"),
      "plantWorkshop/section5Title",
      List(
        container(
          ElementId("watering-description"), "plantWorkshop/section5Subtitle1",
          List(
            labeledInstruction(ElementId("watering-goal"), "plantWorkshop/goalTitle", "plantWorkshop/section5GoalText", GoalLabel),
            labeledInstruction(ElementId("watering-hint"), "plantWorkshop/hintTitle", "plantWorkshop/section5HintText", HintLabel)
          )
        ),
        codeTask("plant-section5-task", "plantWorkshop/section5Subtitle2", "plantWorkshop/section5InstructionText",
          "plantWorkshop/section5ReorderHintBody", reorder, written),
        combinedDownloadContainer,
        container(ElementId("watering-self-check"), "plantWorkshop/section5Subtitle3", checklistItems)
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

    val testChecklistContainer = container(
      ElementId("system-test"), "plantWorkshop/section6TestChecklistTitle",
      testChecklistItems
    )

    val troubleshootingContainer = container(
      ElementId("common-errors"), "plantWorkshop/section6TroubleshootingTitle",
      List(
        contentDisplay(ElementId("common-errors-list"), "plantWorkshop/section6TroubleshootingText")
      )
    )

    val bonusContainer = container(
      ElementId("bonus-tasks"), "plantWorkshop/section6BonusTitle",
      List(
        contentDisplay(ElementId("bonus-tasks-list"), "plantWorkshop/section6BonusText")
      )
    )

    val congratulationsContainer = container(
      ElementId("congratulations"), "plantWorkshop/section6Congratulations",
      List.empty[WorkbookElement]
    )

    section(ElementId("section6"), "plantWorkshop/section6Title", List(
      testChecklistContainer,
      troubleshootingContainer,
      bonusContainer,
      congratulationsContainer
    ))
  }
}
