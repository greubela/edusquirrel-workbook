package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.core.datastructures.matrix.{Matrix, MatrixDimension, MatrixPosition}
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMaps
import it.evadid.evacuation.core.graphic.sprites.traits.{FloorSprite, PersonSprite}
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, Person}

/** Floors with thin walls for tests; the scenarios of [[EvacuationBuildings]] were made with it from floor plans. */
object DrawnFloor {
  /** A floor in the default sprite map drawn as text with thin walls between cells, like a floor plan. Line `2y + 1`
    * holds row `y`: at `2x + 1` cell `x` as in [[EvacuationFloorPlan.sketched]], at `2x` a `|` for a wall on its left. Line `2y` holds the
    * grid line above row `y`: at `2x + 1` a `-` for a wall on top of cell `x`. Other characters (corners, `+`) are
    * ignored. A blank cell is floor, so that a drawing shows its walls and lines may end early; the longest line gives
    * the floor's width. No cell draws the floor's right and bottom border, so a wall there is rejected: a building needs
    * a column and a row outside it.
    *
    * A cell draws the walls on its top and left edge with the default sprite map's border tiles. A cell whose top-left
    * corner closes walls coming from above and from the left gets a corner tile, so that nobody slips through the
    * corner diagonally; at any other corner a border tile next to it already blocks the diagonal.
    */
  def drawn(lines: String*): EvacuationFloorPlan = {
    val sprites = EvaSpriteMaps.load(EvacuationFloorPlan.defaultSpriteMap).get

    def named[S](name: String): S = sprites.sprites.find(_.name == name).get.asInstanceOf[S]

    val cols = lines.map(_.length).maxOption.getOrElse(0) / 2
    val rows = lines.size / 2
    require(lines.size % 2 == 1 && rows > 0 && cols > 0, "A drawing has an odd number of lines, every second one a row of cells")

    def at(line: Int, column: Int): Char = lines(line).lift(column).getOrElse(' ')

    def cell(x: Int, y: Int): Char = at(2 * y + 1, 2 * x + 1)

    def wallOnTop(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && at(2 * y, 2 * x + 1) == '-'

    def wallOnLeft(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && at(2 * y + 1, 2 * x) == '|'

    require(!lines.last.contains('-') && (0 until rows).forall(y => at(2 * y + 1, 2 * cols) != '|'),
      "A wall on the floor's right or bottom border would not be drawn: leave a column and a row outside it")
    val positions = for (y <- 0 until rows; x <- 0 until cols) yield MatrixPosition(x, y)
    require(positions.forall(pos => " .#EPS".contains(cell(pos.x, pos.y))), "Cells are blank or one of # . E P S")
    def drawsWall(x: Int, y: Int): Boolean = wallOnTop(x, y) || wallOnLeft(x, y) || wallOnLeft(x, y - 1) && wallOnTop(x - 1, y)
    require(positions.forall(pos => !"ES".contains(cell(pos.x, pos.y)) || !drawsWall(pos.x, pos.y)),
      "An exit cannot draw a wall: none may run along its top or left edge or meet at its top left corner")

    def tile(x: Int, y: Int): FloorSprite = cell(x, y) match {
      case '#' => named("closed")
      case 'E' | 'S' => named("save_single")
      case _ => (wallOnTop(x, y), wallOnLeft(x, y)) match {
        case (true, true) => named("border_top_left")
        case (true, false) => named("border_top")
        case (false, true) => named("border_left")
        case (false, false) if wallOnLeft(x, y - 1) && wallOnTop(x - 1, y) => named("corner_top_left")
        case (false, false) => sprites.defaultEmpty
      }
    }

    val dim = MatrixDimension(cols, rows)
    val person = named[PersonSprite]("person_male")
    EvacuationFloorPlan.of(sprites, EvaFloorMap(Matrix(dim, positions.map(pos => tile(pos.x, pos.y)).toList),
      positions.filter(pos => "PS".contains(cell(pos.x, pos.y))).zipWithIndex.map((pos, id) => Person(id, pos.in(dim), person)).toSet))
  }
}
