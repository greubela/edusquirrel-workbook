package it.evadid.vm.execution.robot

import it.evadid.vm.modules.{RobotCommand, RobotFunctionality}
import it.evadid.vm.modules.RobotFunctionality.{Action, Query}
import upickle.default.ReadWriter

import scala.annotation.tailrec

/** Where the robot looks: north is the top row (`y` 0), east the last column. */
enum Heading(val persisted: String, val dx: Int, val dy: Int) {
  case North extends Heading("north", 0, -1)
  case East extends Heading("east", 1, 0)
  case South extends Heading("south", 0, 1)
  case West extends Heading("west", -1, 0)

  def left: Heading = Heading.fromOrdinal((ordinal + 3) % 4)

  def right: Heading = Heading.fromOrdinal((ordinal + 1) % 4)
}

object Heading {
  def persisted(name: String): Option[Heading] = values.find(_.persisted == name)
}

/** The robot's field and where it looks. */
final case class RobotPosition(x: Int, y: Int, heading: Heading)

/** A robot's world: a grid of `width` columns (`x`) and `depth` rows (`y`, from north to south), each field holding a
  * stack of bricks, a mark or a cube; `height` is how high bricks are drawn. Grids are indexed by row, then column
  * (`bricks(y)(x)`), as Robot Karol's are.
  *
  * The world's rules live here and nowhere else ([[apply]], [[answer]], [[sameAs]]): the interpreter applies each call of
  * the robot library to the run's world, and a run in Pyodide reaches the same rules through the worker's bridge
  * ([[RobotBridge]]). They are Robot Karol's: the robot cannot leave the grid, enter a cube or climb more than one
  * brick; it lays and lifts bricks on the field ahead and sets marks on its own field.
  *
  * Saved and exchanged as Robot Karol's JSON world ([[RobotWorld.given_ReadWriter_RobotWorld]]), so tasks are imported
  * and exported without a format of our own.
  */
final case class RobotWorld(width: Int, depth: Int, height: Int, robot: RobotPosition, bricks: Vector[Vector[Int]],
    marks: Vector[Vector[Boolean]], cubes: Vector[Vector[Boolean]]) {

  private def inside(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && x < width && y < depth

  /** The field ahead of the robot, if it lies in the grid (a cube may stand on it). */
  def ahead: Option[(Int, Int)] = {
    val (x, y) = (robot.x + robot.heading.dx, robot.y + robot.heading.dy)
    Option.when(inside(x, y))((x, y))
  }

  /** The field ahead if the robot could stand there: in the grid and without a cube. */
  private def free: Option[(Int, Int)] = ahead.filterNot((x, y) => cubes(y)(x))

  /** The world after the robot does `action`, or why it cannot. */
  def apply(action: Action): Either[String, RobotWorld] = action match {
    case Action.Move => free match {
      case None => Left(RobotWorld.wall)
      case Some((x, y)) if (bricks(y)(x) - bricks(robot.y)(robot.x)).abs > 1 => Left(RobotWorld.tooHigh)
      case Some((x, y)) => Right(copy(robot = robot.copy(x = x, y = y)))
    }
    case Action.TurnLeft => Right(copy(robot = robot.copy(heading = robot.heading.left)))
    case Action.TurnRight => Right(copy(robot = robot.copy(heading = robot.heading.right)))
    case Action.PutBrick => free.toRight(RobotWorld.noPlaceForBrick).map((x, y) => withBricks(x, y, bricks(y)(x) + 1))
    case Action.PickUpBrick => free match {
      case None => Left(RobotWorld.noBrickToPickUp)
      case Some((x, y)) if bricks(y)(x) == 0 => Left(RobotWorld.noBrickToPickUp)
      case Some((x, y)) => Right(withBricks(x, y, bricks(y)(x) - 1))
    }
    case Action.SetMark => Right(withMark(true))
    case Action.RemoveMark => Right(withMark(false))
  }

  /** What `query` answers in this world. */
  def answer(query: Query): Boolean = query match {
    case Query.Wall => free.isEmpty
    case Query.Brick => ahead.exists((x, y) => bricks(y)(x) > 0)
    case Query.Mark => marks(robot.y)(robot.x)
    case Query.Facing(heading) => robot.heading == heading
  }

  /** This world and the world after each of a run's recorded `commands` (a query leaves it as it is), up to the first
    * command it refuses, which a run's own record never holds: how views replay a run and graders find its last world.
    */
  def replay(commands: Seq[RobotCommand]): Vector[RobotWorld] = {
    @tailrec def replayed(rest: List[RobotCommand], worlds: Vector[RobotWorld]): Vector[RobotWorld] = rest match {
      case Nil => worlds
      case command :: later => worlds.last.after(command) match {
        case Some(world) => replayed(later, worlds :+ world)
        case None => worlds
      }
    }
    replayed(commands.toList, Vector(this))
  }

  /** The world after a recorded `command`, unless it refuses it or knows no such operation. */
  private def after(command: RobotCommand): Option[RobotWorld] = RobotFunctionality.canonical(command.operation).map(_.kind) match {
    case Some(RobotFunctionality.Kind.Does(action)) => apply(action).toOption
    case Some(RobotFunctionality.Kind.Asks(_)) => Some(this)
    case None => None
  }

  /** Whether this world shows what `other` shows, as Robot Karol judges a task: the same grid with the same bricks, marks
    * and cubes, wherever the robot stands.
    */
  def sameAs(other: RobotWorld): Boolean =
    width == other.width && depth == other.depth && bricks == other.bricks && marks == other.marks && cubes == other.cubes

  /** The highest stack of bricks, at least the world's drawing height. */
  def drawnHeight: Int = (height +: bricks.flatten).max

  private def withBricks(x: Int, y: Int, count: Int) = copy(bricks = bricks.updated(y, bricks(y).updated(x, count)))

  private def withMark(set: Boolean) = copy(marks = marks.updated(robot.y, marks(robot.y).updated(robot.x, set)))
}

object RobotWorld {
  val wall = "The robot ran into a wall."
  val tooHigh = "The robot cannot climb this height."
  val noPlaceForBrick = "The robot cannot put a brick here."
  val noBrickToPickUp = "There is no brick to pick up."
  val noWorld = "The robot has no world to move in."

  /** An empty world of `width` × `depth` fields, the robot in the north-west corner looking south. */
  def empty(width: Int, depth: Int, height: Int = 6): RobotWorld =
    RobotWorld(width, depth, height, RobotPosition(0, 0, Heading.South), Vector.fill(depth, width)(0),
      Vector.fill(depth, width)(false), Vector.fill(depth, width)(false))

  /** Robot Karol's JSON world (`SerialWorld`): `dimX`, `dimY`, `height`, `karol` (`x`, `y`, `dir`) and the grids
    * `bricks`, `marks` and `blocks`, each compressed to the rectangle around its non-default fields
    * (`offsetX`, `offsetY`, `dimX`, `dimY`, `data`; an empty grid has offsets -1 and no data).
    */
  given ReadWriter[RobotWorld] = upickle.default.readwriter[ujson.Value].bimap(written, read)

  private def written(world: RobotWorld): ujson.Value = ujson.Obj(
    "dimX" -> world.width, "dimY" -> world.depth, "height" -> world.height,
    "karol" -> ujson.Obj("x" -> world.robot.x, "y" -> world.robot.y, "dir" -> world.robot.heading.persisted),
    "bricks" -> compressed(world.bricks, 0)(ujson.Num(_)),
    "marks" -> compressed(world.marks, false)(ujson.Bool(_)),
    "blocks" -> compressed(world.cubes, false)(ujson.Bool(_)))

  private def compressed[T](grid: Vector[Vector[T]], default: T)(json: T => ujson.Value): ujson.Value = {
    val rows = grid.indices.filter(y => grid(y).exists(_ != default))
    val columns = grid.headOption.fold(Seq.empty[Int])(_.indices).filter(x => grid.exists(_(x) != default))
    if rows.isEmpty then ujson.Obj("offsetX" -> -1, "offsetY" -> -1, "dimX" -> 0, "dimY" -> 0, "data" -> ujson.Arr())
    else ujson.Obj("offsetX" -> columns.head, "offsetY" -> rows.head, "dimX" -> (columns.last - columns.head + 1),
      "dimY" -> (rows.last - rows.head + 1), "data" -> ujson.Arr.from((rows.head to rows.last).map(y =>
        ujson.Arr.from((columns.head to columns.last).map(x => json(grid(y)(x)))))))
  }

  /** The largest world Robot Karol loads. */
  private val maxSide = 100

  private def read(json: ujson.Value): RobotWorld = {
    val width = json("dimX").num.toInt
    val depth = json("dimY").num.toInt
    require(width > 0 && depth > 0 && width <= maxSide && depth <= maxSide, s"A robot world of $width × $depth fields is not allowed.")
    val karol = json("karol")
    val heading = Heading.persisted(karol("dir").str).getOrElse(throw IllegalArgumentException(s"Unknown heading ${karol("dir")}"))
    val robot = RobotPosition(karol("x").num.toInt, karol("y").num.toInt, heading)
    require(robot.x >= 0 && robot.y >= 0 && robot.x < width && robot.y < depth, "The robot stands outside its world.")

    def grid[T](field: ujson.Value, default: T)(value: ujson.Value => T): Vector[Vector[T]] = {
      val (offsetX, offsetY) = (field("offsetX").num.toInt, field("offsetY").num.toInt)
      val data = field("data").arr.map(_.arr.map(value).toVector).toVector
      Vector.tabulate(depth, width)((y, x) => data.lift(y - offsetY).flatMap(_.lift(x - offsetX)).getOrElse(default))
    }

    val bricks = grid(json("bricks"), 0)(_.num.toInt)
    require(bricks.flatten.forall(_ >= 0), "A field cannot hold fewer than no bricks.")
    RobotWorld(width, depth, json("height").num.toInt, robot, bricks, grid(json("marks"), false)(_.bool),
      grid(json("blocks"), false)(_.bool))
  }
}
