package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.FunSuite

/** States persist with their meta information; states saved before it (with `usesDependencies`) are still read, with
  * the meaning they had: a Java state's entry class stays module code.
  */
class ProgrammingStateSerializationSpec extends FunSuite {
  private val serializer = ProgrammingState.serializer
  private val python = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python)
  private val rawJava = ProgrammingStateJavaStructured.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(1); } }")
  private val moduleJava = rawJava.withMetaInformation(rawJava.metaInformation.copy(mainIsModule = true))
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
    assertEquals(rawJava.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle), mainIsModule = false))
    val saved = ujson.read(serializer.serialize(moduleJava))
    assertEquals(saved("value")("metaInformation")("mainIsModule").bool, true)
    assertEquals(saved("value")("metaInformation")("$type").str, "JavaStateMetaInformation")
    assertEquals(ujson.read(serializer.serialize(python))("value")("metaInformation")("$type").str, "PythonStateMetaInformation")
    assert(!serializer.serialize(python.toBeExpression).contains("metaInformation"), "BeExpression carries no meta information")
  }

  test("meta information has its own codec, by persisted names") {
    val all: Seq[ProgrammingStateMetaInformation] = Seq(JavaStateMetaInformation(Set(KnownDependencies.turtle), mainIsModule = true),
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
        // That schema read every entry class as module code: the program keeps Python's module form.
        assertEquals(state.metaInformation, JavaStateMetaInformation(Set(KnownDependencies.turtle), mainIsModule = true))
        assert(state.toPythonCode.linesIterator.contains("def square(side: int):"), state.toPythonCode)
        assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(25.0))
        // Written again, it has the current schema.
        assert(serializer.serialize(state).contains("\"mainIsModule\":true"), serializer.serialize(state))
      case other => fail(s"expected a Java state, read $other")
    }
    val read = serializer.deserialize("""{"$type":"PythonStructured","value":{"$type":"ProgrammingStatePythonStructured","definedClasses":[],"mainScript":"forward(1)","usesDependencies":["Turtle"]}}""")
    assertEquals(read, ProgrammingStatePythonStructured(Map.empty, "forward(1)", PythonStateMetaInformation(Set(KnownDependencies.turtle))))
  }

  test("unreadable data still fails, in neither schema") {
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"definedClasses":[]}}"""))
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"$type":"ProgrammingStateJavaStructured","definedClasses":[],"usesDependencies":["NoSuchLibrary"],"metaInformation":1}}"""))
  }
}
