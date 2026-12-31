package it.evadid.core.util.io

import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.core.util.text.{Markup, NumberText}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

/** A table of cells and its downloads: CSV and OpenDocument spreadsheet. The submission review and the evacuation flow
  * run write their tables with it.
  */
object Spreadsheet {

  enum Cell {
    case Empty
    case Text(value: String)
    case Number(value: Double)
    /** The sum of the row's columns `from` to `to` (zero-based), currently `value`. */
    case Total(value: Int, from: Int, to: Int)
  }

  private def plain(cell: Cell): String = cell match {
    case Cell.Empty => ""
    case Cell.Text(value) => value
    case Cell.Number(value) => NumberText(value)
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

  /** An OpenDocument spreadsheet of `rows` in one table named `sheetName`: the totals are formulas, so changed values
    * add up; the first `headerRows` rows are bold.
    */
  def ods(rows: Vector[Vector[Cell]], sheetName: String, headerRows: Int, modified: Instant): Array[Byte] = {
    def paragraphs(value: String): String = value.split("\n", -1).map(line => s"<text:p>${xml(line)}</text:p>").mkString

    def cell(value: Cell, row: Int, header: Boolean): String = {
      val style = if header then """ table:style-name="header"""" else ""
      value match {
        case Cell.Empty => s"<table:table-cell$style/>"
        case Cell.Text(text) => s"""<table:table-cell$style office:value-type="string">${paragraphs(text)}</table:table-cell>"""
        case Cell.Number(number) =>
          s"""<table:table-cell$style office:value-type="float" office:value="${NumberText(number)}"><text:p>${NumberText(number)}</text:p></table:table-cell>"""
        case Cell.Total(total, from, to) =>
          s"""<table:table-cell$style table:formula="of:=SUM([.${columnName(from)}${row + 1}:.${columnName(to)}${row + 1}])" """ +
            s"""office:value-type="float" office:value="$total"><text:p>$total</text:p></table:table-cell>"""
      }
    }

    val table = rows.zipWithIndex.map((cells, row) =>
      cells.map(cell(_, row, row < headerRows)).mkString("<table:table-row>", "", "</table:table-row>")).mkString
    val content =
      s"""<?xml version="1.0" encoding="UTF-8"?>
         |<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" xmlns:of="urn:oasis:names:tc:opendocument:xmlns:of:1.2" office:version="1.3">
         |<office:automatic-styles><style:style style:name="header" style:family="table-cell"><style:text-properties fo:font-weight="bold"/></style:style></office:automatic-styles>
         |<office:body><office:spreadsheet><table:table table:name="${xml(sheetName)}">$table</table:table></office:spreadsheet></office:body>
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
