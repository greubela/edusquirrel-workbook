package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingExercise, ProgrammingExerciseFullJava}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import munit.FunSuite

/** States persist with their meta information, Java and Python as their internal representation's Layer 0 program;
  * Java and Python states of the earlier schemas (with `usesDependencies`, or with `metaInformation` and `uncommitted`
  * sources) are still read from their program text, with the meaning they had: a Java state's entry class stays module
  * code.
  */
class ProgrammingStateSerializationSpec extends FunSuite {
  private val serializer = ProgrammingState.serializer
  private val python = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python, KnownDependencies.libraries)
  private val rawJava = ProgrammingStateInternalRepresentation.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(1); } }", Java, Set(KnownDependencies.turtle))
  private val moduleJava = rawJava
  private val states: Seq[ProgrammingState] = Seq(rawJava, moduleJava, python, python.toBeExpression, python.toSnapScalaModel)

  /** `state` as an earlier schema saved it: Java and Python states as their classes (and module code) with
    * `usesDependencies`, or with `metaInformation` (`metaSchema`).
    */
  private def legacy(state: ProgrammingState, metaSchema: Boolean = false): String = state match {
    case text: ProgrammingStateInternalRepresentation =>
      val name = if text.associatedLanguage == Java then "JavaStructured" else "PythonStructured"
      val value = ujson.Obj("$type" -> s"ProgrammingState$name",
        "definedClasses" -> ujson.Arr.from(text.definedClasses.map((key, code) => ujson.Arr(upickle.default.writeJs(key), code))))
      if text.associatedLanguage == Python then value("mainScript") = text.mainScript
      if metaSchema then value("metaInformation") = upickle.default.writeJs[ProgrammingStateMetaInformation](text.metaInformation)
      else value("usesDependencies") = upickle.default.writeJs(text.availableDependencies)
      ujson.Obj("$type" -> name, "value" -> value).render()
    case other =>
      val json = ujson.read(serializer.serialize(other))
      val value = json("value").obj
      value.remove("metaInformation").foreach(meta => value("usesDependencies") = meta("availableDependencies"))
      value.remove("availableDependencies").foreach(dependencies => value("usesDependencies") = dependencies)
      json.render()
  }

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
    val drafted = hidden.withEdited(hidden.withOwners(Vector(it.evadid.vm.naming.BeEntityName.fromCodeString("Box") -> "class Box:\n    size = 2")))
    assert(drafted.uncommitted.nonEmpty)
    assertEquals(serializer.deserialize(serializer.serialize(drafted)), hidden, "uncommitted drafts are not saved")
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
    Seq(VariablePosition.Program, VariablePosition.LocalOf(it.evadid.vm.naming.BeEntityName.fromCodeString("main")))
      .foreach(position => assertEquals(upickle.default.read[VariablePosition](upickle.default.write(position)), position))
  }

  test("states saved before meta information, and before the internal representation, are read with their dependencies") {
    states.flatMap(state => Seq(state -> legacy(state)) ++ Option.when(state.isInstanceOf[ProgrammingStateInternalRepresentation])(
      state -> legacy(state, metaSchema = true)).toSeq).foreach { (state, saved) =>
      if !saved.contains("metaInformation") then {
        val value = ujson.read(saved)("value").obj
        assert(value.contains("usesDependencies") && !value.contains("availableDependencies"), saved.take(300))
      }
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
      case state: ProgrammingStateInternalRepresentation =>
        // Read again from its text: the class with the start is global code.
        assertEquals(state.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
        assert(state.toPythonCode.linesIterator.contains("def square(side: int):"), state.toPythonCode)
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
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"$type":"ProgrammingStateJavaStructured","definedClasses":[],"usesDependencies":["NoSuchLibrary"],"metaInformation":1}}"""))
  }

  test("Java states saved with mainIsModule are read, and their text read again with the current rules") {
    Seq(true, false).foreach { mainIsModule =>
      val saved = s"""{"$$type":"JavaStructured","value":{"$$type":"ProgrammingStateJavaStructured","definedClasses":[[{"$$type":"BeEntityNamePartsBased","languageMapWithPartsString":[["AllLanguages","Main"]]},"class Main {\\n    public static void main(String[] args) {\\n        Turtle.forward(4);\\n    }\\n}"]],"metaInformation":{"$$type":"JavaStateMetaInformation","availableDependencies":["Turtle"],"mainIsModule":$mainIsModule}}}"""
      serializer.deserialize(saved) match {
        case state: ProgrammingStateInternalRepresentation =>
          assertEquals(state.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle)))
          assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(4.0))
        case other => fail(s"expected a Java state, read $other")
      }
    }
  }

  test("Java and Python states of the meta information schema are read from their committed text; drafts are dropped") {
    val saved = """{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[[{"$type":"BeEntityNamePartsBased","languageMapWithPartsString":[["AllLanguages","Box"]]},"class Box:\n    size = 1"]],"mainScript":"import math\n\nb = Box()","metaInformation":{"$type":"PythonStateMetaInformation","availableDependencies":[],"visibilities":{"Box.size":"Package"}},"uncommitted":{"definedClasses":[],"mainScript":"draft("}}}"""
    serializer.deserialize(saved) match {
      case state: ProgrammingStateInternalRepresentation =>
        assertEquals(state.text, "import math\n\nclass Box:\n    size = 1\n\nb = Box()", "imports first, then classes, then module code")
        assertEquals(state.metaInformation.asInstanceOf[PythonStateMetaInformation].visibilities, Map("Box.size" -> it.evadid.vm.code.defining.BeVisibility.Package))
        assertEquals(state.uncommitted, None)
      case other => fail(s"expected a Python state, read $other")
    }
  }
}
