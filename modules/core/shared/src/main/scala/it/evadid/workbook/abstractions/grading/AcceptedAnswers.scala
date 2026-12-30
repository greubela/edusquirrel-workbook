package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.number.{MeasureUnit, ReadNumber}
import it.evadid.core.util.error.SerializedException
import upickle.default.*

/** One accepted answer to a free answer (table cells, checked texts): a spelling or a number. */
enum AcceptedAnswer {
  /** The answer spelled so, ignoring surrounding whitespace; letter case counts. */
  case Spelling(text: String)

  /** A number within `tolerance` of `value`, as [[ReadNumber]] reads it, in `unit` where one is given (an answer in
    * another unit of the same quantity is converted, one of another quantity counts as written in `unit`). */
  case Number(value: BigDecimal, tolerance: BigDecimal = 0, unit: Option[MeasureUnit] = None)

  /** Whether this names an answer at all: a spelling that is not blank, or any number. */
  def isGiven: Boolean = this match {
    case Spelling(text) => text.trim.nonEmpty
    case _: Number => true
  }

  def accepts(answer: String): Boolean = this match {
    case Spelling(text) => text.trim == answer.trim
    case Number(value, tolerance, unit) =>
      ReadNumber.parse(answer).exists(read => (unit.fold(read.value)(read.in) - value).abs <= tolerance)
  }
}

object AcceptedAnswer {
  def spellings(texts: String*): Seq[AcceptedAnswer] = texts.map(Spelling(_))

  /** A spelling is saved as its bare text, as every accepted answer was before numbers existed, so saved workbooks read
    * unchanged; a number as `{"number": "2.4", "tolerance": "0.5", "unit": "kWh"}`. */
  given ReadWriter[AcceptedAnswer] = readwriter[ujson.Value].bimap[AcceptedAnswer](
    {
      case Spelling(text) => ujson.Str(text)
      case Number(value, tolerance, unit) => ujson.Obj.from(List("number" -> ujson.Str(value.toString)) ++
        Option.when(tolerance != 0)("tolerance" -> ujson.Str(tolerance.toString)) ++ unit.map(u => "unit" -> ujson.Str(u.symbol)))
    },
    {
      case ujson.Str(text) => Spelling(text)
      case json: ujson.Obj => Number(BigDecimal(json("number").str), json.value.get("tolerance").fold(BigDecimal(0))(t => BigDecimal(t.str)),
        json.value.get("unit").map(u => MeasureUnit.parse(u.str).getOrElse(throw SerializedException(s"Unknown unit ${u.str}"))))
      case other => throw SerializedException(s"Not an accepted answer: $other")
    })

  /** A grader's identity with each spelling in it written as its bare text: the identity graders had when accepted
    * answers were texts, so the results saved for them stay theirs ([[WorkbookInteractionGrader.identityContent]]). */
  def withSpellingsAsTexts(identity: ujson.Value): ujson.Value = identity match {
    case json: ujson.Obj if json.value.get("constructor").contains(ujson.Str("Spelling")) => json("parameters")("text")
    case json: ujson.Obj => ujson.Obj.from(json.value.map((name, value) => name -> withSpellingsAsTexts(value)))
    case json: ujson.Arr => ujson.Arr.from(json.value.map(withSpellingsAsTexts))
    case other => other
  }
}

/** The one rule for free answers checked against accepted answers: an answer is accepted when one of them accepts it. */
object AcceptedAnswers {
  def accepts(expected: Seq[AcceptedAnswer], value: String): Boolean = expected.exists(_.accepts(value))

  /** Whether a number is among the accepted answers, so that the field shows how it reads a number. */
  def expectsNumber(expected: Seq[AcceptedAnswer]): Boolean = expected.exists(_.isInstanceOf[AcceptedAnswer.Number])
}
