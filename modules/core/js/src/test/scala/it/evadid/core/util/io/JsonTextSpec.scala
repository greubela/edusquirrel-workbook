package it.evadid.core.util.io

import it.evadid.core.util.io.serializer.DefaultSerializer
import it.evadid.workbook.history.InteractionHistory
import java.time.Instant
import munit.FunSuite

/** The browser reads and writes JSON text with the engine's JSON; values and texts must stay those of upickle and
  * ujson, since stored records are decoded from them, compared and joined as text.
  */
class JsonTextSpec extends FunSuite {
  private def written(json: ujson.Value)(using munit.Location): Unit = assertEquals(JsonText.render(json), ujson.write(json))

  /** The same value, with its keys in the same order: ujson compares objects ignoring their order. */
  private def read(text: String)(using munit.Location): Unit = {
    val value = JsonText.parse(text)
    assertEquals(value, ujson.read(text))
    assertEquals(ujson.write(value), ujson.write(ujson.read(text)))
  }

  private val values = ujson.Obj("b" -> 1, "1" -> ujson.Arr(), "a" -> ujson.Obj(), "0" -> ujson.Null, "\"k\n" -> true, "" -> false,
    "n" -> ujson.Arr(0, -0.0, 1.5, -2, 1e21, 1e-7, 123456789012L.toDouble, 0.1 + 0.2, Double.MaxValue, Double.MinPositiveValue))

  private val event = ujson.Obj("$type" -> "AnswerChangedEvent", "eventId" -> "30000000-0000-4000-8000-000000000011",
    "newState" -> ujson.Obj("value" -> ujson.Obj("modules" -> ujson.Arr(ujson.Obj("name" -> "main.py",
      "text" -> "from turtle import *\n\tprint(\"Grüße → \\\\ \u0007 {\\\"1\\\": 2}\")\r\n")))),
    "timestamp" -> "2026-01-01T08:00:00.000000000Z", "updateImportance" -> "MINOR", "nested" -> ujson.Arr(ujson.Arr(), ujson.Arr(1, ujson.Arr(2))))

  test("every UTF-16 code unit, alone and between others, is written as ujson writes it") {
    (0 to 0xFFFF).grouped(512).foreach { units =>
      units.foreach(unit => written(ujson.Str(s"a${unit.toChar}b")))
      written(ujson.Str(units.map(_.toChar).mkString))
    }
  }

  test("surrogate pairs and lone surrogates at either end are written as ujson writes them") {
    Seq("\uD83D\uDE00", "x\uD83D\uDE00y", "\uD83D", "\uDE00", "a\uD83D", "\uDE00a", "\uDE00\uD83D", "\uD83D\uD83D\uDE00")
      .foreach(text => written(ujson.Str(text)))
  }

  test("objects keep their key order, also of keys that read as numbers, and numbers are written as ujson writes them") {
    written(values)
    written(event)
  }

  test("every UTF-16 code unit, escaped or not, is read as ujson reads it") {
    (0 to 0xFFFF).grouped(512).foreach { units =>
      read(units.map(unit => f"\"\\u$unit%04x\"").mkString("[", ",", "]"))
      read(ujson.write(ujson.Str(units.map(_.toChar).mkString)))
    }
    read("[\"\\ud83d\\ude00\", \"\\uD83D\", \"\\/\\b\\f\\n\\r\\t\\\"\\\\\"]")
  }

  test("values, numbers and key order, also of keys that read as numbers, are read as ujson reads them") {
    read(ujson.write(values))
    read(ujson.write(event))
    read(" { \"z\" : [ 1 , 2.50 , -0 , 1E3 , 12345678901234567890 , 0.1e-2 ] , \"a\" : null , \"b\" : { } } ")
    read("""{"b":{"2":1,"1":2},"a":"\"1\": in a string"}""")
    read("\"plain\"")
    read("17")
  }

  test("malformed text fails as with ujson") {
    Seq("", "{", "[1,]", "{\"a\":1,}", "'a'", "NaN", "[1] 2", "{\"a\" 1}").foreach { text =>
      val expected = intercept[Exception](ujson.read(text))
      assertEquals(intercept[Exception](JsonText.parse(text)).getClass, expected.getClass, text)
    }
  }

  test("trees are written indented as ujson writes them") {
    val json = ujson.Obj("b" -> ujson.Arr(1, "x\uD800", ujson.Null), "1" -> ujson.Obj(), "a" -> ujson.Arr())
    Seq(0, 2, 4).foreach(indent => assertEquals(JsonText.render(json, indent), ujson.write(json, indent), indent))
  }

  test("typed values are written and read as upickle writes and reads them") {
    import it.evadid.core.datastructures.language.AppLanguage.Python
    import it.evadid.vm.conversion.dependencies.KnownDependencies
    import it.evadid.workbook.abstractions.InteractionFormat
    import it.evadid.workbook.history.events.AnswerChangedEvent
    import it.evadid.vm.state.ProgrammingState
    import it.evadid.workbook.sync.UpdateImportance
    import upickle.default.{ReadWriter, write as upickleWrite}

    def same[T: ReadWriter](value: T)(using munit.Location): Unit = {
      val text = upickleWrite(value)
      assertEquals(JsonText.write(value), text)
      assertEquals(upickleWrite(JsonText.read[T](text)), text)
      assertEquals(JsonText.write(value, indent = 2), upickleWrite(value, indent = 2))
    }

    same(Seq(0L, -1L, Long.MaxValue, Long.MinValue, 9007199254740993L))
    same(Seq(0.1f, 1.5f, Float.MaxValue, -0.0f))
    same(Seq(0.1, 1.0, -0.0, 1e21, 1e-7, Double.MaxValue, Double.MinPositiveValue))
    same(Seq(BigDecimal("12345678901234567890.123456789"), BigDecimal(0)))
    same(Seq(BigInt("123456789012345678901234567890")))
    same(Seq('a', '\u0000', '"'))
    same(Seq[Byte](0, -128, 127))
    same(Map(2 -> "zwei", 1 -> "eins"))
    same(Map("2" -> 2, "1" -> 1, "b" -> 3))
    same(Seq(Option.empty[String], Some("x"), Some("\uD83D")))
    same(Instant.parse("2026-01-01T08:00:00.123456789Z"))(using DefaultSerializer.instantReadWriter)
    val format = InteractionFormat.TurtleRecreateShapeInteractionFormat
    val history = InteractionHistory.empty(format).addEvent(AnswerChangedEvent[format.type](ProgrammingState.fromRaw(
      "from turtle import *\nforward(100) # Grüße → \"ok\"", Python, Set(KnownDependencies.turtle)),
      Instant.parse("2026-01-01T08:00:00Z"), UpdateImportance.MINOR))
    same(history)(using InteractionFormat.codecsFor(format).historyReadWriter)
  }
}
