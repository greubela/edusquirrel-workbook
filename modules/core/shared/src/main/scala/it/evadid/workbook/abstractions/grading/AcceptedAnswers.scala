package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.number.{MeasureUnit, NumberBound, NumberMode, NumberUnit, ReadNumber}
import it.evadid.core.util.error.SerializedException
import upickle.default.*

/** One accepted answer to a free answer (table cells, checked texts): a spelling or a number. */
enum AcceptedAnswer {
  /** The answer spelled so, ignoring surrounding whitespace; letter case counts. */
  case Spelling(text: String)

  /** A number within `tolerance` of `value`, as [[ReadNumber]] reads it, meant as `bound` and in `unit` where one is
    * given. An answer in another measure unit of the same quantity is converted, one of another quantity counts as
    * written in `unit`; a custom unit accepts the same words in any letter case, or no unit. An exact number accepts an
    * exact or approximate answer; a bound (`≥ 5`) only the same bound, as it says something else than the number. */
  case Number(value: BigDecimal, tolerance: BigDecimal = 0, unit: Option[NumberUnit] = None, bound: NumberBound = NumberBound.Exact)

  /** Whether this names an answer at all: a spelling that is not blank, or any number. */
  def isGiven: Boolean = this match {
    case Spelling(text) => text.trim.nonEmpty
    case _: Number => true
  }

  /** Whether `answer` is this answer; a number field reads it in its `mode`, every other field as a decimal. */
  def accepts(answer: String, mode: NumberMode): Boolean = this match {
    case Spelling(text) => text.trim == answer.trim
    case number: Number => mode.read(answer).exists(read => fits(number, read))
  }

  private def fits(number: Number, read: ReadNumber): Boolean = {
    val boundFits = if number.bound.isComparison then read.bound == number.bound else !read.bound.isComparison
    val written = number.unit match {
      case Some(NumberUnit.Measure(unit)) => Some(read.in(unit))
      case Some(NumberUnit.Custom(words)) => read.unit match {
        case None => Some(read.value)
        case Some(NumberUnit.Custom(own)) if own.equalsIgnoreCase(words) => Some(read.value)
        case _ => None
      }
      case None => Some(read.value)
    }
    boundFits && written.exists(value => (value - number.value).abs <= number.tolerance)
  }
}

object AcceptedAnswer {
  def spellings(texts: String*): Seq[AcceptedAnswer] = texts.map(Spelling(_))

  /** A spelling is saved as its bare text, as every accepted answer was before numbers existed, so saved workbooks read
    * unchanged; a number as `{"number": "2.4", "tolerance": "0.5", "unit": "kWh"}`, with `"customUnit": "Äpfel"` in place of
    * a measure unit and `"bound": "AtLeast"` for a bound. */
  given ReadWriter[AcceptedAnswer] = readwriter[ujson.Value].bimap[AcceptedAnswer](
    {
      case Spelling(text) => ujson.Str(text)
      case Number(value, tolerance, unit, bound) => ujson.Obj.from(List("number" -> ujson.Str(value.toString)) ++
        Option.when(tolerance != 0)("tolerance" -> ujson.Str(tolerance.toString)) ++ unit.map {
          case NumberUnit.Measure(measure) => "unit" -> ujson.Str(measure.symbol)
          case NumberUnit.Custom(words) => "customUnit" -> ujson.Str(words)
        } ++ Option.when(bound != NumberBound.Exact)("bound" -> ujson.Str(bound.toString)))
    },
    {
      case ujson.Str(text) => Spelling(text)
      case json: ujson.Obj => Number(BigDecimal(json("number").str), json.value.get("tolerance").fold(BigDecimal(0))(t => BigDecimal(t.str)),
        json.value.get("unit").map(u => NumberUnit.Measure(MeasureUnit.parse(u.str).getOrElse(throw SerializedException(s"Unknown unit ${u.str}"))))
          .orElse(json.value.get("customUnit").map(u => NumberUnit.Custom(u.str))),
        json.value.get("bound").fold(NumberBound.Exact)(b => NumberBound.values.find(_.toString == b.str).getOrElse(throw SerializedException(s"Unknown bound ${b.str}"))))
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
  def accepts(expected: Seq[AcceptedAnswer], value: String, mode: NumberMode): Boolean = expected.exists(_.accepts(value, mode))

  /** Whether a number is among the accepted answers, so that the field shows how it reads a number. */
  def expectsNumber(expected: Seq[AcceptedAnswer]): Boolean = expected.exists(_.isInstanceOf[AcceptedAnswer.Number])
}
