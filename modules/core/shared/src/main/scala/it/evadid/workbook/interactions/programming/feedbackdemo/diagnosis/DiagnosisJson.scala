package it.evadid.workbook.interactions.programming.feedbackdemo.diagnosis

import it.evadid.core.util.io.JsonText

/** The JSON of a [[Diagnosis]] that prompts embed. */
object DiagnosisJson:

  private def safeString(value: String): String = Option(value).getOrElse("")

  def toJsonString(d: Diagnosis): String =
    JsonText.render(ujson.Obj(
      "category" -> d.category.toString,
      "primaryIssue" -> d.primaryIssue.toString,
      "secondaryIssues" -> ujson.Arr.from(d.secondaryIssues.map(_.toString)),
      "severity" -> d.severity.toString,
      "confidence" -> d.confidence,
      "hypotheses" -> ujson.Arr.from(d.hypotheses.map { h =>
        ujson.Obj("issue" -> h.issue.toString, "confidence" -> h.confidence, "rationale" -> safeString(h.rationale))
      }),
      "evidence" -> ujson.Arr.from(d.evidence.map { e =>
        ujson.Obj("id" -> e.id, "kind" -> e.kind.toString, "title" -> safeString(e.title), "details" -> safeString(e.details))
      }),
      "taskProfile" -> ujson.Obj(
        "tags" -> ujson.Arr.from(d.taskProfile.tags),
        "requiresPureFunction" -> d.taskProfile.requiresPureFunction,
        "ioLikelyForbidden" -> d.taskProfile.ioLikelyForbidden,
        "expectsReturnValue" -> d.taskProfile.expectsReturnValue,
        "outputFormatSensitive" -> d.taskProfile.outputFormatSensitive
      ),
      "recommendedNextChecks" -> ujson.Arr.from(d.recommendedNextChecks)
    ), indent = 2)
