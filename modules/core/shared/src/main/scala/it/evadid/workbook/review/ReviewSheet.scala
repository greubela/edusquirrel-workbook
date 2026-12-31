package it.evadid.workbook.review

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.Spreadsheet
import it.evadid.core.util.io.Spreadsheet.Cell
import it.evadid.core.util.time.InfoUtil

/** The review as a table ([[Spreadsheet]]), one row per submission after three header rows (sections, criteria,
  * points). Columns: name, mail, submission time, before/after the update, total,
  * the criteria by section, the details, the reviewer's note and the file name.
  */
object ReviewSheet {

  /** Language-map ids of the sheet's own labels (`resources/languageMaps/eva/submissionReview`). */
  object Labels {
    private def id(key: String) = LanguageMapContentId("submissionReview/" + key)

    val Name: LanguageMapContentId = id("columnName")
    val Mail: LanguageMapContentId = id("columnMail")
    val Submitted: LanguageMapContentId = id("columnSubmitted")
    val Update: LanguageMapContentId = id("columnUpdate")
    val Total: LanguageMapContentId = id("columnTotal")
    val Details: LanguageMapContentId = id("columnDetails")
    val Note: LanguageMapContentId = id("columnNote")
    val File: LanguageMapContentId = id("columnFile")
    val Points: LanguageMapContentId = id("rowPoints")
    val BeforeUpdate: LanguageMapContentId = id("beforeUpdate")
    val AfterUpdate: LanguageMapContentId = id("afterUpdate")
  }

  private val fixedColumns = 5
  private val totalColumn = 4
  /** Sections, criteria and points. */
  val headerRows = 3
  /** The table's name in the OpenDocument download. */
  val sheetName = "Korrektur"

  def rows(scheme: ReviewScheme, reviewed: Seq[ReviewedSubmission], decisions: ReviewDecisions,
      text: LanguageMapContentId => String): Vector[Vector[Cell]] = {
    import Cell.*
    val criteria = scheme.criteria.toVector
    val firstCriterion = fixedColumns
    val lastCriterion = fixedColumns + criteria.size - 1

    def label(id: LanguageMapContentId): Cell = Text(text(id))

    val sections = scheme.sections.toVector.flatMap(section => label(section.label) +: Vector.fill(section.criteria.size - 1)(Empty))
    val sectionRow = Vector(Labels.Name, Labels.Mail, Labels.Submitted, Labels.Update, Labels.Total).map(label) ++ sections ++
      (if scheme.details.isEmpty then Vector.empty else label(Labels.Details) +: Vector.fill(scheme.details.size - 1)(Empty)) ++
      Vector(label(Labels.Note), label(Labels.File))
    val criterionRow = Vector.fill(fixedColumns)(Empty) ++ criteria.map(criterion => label(criterion.label)) ++
      scheme.details.map(detail => label(detail.label))
    val pointsRow = label(Labels.Points) +: Vector.fill(totalColumn - 1)(Empty) :+ Number(scheme.points) :++
      criteria.map(criterion => Number(criterion.points))
    val submissions = reviewed.toVector.map { review =>
      val submission = review.submission
      Vector(Text(submission.session.userInfo.name), Text(submission.session.userInfo.mail),
        Text(InfoUtil.datetimeFormattedInFull(submission.submitted)),
        label(if submission.writtenBeforeUpdate then Labels.BeforeUpdate else Labels.AfterUpdate),
        Total(review.total(decisions), firstCriterion, lastCriterion)) ++
        criteria.map(review.points(_, decisions).fold(Empty)(points => Number(points))) ++
        scheme.details.map(_.value(submission).fold(Empty) {
          case ReviewValue.Number(value) => Number(value)
          case ReviewValue.Text(value) => Text(value)
        }) ++
        Vector(Option(decisions.note(review.key)).filter(_.nonEmpty).fold(Empty)(Text(_)), Text(submission.fileName))
    }
    Vector(sectionRow, criterionRow, pointsRow) ++ submissions
  }
}
