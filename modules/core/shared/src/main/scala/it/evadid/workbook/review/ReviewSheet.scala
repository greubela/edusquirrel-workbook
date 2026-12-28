package it.evadid.workbook.review

import it.evadid.core.util.text.Markup
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.InfoUtil
import it.evadid.core.util.io.zip.ZipArchive

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

/** The review as a table, one row per submission after three header rows (sections, criteria, points), and its
  * downloads: CSV and OpenDocument spreadsheet. Columns: name, mail, submission time, before/after the update, total,
  * the criteria by section, the details, the reviewer's note and the file name.
  */
object ReviewSheet {

  enum Cell {
    case Empty
    case Text(value: String)
    case Number(value: Double)
    /** The sum of the row's columns `from` to `to` (zero-based), currently `value`. */
    case Total(value: Int, from: Int, to: Int)
  }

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

  private def number(value: Double): String = if value.isWhole then value.toLong.toString else value.toString

  private def plain(cell: Cell): String = cell match {
    case Cell.Empty => ""
    case Cell.Text(value) => value
    case Cell.Number(value) => number(value)
    case Cell.Total(value, _, _) => value.toString
  }

  /** CSV with `;` separators, as spreadsheets in German locales read it, and a byte-order mark, so that they read
    * UTF-8; fields with separators, quotes or line breaks are quoted.
    */
  def csv(rows: Vector[Vector[Cell]]): Array[Byte] = {
    def field(value: String): String =
      if value.exists(c => c == ';' || c == '"' || c == '\n' || c == '\r') then "\"" + value.replace("\"", "\"\"") + "\"" else value

    ("\uFEFF" + rows.map(_.map(cell => field(plain(cell))).mkString(";")).mkString("", "\r\n", "\r\n")).getBytes(UTF_8)
  }

  /** The column's letters: `A`..`Z`, `AA`, ... */
  def columnName(index: Int): String = if index < 26 then ('A' + index).toChar.toString else columnName(index / 26 - 1) + columnName(index % 26)

  /** XML text without the control characters XML forbids (line breaks and tabs stay). */
  private def xml(text: String): String = Markup.escape(text.filter(c => c >= ' ' || c == '\n' || c == '\t'))

  /** An OpenDocument spreadsheet of `rows`: the totals are formulas, so changed points add up; the header rows are
    * bold.
    */
  def ods(rows: Vector[Vector[Cell]], modified: Instant): Array[Byte] = {
    def paragraphs(value: String): String = value.split("\n", -1).map(line => s"<text:p>${xml(line)}</text:p>").mkString

    def cell(value: Cell, row: Int, header: Boolean): String = {
      val style = if header then """ table:style-name="header"""" else ""
      value match {
        case Cell.Empty => s"<table:table-cell$style/>"
        case Cell.Text(text) => s"""<table:table-cell$style office:value-type="string">${paragraphs(text)}</table:table-cell>"""
        case Cell.Number(number) =>
          s"""<table:table-cell$style office:value-type="float" office:value="${this.number(number)}"><text:p>${this.number(number)}</text:p></table:table-cell>"""
        case Cell.Total(total, from, to) =>
          s"""<table:table-cell$style table:formula="of:=SUM([.${columnName(from)}${row + 1}:.${columnName(to)}${row + 1}])" """ +
            s"""office:value-type="float" office:value="$total"><text:p>$total</text:p></table:table-cell>"""
      }
    }

    val table = rows.zipWithIndex.map((cells, row) =>
      cells.map(cell(_, row, row < 3)).mkString("<table:table-row>", "", "</table:table-row>")).mkString
    val content =
      s"""<?xml version="1.0" encoding="UTF-8"?>
         |<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" xmlns:of="urn:oasis:names:tc:opendocument:xmlns:of:1.2" office:version="1.3">
         |<office:automatic-styles><style:style style:name="header" style:family="table-cell"><style:text-properties fo:font-weight="bold"/></style:style></office:automatic-styles>
         |<office:body><office:spreadsheet><table:table table:name="Korrektur">$table</table:table></office:spreadsheet></office:body>
         |</office:document-content>""".stripMargin
    val manifest =
      """<?xml version="1.0" encoding="UTF-8"?>
        |<manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0" manifest:version="1.3">
        |<manifest:file-entry manifest:full-path="/" manifest:media-type="application/vnd.oasis.opendocument.spreadsheet"/>
        |<manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/>
        |</manifest:manifest>""".stripMargin
    // These three fixed paths are safe and distinct, so the archive is always written.
    ZipArchive.write(Seq("mimetype" -> "application/vnd.oasis.opendocument.spreadsheet".getBytes(UTF_8),
      "META-INF/manifest.xml" -> manifest.getBytes(UTF_8), "content.xml" -> content.getBytes(UTF_8)), modified).fold(throw _, identity)
  }
}
