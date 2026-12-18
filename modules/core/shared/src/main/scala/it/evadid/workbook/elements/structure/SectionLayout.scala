package it.evadid.workbook.elements.structure

import upickle.default.ReadWriter
import upickle.implicits.key

/** Where the section overview places each section: the one source of section positions. The overview shows the
  * sections column by column, each column centred vertically, so sections in one column read as parallel; explicit
  * cells leave room to draw dependencies between sections (`WorkbookSectionMetadata.sectionsRequiredBefore`) later.
  */
enum SectionLayout derives ReadWriter {
  /** The sections side by side in reading order. */
  @key("line") case Line
  /** Each section in its cell, by section id; a cell's row orders the sections within its column. Sections without a
    * cell take columns of their own after the placed ones.
    */
  @key("grid") case Grid(cells: Map[String, SectionLayout.Cell])

  /** `sections` column by column from the left, each column's sections from the top. */
  def columns(sections: Seq[WorkbookSection]): Seq[Seq[WorkbookSection]] = this match {
    case Line => sections.map(Seq(_))
    case Grid(cells) =>
      val (placed, unplaced) = sections.partition(section => cells.contains(section.sectionId))
      placed.groupBy(section => cells(section.sectionId).column).toSeq.sortBy(_._1)
        .map((_, column) => column.sortBy(section => cells(section.sectionId).row)) ++ unplaced.map(Seq(_))
  }
}

object SectionLayout {
  /** A grid cell, counted from 1. */
  final case class Cell(column: Int, row: Int) derives ReadWriter
}
