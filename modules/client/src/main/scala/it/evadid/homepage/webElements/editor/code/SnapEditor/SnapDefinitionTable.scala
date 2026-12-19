package it.evadid.homepage.webElements.editor.code.SnapEditor

/** Where the Snap scripting area puts a program's parts ([[SnapDefinitionTiles]]): its green-flag scripts and function
  * tiles as a table read row by row, `main` first, and below it the storage area holding loose scripts. Positions are
  * relative to the scripting area's top left corner; nothing here is saved, it follows from the parts' order and sizes.
  */
private[SnapEditor] object SnapDefinitionTable:
  final case class Size(width: Double, height: Double)

  final case class Place(x: Double, y: Double)

  /** Cells per row in the editor: three fit the usual editor width without hiding the reading order. */
  val Columns = 3
  /** Cells per row in a preview: one, so scripts lie under each other and a narrow preview is read top to bottom. */
  val PreviewColumns = 1
  val Margin = 20.0
  val ColumnGap = 40.0
  val RowGap = 28.0
  /** Space between the table and the storage area; its divider lies in the middle. */
  val StorageGap = 48.0

  final case class Arranged(cells: Vector[Place], storageTop: Double)

  /** Each cell's top left corner, row by row in `columns` columns; a column is as wide as its widest cell, a row as high
    * as its highest. */
  def arranged(cells: Vector[Size], columns: Int = Columns): Arranged =
    val perRow = math.max(1, columns)
    val columnWidths = (0 until perRow).map(column => cells.indices.filter(_ % perRow == column).map(cells(_).width).maxOption.getOrElse(0.0))
    val rowHeights = cells.grouped(perRow).map(_.map(_.height).max).toVector
    val lefts = columnWidths.scanLeft(Margin)((left, width) => left + width + ColumnGap)
    val tops = rowHeights.scanLeft(Margin)((top, height) => top + height + RowGap)
    val bottom = if cells.isEmpty then Margin else tops.last - RowGap
    Arranged(cells.indices.toVector.map(index => Place(lefts(index % perRow), tops(index / perRow))), bottom + StorageGap)

  /** `cells` under each other in one column, the first at `top`: a preview's loose scripts, below its table. */
  def stacked(cells: Vector[Size], top: Double): Vector[Place] =
    arranged(cells, columns = 1).cells.map(place => Place(place.x, place.y - Margin + top))

  /** Where the loose scripts at `places` go when the storage area starts at `storageTop`. The area keeps its own
    * arrangement: it moves as a whole by how far its top moved since `previousTop`, or, without one (a newly opened
    * project), so that its topmost script starts at its top. A script left above the area (dropped beside the table)
    * starts at its top, and none lies left of the margin.
    */
  def stored(places: Vector[Place], previousTop: Option[Double], storageTop: Double): Vector[Place] =
    val shift = previousTop.fold(places.map(_.y).minOption.fold(0.0)(storageTop - _))(storageTop - _)
    places.map(place => Place(math.max(Margin, place.x), math.max(storageTop, place.y + shift)))
