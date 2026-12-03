package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingExercise, ProgrammingExerciseFullJava}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import munit.FunSuite

/** States persist with their meta information, Java and Python as their internal representation's Layer 0 program.
  * Of the earlier schemas, only answers written by the version deployed for the GdP course are read
  * ([[GdpDeployedData]], `GdpDeployedDataSpec`): from their program text, with the meaning they had.
  */
class ProgrammingStateSerializationSpec extends FunSuite {
  private val serializer = ProgrammingState.serializer
  private val python = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python, KnownDependencies.libraries)
  private val rawJava = ProgrammingStateInternalRepresentation.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(1); } }", Java, Set(KnownDependencies.turtle))
  private val moduleJava = rawJava
  private val states: Seq[ProgrammingState] = Seq(rawJava, moduleJava, python, python.toBeExpression, python.toSnapScalaModel)

  test("the current schema keeps each state with its meta information") {
    states.foreach(state => assertEquals(serializer.deserialize(serializer.serialize(state)), state))
    assertEquals(rawJava.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
    assert(!serializer.serialize(python.toBeExpression).contains("metaInformation"), "BeExpression carries no meta information")
  }

  test("Java and Python states persist their Layer 0 program by explicit names, never their trees") {
    assertEquals(serializer.serialize(ProgrammingState.fromRaw("forward(1)", Python, Set(KnownDependencies.turtle))),
      """{"$type":"InternalRepresentation","value":{"modules":[{"path":"main.py","kind":"python-module","text":"forward(1)"}],"dependencies":["Turtle"]}}""")
    assertEquals(serializer.serialize(rawJava),
      """{"$type":"InternalRepresentation","value":{"modules":[{"path":"main.java","kind":"java-compilation-unit","text":"class Main { public static void main(String[] args) { Turtle.forward(1); } }"}],"dependencies":["Turtle"]}}""")
    val hidden = ProgrammingStateInternalRepresentation.single(Python, "class Box:\n    size = 1", Set.empty,
      it.evadid.vm.conversion.project.ModuleMeta(visibilities = Map("Box.size" -> it.evadid.vm.code.defining.BeVisibility.Package)))
    assertEquals(serializer.deserialize(serializer.serialize(hidden)), hidden, "Python's module meta information survives")
  }

  test("unfinished drafts, Unicode, line separators and expressions round-trip as JSON, MessagePack and interaction content") {
    import upickle.default.{readBinary, write, writeBinary}
    val xml = ProgrammingState.fromRaw("\n<project name='🐢'><notes>draft &amp; notes</notes><scripts/></project>\r\n", SnapLanguage, KnownDependencies.libraries)
    val java = ProgrammingState.fromRaw("\r\nclass Drawing { public static void main(String[] args) { Turtle.forward(12); } }\t\n", Java, KnownDependencies.libraries)
    List("", " ", "\t\r\n\n  ", "🐢\r\n\u0000").flatMap(code => List(ProgrammingState.fromRaw(code, Python, KnownDependencies.libraries), ProgrammingState.fromRaw(code, Java, KnownDependencies.libraries)))
      .foreach(state => assertEquals(upickle.default.read[ProgrammingState](write(state)), state))
    val drafts: List[ProgrammingState] = List(ProgrammingState.fromRaw("\tdef unfinished(\r\n  ", Python, KnownDependencies.libraries),
      ProgrammingState.fromRaw("\r\npublic class Drawing {\t", Java, KnownDependencies.libraries), xml, xml.toSnapScalaModel,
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
    assertEquals(all.map(meta => upickle.default.writeJs(meta).obj("$type").str),
      Seq("JavaStateMetaInformation", "PythonStateMetaInformation", "SnapStateMetaInformation"))
    Seq(VariablePosition.Program, VariablePosition.LocalOf(it.evadid.vm.naming.BeEntityName.fromCodeString("main")))
      .foreach(position => assertEquals(upickle.default.read[VariablePosition](upickle.default.write(position)), position))
  }

  test("Java and Python answers as the version deployed for the GdP course wrote them keep their program text") {
    val source = "public class Drawing {\n  static void square(int side) {\n    Turtle.forward(side);\n  }\n\n  public static void main(String[] args) {\n    square(25);\n  }\n}"
    val java = serializer.deserialize(s"""{"$$type": "JavaStructured", "value": {"$$type": "ProgrammingStateJavaStructured", "definedClasses": [[{"$$type": "BeEntityNamePartsBased", "languageMapWithPartsString": [["AllLanguages", "Drawing"]]}, ${ujson.Str(source).render()}]], "usesDependencies": ["Turtle"]}}""")
    java match {
      case state: ProgrammingStateInternalRepresentation =>
        // Read again from its text, which the current construction structures.
        assertEquals(state.text, source)
        assertEquals(state.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
        assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(25.0))
        // Written again, it has the current schema.
        assert(serializer.serialize(state).startsWith("{\"$type\":\"InternalRepresentation\""), serializer.serialize(state))
      case other => fail(s"expected a Java state, read $other")
    }
    val read = serializer.deserialize("""{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[],"mainScript":"forward(1)","usesDependencies":["Turtle"]}}""")
    assertEquals(read, ProgrammingState.fromRaw("forward(1)", Python, Set(KnownDependencies.turtle)))
  }

  test("unreadable data still fails, in neither schema, instead of substituting another answer") {
    List("not JSON", "{\"$type\":\"unknown\"}").foreach(source => intercept[Exception](serializer.deserialize(source)))
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"definedClasses":[]}}"""))
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"$type":"ProgrammingStateJavaStructured","definedClasses":[],"usesDependencies":["NoSuchLibrary"]}}"""))
  }

  test("schemas the deployed version never wrote are not read") {
    // Java and Python with meta information and an editor's uncommitted sources, written only between that version and
    // the internal representation.
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"$type":"ProgrammingStateJavaStructured","definedClasses":[[{"$type":"BeEntityNamePartsBased","languageMapWithPartsString":[["AllLanguages","Main"]]},"class Main {\n    public static void main(String[] args) {\n        Turtle.forward(4);\n    }\n}"]],"metaInformation":{"$type":"JavaStateMetaInformation","availableDependencies":["Turtle"],"mainIsModule":true}}}"""))
    intercept[Exception](serializer.deserialize("""{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[],"mainScript":"b = 1","metaInformation":{"$type":"PythonStateMetaInformation","availableDependencies":[]},"uncommitted":{"definedClasses":[],"mainScript":"draft("}}}"""))
  }
}
