package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import upickle.default.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*

class ProgrammingStateSerializationSpec extends FunSuite {
  test("current programming states round-trip as JSON, MessagePack and interaction content") {
    val xml = ProgrammingState.fromRaw("\n<project name='🐢'><notes>draft &amp; notes</notes><scripts/></project>\r\n", SnapLanguage)
    val states: List[ProgrammingState] = List(
      ProgrammingState.fromRaw("\tdef unfinished(\r\n  ", Python),
      ProgrammingState.fromRaw("\r\npublic class Drawing {\t", Java), xml,
      xml.toSnapScalaModel, ProgrammingStateBeExpression.of(BeExpression.pass))
    val interaction = ProgrammingExercise("current-codec")
    states.foreach { state =>
      assertEquals(read[ProgrammingState](write(state)), state)
      assertEquals(readBinary[ProgrammingState](writeBinary(state)), state)
      val restored = interaction.interactionFormat.stateSerializer.deserialize(interaction.interactionFormat.stateSerializer.serialize(state))
      assertEquals(restored, state)
      assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state)), state)
      assertEquals(restored.fingerprint(), state.fingerprint())
    }
  }
  test("empty source, Unicode, line separators and opaque strings stay content") {
    List("", " ", "\t\r\n\n  ", "🐢\r\n\u0000").foreach { code =>
      val states: List[ProgrammingState] = List(ProgrammingState.fromRaw(code, Python), ProgrammingState.fromRaw(code, Java))
      states.foreach(state => assertEquals(read[ProgrammingState](write(state)), state))
    }
  }
  test("Java expressions serialize their neutral tree and recover executable semantics") {
    val java = ProgrammingState.fromRaw("\r\nclass Drawing { public static void main(String[] args) { Turtle.forward(12); } }\t\n", Java)
    val expression = java.toBeExpression
    val restored = read[ProgrammingState](write[ProgrammingState](expression))
    assert(restored.isInstanceOf[ProgrammingStateBeExpression])
    assertEquals(restored.toJavaStructured, expression.toJavaStructured)
    assertEquals(restored.fingerprint(), expression.fingerprint())
    assertEquals(restored.toBeExpression.turtleCommandExecutionInfo.completedCommands, expression.turtleCommandExecutionInfo.completedCommands)
    val binary = readBinary[ProgrammingState](writeBinary[ProgrammingState](expression))
    assertEquals(binary.toJavaStructured, expression.toJavaStructured)
  }
  test("both programming interactions use the current implicit state codec") {
    val state = ProgrammingState.fromRaw("\nclass Drawing {\r\n", Java)
    List(ProgrammingExercise("regular").interactionFormat.stateSerializer,
      ProgrammingExerciseFullJava("java").interactionFormat.stateSerializer).foreach { serializer =>
      assertEquals(serializer.serialize(state), write[ProgrammingState](state))
      assertEquals(serializer.deserialize(serializer.serialize(state)), state)
    }
  }
  test("malformed current payloads fail explicitly instead of substituting another answer") {
    List("not JSON", "{\"$type\":\"unknown\"}").foreach { source =>
      intercept[Exception](ProgrammingState.serializer.deserialize(source))
    }
  }
}
