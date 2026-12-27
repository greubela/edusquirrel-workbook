package it.evadid.vm.execution.unittest

import upickle.default.ReadWriter
import upickle.implicits.key

/** The operator of an assert's single comparison, as Python's `ast` names it. */
enum ComparisonOperator derives ReadWriter {
  @key("Eq") case Eq
  @key("NotEq") case NotEq
  @key("Lt") case Lt
  @key("LtE") case LtE
  @key("Gt") case Gt
  @key("GtE") case GtE
  @key("Is") case Is
  @key("IsNot") case IsNot
  @key("In") case In
  @key("NotIn") case NotIn
}

/** The values of a failed assert of one comparison (`assert actual == 3`), each evaluated once and written as Python
  * writes it (`repr`, at most 200 characters): `expected` is the side written as a literal where only one side is,
  * else the right side; `expectedLeft` says whether it stands left of `operator`. Asserts of several comparisons
  * (`a < b < c`) and values Python cannot write report none.
  */
final case class AssertionComparison(operator: ComparisonOperator, expected: String, actual: String,
    expectedLeft: Boolean) derives ReadWriter

object AssertionComparison {
  /** The comparison the harness reported ([[ProgrammingTestRunner]]); throws for a malformed report. */
  def fromReport(value: ujson.Value): AssertionComparison = {
    val fields = value.obj
    require(fields.keySet.toSet == Set("operator", "expectedLeft", "expected", "actual"))
    val operator = ComparisonOperator.values.find(_.toString == fields("operator").str)
      .getOrElse(throw IllegalArgumentException("Unknown comparison operator"))
    val expected = fields("expected").str
    val actual = fields("actual").str
    require(Seq(expected, actual).forall(text => text.codePointCount(0, text.length) <= 200))
    AssertionComparison(operator, expected, actual, fields("expectedLeft").bool)
  }
}
