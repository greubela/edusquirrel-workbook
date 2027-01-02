package it.evadid.vm.execution.robot

/** What a shape of a [[RobotWorldScene]] shows, and which of its faces: the client colours them by these names. */
enum ScenePart(val persisted: String) {
  case Floor extends ScenePart("floor")
  case Mark extends ScenePart("mark")
  case Brick extends ScenePart("brick")
  case Cube extends ScenePart("cube")
  case Robot extends ScenePart("robot")
  case Heading extends ScenePart("heading")
}

/** The face of a box a shape draws: its top, or the side facing south or east (the two sides the viewer sees). */
enum SceneFace(val persisted: String) {
  case Top extends SceneFace("top")
  case South extends SceneFace("south")
  case East extends SceneFace("east")
}

/** One polygon of a scene, in drawing order. */
final case class SceneShape(part: ScenePart, face: SceneFace, points: Vector[(Double, Double)])

/** A robot world drawn isometrically, as Robot Karol shows it: the floor, then each field from the back (north-west)
  * to the front, its stack of bricks, its cube, its mark and the robot on top. The later shape covers the earlier, so
  * a client draws the shapes in order and needs no geometry of its own. Only the library's files `Robot.java` and
  * `robot.py` repeat it, as a downloaded program draws without the workbook.
  */
final case class RobotWorldScene(width: Double, height: Double, shapes: Vector[SceneShape])

object RobotWorldScene {
  private val halfWidth = 20.0
  private val halfDepth = 11.0
  private val brickHeight = 9.0
  private val cubeHeight = 2.4
  private val robotHeight = 1.8
  private val margin = 4.0

  /** The scene of `world`. */
  def of(world: RobotWorld): RobotWorldScene = {
    val rise = (world.bricks.flatten.maxOption.getOrElse(0).toDouble.max(cubeHeight) + robotHeight) * brickHeight
    def point(x: Double, y: Double, z: Double): (Double, Double) =
      (margin + (world.depth + x - y) * halfWidth, margin + rise + (x + y) * halfDepth - z * brickHeight)
    def top(x: Double, y: Double, size: Double, z: Double): Vector[(Double, Double)] =
      Vector(point(x, y, z), point(x + size, y, z), point(x + size, y + size, z), point(x, y + size, z))
    def box(part: ScenePart, x: Double, y: Double, size: Double, bottom: Double, upper: Double): Vector[SceneShape] = Vector(
      SceneShape(part, SceneFace.South, Vector(point(x, y + size, bottom), point(x + size, y + size, bottom),
        point(x + size, y + size, upper), point(x, y + size, upper))),
      SceneShape(part, SceneFace.East, Vector(point(x + size, y, bottom), point(x + size, y + size, bottom),
        point(x + size, y + size, upper), point(x + size, y, upper))),
      SceneShape(part, SceneFace.Top, top(x, y, size, upper)))

    val floor = for { y <- 0 until world.depth; x <- 0 until world.width } yield SceneShape(ScenePart.Floor, SceneFace.Top, top(x, y, 1, 0))
    val fields = for {
      sum <- 0 until world.width + world.depth - 1
      x <- 0 until world.width
      y = sum - x
      if y >= 0 && y < world.depth
      shape <- field(world, x, y, box, top, point)
    } yield shape
    RobotWorldScene(2 * margin + (world.width + world.depth) * halfWidth,
      2 * margin + rise + (world.width + world.depth) * halfDepth, (floor ++ fields).toVector)
  }

  private def field(world: RobotWorld, x: Int, y: Int,
      box: (ScenePart, Double, Double, Double, Double, Double) => Vector[SceneShape],
      top: (Double, Double, Double, Double) => Vector[(Double, Double)],
      point: (Double, Double, Double) => (Double, Double)): Vector[SceneShape] = {
    val stack = world.bricks(y)(x)
    val bricks = (0 until stack).toVector.flatMap(level => box(ScenePart.Brick, x, y, 1, level, level + 1))
    val cube = if world.cubes(y)(x) then box(ScenePart.Cube, x, y, 1, 0, cubeHeight) else Vector.empty
    val mark = if world.marks(y)(x) then Vector(SceneShape(ScenePart.Mark, SceneFace.Top, top(x + 0.1, y + 0.1, 0.8, stack))) else Vector.empty
    val robot = if world.robot.x == x && world.robot.y == y then {
      val heading = world.robot.heading
      val (cx, cy, z) = (x + 0.5, y + 0.5, stack + robotHeight)
      val (px, py) = (-heading.dy.toDouble, heading.dx.toDouble)
      box(ScenePart.Robot, x + 0.2, y + 0.2, 0.6, stack, z) :+ SceneShape(ScenePart.Heading, SceneFace.Top, Vector(
        point(cx + heading.dx * 0.28, cy + heading.dy * 0.25, z),
        point(cx - heading.dx * 0.1 + px * 0.18, cy - heading.dy * 0.1 + py * 0.18, z),
        point(cx - heading.dx * 0.1 - px * 0.18, cy - heading.dy * 0.1 - py * 0.18, z)))
    } else Vector.empty
    bricks ++ cube ++ mark ++ robot
  }
}
