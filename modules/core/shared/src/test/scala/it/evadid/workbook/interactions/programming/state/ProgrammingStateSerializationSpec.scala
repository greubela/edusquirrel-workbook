package it.evadid.workbook.interactions.programming.state

import it.evadid.workbook.interactions.programming.ProgrammingExercise

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import munit.FunSuite

/** States persist as their text, Java and Python as their internal representation's Layer 0 program, Snap with its meta
  * information.
  * Of the earlier schemas, only answers written by the version deployed for the GdP course are read
  * ([[GdpDeployedData]], `GdpDeployedDataSpec`): from their program text, with the meaning they had. Libraries the
  * registry no longer holds are left out.
  */
class ProgrammingStateSerializationSpec extends FunSuite {
  private val serializer = ProgrammingState.serializer
  private val python = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python, KnownDependencies.libraries)
  private val rawJava = ProgrammingStateTextBased.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(1); } }", Java, Set(KnownDependencies.turtle))
  private val moduleJava = rawJava
  private val states: Seq[ProgrammingState] = Seq(rawJava, moduleJava, python, python.toBeExpression, python.toSnapStructured)

  test("the current schema keeps each state; only Snap's carries meta information") {
    states.foreach(state => assertEquals(serializer.deserialize(serializer.serialize(state)), state))
    assertEquals(rawJava.availableDependencies, Set(KnownDependencies.turtle))
    Seq(rawJava, python, python.toBeExpression).foreach(state =>
      assert(!serializer.serialize(state).contains("metaInformation") && !serializer.serialize(state).contains("\"meta\""), state))
  }

  test("Java and Python states persist their Layer 0 program by explicit names, never their trees") {
    assertEquals(serializer.serialize(ProgrammingState.fromRaw("forward(1)", Python, Set(KnownDependencies.turtle))),
      """{"$type":"TextBased","value":{"modules":[{"id":{"$type":"PathBased","path":"main.py"},"kind":"python-module","text":"forward(1)"}],"dependencies":["Turtle"]}}""")
    assertEquals(serializer.serialize(rawJava),
      """{"$type":"TextBased","value":{"modules":[{"id":{"$type":"PathBased","path":"main.java"},"kind":"java-compilation-unit","text":"class Main { public static void main(String[] args) { Turtle.forward(1); } }"}],"dependencies":["Turtle"]}}""")
    import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdUuidBased, SourceKind, TextBasedProgramModule}
    val draft = TextBasedProgramModule(ModuleIdUuidBased(java.util.UUID.fromString("00000000-0000-4000-8000-000000000003")),
      ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), "// a draft module")
    val mixed = ProgrammingStateTextBased(rawJava match { case state: ProgrammingStateTextBased => state.modules :+ draft; case _ => Vector(draft) }, Set.empty)
    assert(serializer.serialize(mixed).contains("""{"id":{"$type":"UuidBased","uuid":"00000000-0000-4000-8000-000000000003"},"kind":"java-compilation-unit""""))
    assertEquals(serializer.deserialize(serializer.serialize(mixed)), mixed)
  }

  test("unfinished drafts, Unicode, line separators and expressions round-trip as JSON, MessagePack and interaction content") {
    import upickle.default.{readBinary, write, writeBinary}
    val xml = ProgrammingState.fromRaw("\n<project name='🐢'><notes>draft &amp; notes</notes><scripts/></project>\r\n", SnapLanguage, KnownDependencies.libraries)
    val java = ProgrammingState.fromRaw("\r\nclass Drawing { public static void main(String[] args) { Turtle.forward(12); } }\t\n", Java, KnownDependencies.libraries)
    List("", " ", "\t\r\n\n  ", "🐢\r\n\u0000").flatMap(code => List(ProgrammingState.fromRaw(code, Python, KnownDependencies.libraries), ProgrammingState.fromRaw(code, Java, KnownDependencies.libraries)))
      .foreach(state => assertEquals(upickle.default.read[ProgrammingState](write(state)), state))
    val drafts: List[ProgrammingState] = List(ProgrammingState.fromRaw("\tdef unfinished(\r\n  ", Python, KnownDependencies.libraries),
      ProgrammingState.fromRaw("\r\npublic class Drawing {\t", Java, KnownDependencies.libraries), xml, xml.toSnapStructured,
      ProgrammingStateBeExpression.of(BeExpression.pass), java.toBeExpression)
    val interactions = List(ProgrammingExercise.free("regular").interactionFormat.stateSerializer,
      ProgrammingExercise.java("java").interactionFormat.stateSerializer)
    drafts.foreach { state =>
      assertEquals(readBinary[ProgrammingState](writeBinary(state)), state)
      assertEquals(serializer.deserialize(serializer.serialize(state)), state)
      interactions.foreach { interaction =>
        assertEquals(interaction.serialize(state), write[ProgrammingState](state), "both programming interactions use the implicit state codec")
        assertEquals(interaction.deserialize(interaction.serialize(state)), state)
      }
    }
    assertEquals(serializer.deserialize(serializer.serialize(java.toBeExpression)).toBeExpression.turtleCommandExecutionInfo.completedCommands,
      java.toBeExpression.turtleCommandExecutionInfo.completedCommands)
  }

  test("Snap's meta information has its own codec, by persisted names") {
    val all: Seq[ProgrammingStateMetaInformation] = Seq(
      SnapStateMetaInformation(Set.empty, Map("main.count" -> VariableConfig(it.evadid.vm.naming.BeEntityName.fromCodeString("count"),
        it.evadid.vm.types.BeDataType.Int, VariablePosition.StaticOf(it.evadid.vm.naming.BeEntityName.fromCodeString("Main")))),
        Map("main.twice" -> FunctionConfig(Map("n" -> it.evadid.vm.types.BeDataType.Int), Some(it.evadid.vm.types.BeDataType.Int)))))
    all.foreach(meta => assertEquals(upickle.default.read[ProgrammingStateMetaInformation](upickle.default.write(meta)), meta))
    assertEquals(all.map(meta => upickle.default.writeJs(meta).obj("$type").str),
      Seq("SnapStateMetaInformation"))
    Seq(VariablePosition.Program, VariablePosition.LocalOf(it.evadid.vm.naming.BeEntityName.fromCodeString("main")))
      .foreach(position => assertEquals(upickle.default.read[VariablePosition](upickle.default.write(position)), position))
  }

  test("Java and Python answers as the version deployed for the GdP course wrote them keep their program text") {
    val source = "public class Drawing {\n  static void square(int side) {\n    Turtle.forward(side);\n  }\n\n  public static void main(String[] args) {\n    square(25);\n  }\n}"
    val java = serializer.deserialize(s"""{"$$type": "JavaStructured", "value": {"$$type": "ProgrammingStateJavaStructured", "definedClasses": [[{"$$type": "BeEntityNamePartsBased", "languageMapWithPartsString": [["AllLanguages", "Drawing"]]}, ${ujson.Str(source).render()}]], "usesDependencies": ["Turtle"]}}""")
    java match {
      // Held unconverted: the conversion reads its text, which the current construction structures.
      case pseudo @ PseudoProgrammingState(_: GdpDeployedData.DeployedAnswer, _) =>
        val written = serializer.serialize(pseudo)
        assert(written.startsWith("{\"$type\":\"Pseudo\"") && !written.contains("usesDependencies"), written)
        assertEquals(serializer.deserialize(written), pseudo)
        pseudo.converted.orThrow.state match {
          case state: ProgrammingStateTextBased =>
            assertEquals(state.moduleTexts, Vector(source))
            assertEquals(state.availableDependencies, Set(KnownDependencies.turtle))
            assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(25.0))
          case other => fail(s"expected a Java state, converted $other")
        }
      case other => fail(s"expected a deployed answer, read $other")
    }
    val read = serializer.deserialize("""{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[],"mainScript":"forward(1)","usesDependencies":["Turtle"]}}""")
    assertEquals(ProgrammingState.readable(read), ProgrammingState.fromRaw("forward(1)", Python, Set(KnownDependencies.turtle)))
  }

  // Exercises supply a program's libraries, so a name the registry no longer holds is left out; feedback recorded for
  // the answer as written still finds it.
  test("a program naming a withdrawn library reads without it and keeps its recorded feedback") {
    import it.evadid.workbook.abstractions.InteractionFormat
    import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus}
    import it.evadid.workbook.history.{InteractionHistory, InteractionState}
    import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
    import it.evadid.workbook.sync.UpdateImportance
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    val format = InteractionFormat.TurtleRecreateShapeInteractionFormat
    val grader = ProgrammingUnitTestGrader("draws", "assert True")
    val time = java.time.Instant.parse("2026-12-07T12:00:00Z")
    val history = InteractionHistory.empty(format).addState(InteractionState(rawJava, UpdateImportance.MAJOR, time))
      .addGrading(GradingResult(grader, rawJava, GradingStatus.Correct, None, None, time))
    val written = ujson.read(InteractionHistoryJson.fromHistory(format, history).serialized)
    val answer = written("historyJson")("events")("values").arr.find(_.obj.contains("newState")).get("newState")
    val currentKey = InteractionFormat.referenceOf(format, rawJava).fingerprint
    answer("value")("dependencies") = ujson.Arr("Turtle", "WorkbookMath")
    val writtenKey = it.evadid.core.util.crypto.ContentIdentity.key(answer)
    val read = InteractionHistoryJson.deserialize(written.render().replace(currentKey, writtenKey)).typedAs(format)
    assertEquals(read.latestAnswer.map(_.value), Some(rawJava))
    assertEquals(read.gradingForState(Seq(grader), rawJava).graderResultMap(grader).gradingStatus, GradingStatus.Correct)
  }

  test("unreadable data still fails, in neither schema, instead of substituting another answer") {
    List("not JSON", "{\"$type\":\"unknown\"}").foreach(source => intercept[Exception](serializer.deserialize(source)))
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"definedClasses":[]}}"""))
  }

  test("schemas the deployed version never wrote are not read") {
    // Java and Python with meta information and an editor's uncommitted sources, written only between that version and
    // the internal representation.
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"$type":"ProgrammingStateJavaStructured","definedClasses":[[{"$type":"BeEntityNamePartsBased","languageMapWithPartsString":[["AllLanguages","Main"]]},"class Main {\n    public static void main(String[] args) {\n        Turtle.forward(4);\n    }\n}"]],"metaInformation":{"$type":"JavaStateMetaInformation","availableDependencies":["Turtle"],"mainIsModule":true}}}"""))
    intercept[Exception](serializer.deserialize("""{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[],"mainScript":"b = 1","metaInformation":{"$type":"PythonStateMetaInformation","availableDependencies":[]},"uncommitted":{"definedClasses":[],"mainScript":"draft("}}}"""))
  }
}
