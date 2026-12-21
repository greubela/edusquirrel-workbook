package it.evadid.bench

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.*
import upickle.default.*

object Model {
  case class Module(name: String, text: String) derives ReadWriter

  sealed trait Answer derives ReadWriter

  case class TextBased(modules: List[Module], language: String, dependencies: List[String]) extends Answer

  case class Blocks(xml: String) extends Answer

  sealed trait Event derives ReadWriter

  case class AnswerChangedEvent(newState: Answer, timestamp: String, updateImportance: String, eventId: String) extends Event

  case class GradingEvent(state: String, points: Int, comment: Option[String], timestamp: String, eventId: String) extends Event

  case class Events(values: List[Event]) derives ReadWriter

  case class Record(format: String, events: Events) derives ReadWriter

  given JsonValueCodec[Record] = JsonCodecMaker.make(CodecMakerConfig.withDiscriminatorFieldName(Some("$type")).withTransientNone(false))
}

object Data {

  import Model.*

  def record(n: Int): Record = Record("TurtleRecreateShapeInteractionFormat", Events((0 until n).toList.map { i =>
    if i % 5 == 4 then GradingEvent(f"ref-$i%08d", i % 7, Option.when(i % 2 == 0)(s"Gut gemacht → Versuch $i"), s"2026-01-01T08:00:${i % 60}.000000000Z", f"30000000-0000-4000-8000-$i%012d")
    else AnswerChangedEvent(TextBased(List(Module("main.py", "from turtle import *\n" + (0 until 10 + i % 40).map(k => s"x$k = $i*$k  # Zeile $k Version $i \"ä\"").mkString("\n"))),
      "Python", List("Turtle")), s"2026-01-01T08:00:${i % 60}.000000000Z", if i % 3 == 0 then "MAJOR" else "MINOR", f"30000000-0000-4000-8000-$i%012d")
  }))
}

class SerializationBenchSpec extends munit.FunSuite {

  import Model.{*, given}
  import scala.scalajs.js
  import it.evadid.core.util.io.JsonText

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def time[A](f: => A): (A, Double) = {
    val t = js.Date.now();
    val a = f; (a, js.Date.now() - t)
  }

  private def texts(r: Record): Seq[String] = r.events.values.collect { case AnswerChangedEvent(TextBased(ms, _, _), _, _, _) => ms.head.text }

  test("bench") {
    val rec = Data.record(5000)
    val text = write(rec)
    val jt = writeToString(rec);
    val d = jt.zip(text).indexWhere(_ != _);
    if d >= 0 then {
      println("UP: " + text.slice(d - 150, d + 80)); println("JI: " + jt.slice(d - 150, d + 80))
    }
    assertEquals(jt, text, "jsoniter writes the same text")
    println(s"record ${text.length / 1024} KB")
    val variants: Seq[(String, String => Record, Record => String)] = Seq(
      ("upickle", s => read[Record](s), r => write(r)),
      ("upickle+native", s => read[Record](JsonText.read(s)), r => JsonText.write(writeJs(r))),
      ("jsoniter", s => readFromString[Record](s), r => writeToString(r)))
    val results = variants.map { (name, decode, encode) =>
      val runs = (1 to 7).map { _ =>
        val fresh = text.substring(0, text.length - 1) + "}" // a new string each run
        val (decoded, readMs) = time(decode(fresh))
        assertEquals(decoded, rec)
        val (_, touchMs) = time(texts(decoded).foreach(s => js.JSON.stringify(s)))
        val (out, writeMs) = time(encode(decoded))
        assertEquals(out, text)
        val (_, copyMs) = time(js.JSON.stringify(out).length)
        (readMs, touchMs, writeMs, copyMs)
      }.drop(2)

      def med(f: ((Double, Double, Double, Double)) => Double) = runs.map(f).sorted.apply(runs.size / 2)

      f"$name%-16s read ${med(_._1)}%6.0f ms  first touch of strings ${med(_._2)}%5.0f ms  write ${med(_._3)}%6.0f ms  copy of written text ${med(_._4)}%5.0f ms"
    }
    results.foreach(println)
  }
}
