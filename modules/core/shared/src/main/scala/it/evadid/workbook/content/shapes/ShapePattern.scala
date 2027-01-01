package it.evadid.workbook.content.shapes

/** A turtle pattern of the shape of the day (`ShapeOfTheDay`): `solution` is the complete Python program drawing it.
  * `name` makes its element id, which answers are saved under; `titleName` its title's key, which patterns that look
  * alike share, so that the title gives away neither angles nor repetitions.
  */
private[content] final case class ShapePattern(name: String, titleName: String, solution: String)
