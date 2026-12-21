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

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  private def time[A](f: => A): (A, Double) = {
    val t = System.nanoTime();
    val a = f; (a, (System.nanoTime() - t) / 1e6)
  }

  test("bench") {
    val rec = Data.record(5000)
    val text = write(rec)
    assertEquals(writeToString(rec), text)
    val variants: Seq[(String, String => Record, Record => String)] = Seq(
      ("upickle", s => read[Record](s), r => write(r)),
      ("jsoniter", s => readFromString[Record](s), r => writeToString(r)))
    variants.foreach { (name, decode, encode) =>
      val runs = (1 to 25).map { _ => val (d, r) = time(decode(text));
        val (_, w) = time(encode(d)); (r, w)
      }.drop(10)
      println(f"JVM $name%-10s read ${runs.map(_._1).sorted.apply(7)}%6.1f ms  write ${runs.map(_._2).sorted.apply(7)}%6.1f ms")
    }
  }
}
