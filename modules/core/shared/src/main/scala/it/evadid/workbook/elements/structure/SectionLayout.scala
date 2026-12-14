package it.evadid.workbook.elements.structure

import upickle.default.ReadWriter
import upickle.implicits.key

/** Where the section overview places each section: the one source of section positions. Explicit cells leave room to
  * draw dependencies between sections (`WorkbookSectionMetadata.sectionsRequiredBefore`) in the overview later.
  */
enum SectionLayout derives ReadWriter {
  /** The sections side by side in reading order. */
  @key("line") case Line
  /** Each section in its cell, by section id; sections without a cell take the next free ones. */
  @key("grid") case Grid(cells: Map[String, SectionLayout.Cell])

  /** The cell of `section`, the `index`-th (from 0) in reading order, if this layout places it. */
  def cellOf(section: WorkbookSection, index: Int): Option[SectionLayout.Cell] = this match {
    case Line => Some(SectionLayout.Cell(index + 1, 1))
    case Grid(cells) => cells.get(section.sectionId)
  }
}

object SectionLayout {
  /** A grid cell, counted from 1. */
  final case class Cell(column: Int, row: Int) derives ReadWriter
}
