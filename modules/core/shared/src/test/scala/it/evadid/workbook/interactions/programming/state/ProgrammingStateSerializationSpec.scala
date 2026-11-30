package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.FunSuite

/** States persist with their meta information; states saved before it (with `usesDependencies`) are still read. */
class ProgrammingStateSerializationSpec extends FunSuite {
  private val serializer = ProgrammingState.serializer
  private val python = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python)
  private val states: Seq[ProgrammingState] = Seq(
    ProgrammingState.fromRaw("class Main { public static void main(String[] args) { Turtle.forward(1); } }", Java),
    python, python.toBeExpression, python.toSnapScalaModel)

  /** `state` as the schema before meta information saved it. */
  private def legacy(state: ProgrammingState): String = {
    val json = ujson.read(serializer.serialize(state))
    val value = json("value").obj
    value.remove("metaInformation").foreach(meta => value("usesDependencies") = meta("availableDependencies"))
    value.remove("availableDependencies").foreach(dependencies => value("usesDependencies") = dependencies)
    json.render()
  }

  test("the current schema keeps each state with its meta information") {
    states.foreach(state => assertEquals(serializer.deserialize(serializer.serialize(state)).fingerprint(), state.fingerprint()))
    val java = serializer.deserialize(serializer.serialize(states.head))
    assertEquals(java.asInstanceOf[ProgrammingStateJavaStructured].metaInformation,
      JavaStateMetaInformation(Set(KnownDependencies.turtle), mainIsModule = true))
    assert(serializer.serialize(states.head).contains("\"metaInformation\""))
  }

  test("states saved before meta information are read with their dependencies") {
    states.foreach { state =>
      val saved = legacy(state)
      assert(saved.contains("usesDependencies") && !saved.contains("availableDependencies"), saved.take(300))
      val read = serializer.deserialize(saved)
      assertEquals(read.fingerprint(), state.fingerprint())
      assertEquals(read.availableDependencies, state.availableDependencies)
      assertEquals(read.getClass, state.getClass)
    }
  }

  test("unreadable data still fails") {
    intercept[Exception](serializer.deserialize("""{"$type":"JavaStructured","value":{"definedClasses":[]}}"""))
  }
}
