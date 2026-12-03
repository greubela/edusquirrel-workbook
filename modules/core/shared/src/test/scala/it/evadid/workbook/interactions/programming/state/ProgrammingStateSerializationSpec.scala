package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingExercise, ProgrammingExerciseFullJava}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.FunSuite

/** States persist with their meta information; states saved before it (with `usesDependencies`) are still read, with
  * the meaning they had: a Java state's entry class stays module code.
  */
class ProgrammingStateSerializationSpec extends FunSuite {
  private val serializer = ProgrammingState.serializer
  private val python = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python)
  private val rawJava = ProgrammingStateJavaStructured.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(1); } }")
  private val moduleJava = rawJava
  private val states: Seq[ProgrammingState] = Seq(rawJava, moduleJava, python, python.toBeExpression, python.toSnapScalaModel)

  /** `state` as the schema before meta information saved it. */
  private def legacy(state: ProgrammingState): String = {
    val json = ujson.read(serializer.serialize(state))
    val value = json("value").obj
    value.remove("metaInformation").foreach(meta => value("usesDependencies") = meta("availableDependencies"))
    value.remove("availableDependencies").foreach(dependencies => value("usesDependencies") = dependencies)
    json.render()
  }

  test("the current schema keeps each state with its meta information") {
    states.foreach(state => assertEquals(serializer.deserialize(serializer.serialize(state)), state))
    assertEquals(rawJava.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
    val saved = ujson.read(serializer.serialize(moduleJava))
    assert(!saved("value")("metaInformation").obj.contains("mainIsModule"))
    assertEquals(saved("value")("metaInformation")("$type").str, "JavaStateMetaInformation")
    assertEquals(ujson.read(serializer.serialize(python))("value")("metaInformation")("$type").str, "PythonStateMetaInformation")
    assert(!serializer.serialize(python.toBeExpression).contains("metaInformation"), "BeExpression carries no meta information")
  }

  test("unfinished drafts, Unicode, line separators and expressions round-trip as JSON, MessagePack and interaction content") {
    import upickle.default.{readBinary, write, writeBinary}
    val xml = ProgrammingState.fromRaw("\n<project name='🐢'><notes>draft &amp; notes</notes><scripts/></project>\r\n", SnapLanguage)
    val java = ProgrammingState.fromRaw("\r\nclass Drawing { public static void main(String[] args) { Turtle.forward(12); } }\t\n", Java)
    List("", " ", "\t\r\n\n  ", "🐢\r\n\u0000").flatMap(code => List(ProgrammingState.fromRaw(code, Python), ProgrammingState.fromRaw(code, Java)))
      .foreach(state => assertEquals(upickle.default.read[ProgrammingState](write(state)), state))
    val drafts: List[ProgrammingState] = List(ProgrammingState.fromRaw("\tdef unfinished(\r\n  ", Python),
      ProgrammingState.fromRaw("\r\npublic class Drawing {\t", Java), xml, xml.toSnapScalaModel,
      ProgrammingStateBeExpression.of(BeExpression.pass), java.toBeExpression)
    val interactions = List(ProgrammingExercise("regular").interactionFormat.stateSerializer,
      ProgrammingExerciseFullJava("java").interactionFormat.stateSerializer)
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

  test("meta information has its own codec, by persisted names") {
    val all: Seq[ProgrammingStateMetaInformation] = Seq(JavaStateMetaInformation(Set(KnownDependencies.turtle)),
      PythonStateMetaInformation(Set(KnownDependencies.system)),
      SnapStateMetaInformation(Set.empty, Map("main.count" -> VariableConfig(it.evadid.vm.naming.BeEntityName.fromCodeString("count"),
        it.evadid.vm.types.BeDataType.Int, VariablePosition.StaticOf(it.evadid.vm.naming.BeEntityName.fromCodeString("Main")))),
        Map("main.twice" -> FunctionConfig(Map("n" -> it.evadid.vm.types.BeDataType.Int), Some(it.evadid.vm.types.BeDataType.Int)))))
    all.foreach(meta => assertEquals(upickle.default.read[ProgrammingStateMetaInformation](upickle.default.write(meta)), meta))
    Seq(VariablePosition.Program, VariablePosition.LocalOf(it.evadid.vm.naming.BeEntityName.fromCodeString("main")))
      .foreach(position => assertEquals(upickle.default.read[VariablePosition](upickle.default.write(position)), position))
  }

  test("states saved before meta information are read with their dependencies") {
    states.foreach { state =>
      val saved = legacy(state)
      val value = ujson.read(saved)("value").obj
      assert(value.contains("usesDependencies") && !value.contains("availableDependencies") && !value.contains("metaInformation"), saved.take(300))
      val read = serializer.deserialize(saved)
      // A Snap state's meta information was its type headers then (LegacyProgrammingStateHistorySpec reads such states).
      if !state.isInstanceOf[ProgrammingStateSnapScalaModel] then assertEquals(read.fingerprint(), state.fingerprint())
      assertEquals(read.availableDependencies, state.availableDependencies)
      assertEquals(read.getClass, state.getClass)
    }
  }

  test("legacy Java and Python states, as that schema wrote them, keep their meaning") {
    val java = serializer.deserialize("""{"$type": "JavaStructured", "value": {"$type": "ProgrammingStateJavaStructured", "definedClasses": [[{"$type": "BeEntityNamePartsBased", "languageMapWithPartsString": [["AllLanguages", "Drawing"]]}, "public class Drawing {\n  static void square(int side) {\n    Turtle.forward(side);\n  }\n\n  public static void main(String[] args) {\n    square(25);\n  }\n}"]], "usesDependencies": ["Turtle"]}}""")
    java match {
      case state: ProgrammingStateJavaStructured =>
        // Read again from its text: the class with the start is global code.
        assertEquals(state.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
        assert(state.toPythonCode.linesIterator.contains("def square(side: int):"), state.toPythonCode)
        assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(25.0))
        // Written again, it has the current schema.
        assert(!serializer.serialize(state).contains("mainIsModule"), serializer.serialize(state))
      case other => fail(s"expected a Java state, read $other")
    }
    val read = serializer.deserialize("""{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[],"mainScript":"forward(1)","usesDependencies":["Turtle"]}}""")
    assertEquals(read, ProgrammingStatePythonStructured(Map.empty, "forward(1)", PythonStateMetaInformation(Set(KnownDependencies.turtle))))
  }

  test("unreadable data still fails, in neither schema, instead of substituting another answer") {
    List("not JSON", "{\"$type\":\"unknown\"}").foreach(source => intercept[Exception](serializer.deserialize(source)))
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"definedClasses":[]}}"""))
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"$type":"ProgrammingStateJavaStructured","definedClasses":[],"usesDependencies":["NoSuchLibrary"],"metaInformation":1}}"""))
  }

  test("Java states saved with mainIsModule are read, and their text read again with the current rules") {
    Seq(true, false).foreach { mainIsModule =>
      val saved = s"""{"$$type":"JavaStructured","value":{"$$type":"ProgrammingStateJavaStructured","definedClasses":[[{"$$type":"BeEntityNamePartsBased","languageMapWithPartsString":[["AllLanguages","Main"]]},"class Main {\\n    public static void main(String[] args) {\\n        Turtle.forward(4);\\n    }\\n}"]],"metaInformation":{"$$type":"JavaStateMetaInformation","availableDependencies":["Turtle"],"mainIsModule":$mainIsModule}}}"""
      serializer.deserialize(saved) match {
        case state: ProgrammingStateJavaStructured =>
          assertEquals(state.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
          assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(4.0))
        case other => fail(s"expected a Java state, read $other")
      }
    }
  }
}
