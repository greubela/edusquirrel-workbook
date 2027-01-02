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

/** How a shape of a compared scene ([[RobotWorldScene.compared]]) stands against the target: the floor, the brick tops
  * and the mark of a field the task changes that already looks as asked, a brick or mark the target has and the world
  * lacks, or one the world has and the target lacks.
  */
enum SceneMatch(val persisted: String) {
  case Correct extends SceneMatch("correct")
  case Missing extends SceneMatch("missing")
  case Unexpected extends SceneMatch("unexpected")
}

/** One polygon of a scene, in drawing order; in a compared scene, how it stands against the target. */
final case class SceneShape(part: ScenePart, face: SceneFace, points: Vector[(Double, Double)], matching: Option[SceneMatch] = None)

/** A robot world drawn isometrically, as Robot Karol shows it: the floor, then each field from the back (north-west)
  * to the front, its stack of bricks, its cube, its mark and the robot on top. The later shape covers the earlier, so
  * a client draws the shapes in order and needs no geometry of its own. Only the library's files `Robot.java` and
  * `robot.py` repeat it, as a downloaded program draws without the workbook.
  */
final case class RobotWorldScene(width: Double, height: Double, shapes: Vector[SceneShape]) {
  /** How the shapes stand against the target, each once, in the order of [[SceneMatch]]; none unless compared. */
  def matches: Seq[SceneMatch] = SceneMatch.values.toSeq.filter(matching => shapes.exists(_.matching.contains(matching)))
}

object RobotWorldScene {
  private val halfWidth = 20.0
  private val halfDepth = 11.0
  private val brickHeight = 9.0
  private val cubeHeight = 2.4
  private val robotHeight = 1.8
  private val margin = 4.0

  /** The scene of `world`. */
  def of(world: RobotWorld): RobotWorldScene = scene(world, None)

  /** `world` against `target`, as [[RobotWorld.sameAs]] compares them: each field's stack as high as the higher of the
    * two, the bricks and marks the target lacks [[SceneMatch.Unexpected]], those the world lacks [[SceneMatch.Missing]],
    * and the floor, brick tops and mark of a field that `start` has otherwise and that already looks as in the target
    * [[SceneMatch.Correct]]. Cubes and the robot are drawn as they stand, as no program moves a cube and the robot does
    * not count. Worlds of different sizes cannot be compared.
    */
  def compared(world: RobotWorld, target: RobotWorld, start: RobotWorld): Option[RobotWorldScene] =
    Option.when(Seq(target, start).forall(other => other.width == world.width && other.depth == world.depth))(
      scene(world, Some(Comparison(target, start))))

  /** What a compared scene compares the world with. */
  private final case class Comparison(target: RobotWorld, start: RobotWorld) {
    def bricks(x: Int, y: Int): Int = target.bricks(y)(x)

    def mark(x: Int, y: Int): Boolean = target.marks(y)(x)

    /** Whether the task changes the field at `x`, `y` and `world` already has it as asked. */
    def done(world: RobotWorld, x: Int, y: Int): Boolean =
      (start.bricks(y)(x) != bricks(x, y) || start.marks(y)(x) != mark(x, y)) &&
        world.bricks(y)(x) == bricks(x, y) && world.marks(y)(x) == mark(x, y)
  }

  private def scene(world: RobotWorld, comparison: Option[Comparison]): RobotWorldScene = {
    val highest = (world.bricks.flatten ++ comparison.toSeq.flatMap(_.target.bricks.flatten)).maxOption.getOrElse(0)
    val rise = (highest.toDouble.max(cubeHeight) + robotHeight) * brickHeight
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

    val floor = for { y <- 0 until world.depth; x <- 0 until world.width } yield SceneShape(ScenePart.Floor, SceneFace.Top,
      top(x, y, 1, 0), comparison.filter(_.done(world, x, y)).map(_ => SceneMatch.Correct))
    val fields = for {
      sum <- 0 until world.width + world.depth - 1
      x <- 0 until world.width
      y = sum - x
      if y >= 0 && y < world.depth
      shape <- field(world, comparison, x, y, box, top, point)
    } yield shape
    RobotWorldScene(2 * margin + (world.width + world.depth) * halfWidth,
      2 * margin + rise + (world.width + world.depth) * halfDepth, (floor ++ fields).toVector)
  }

  private def field(world: RobotWorld, comparison: Option[Comparison], x: Int, y: Int,
      box: (ScenePart, Double, Double, Double, Double, Double) => Vector[SceneShape],
      top: (Double, Double, Double, Double) => Vector[(Double, Double)],
      point: (Double, Double, Double) => (Double, Double)): Vector[SceneShape] = {
    val stack = world.bricks(y)(x)
    val asked = comparison.fold(stack)(_.bricks(x, y))
    val done = comparison.exists(_.done(world, x, y))
    val bricks = (0 until stack.max(asked)).toVector.flatMap { level =>
      val matching = if level >= stack then Some(SceneMatch.Missing) else Option.when(level >= asked)(SceneMatch.Unexpected)
      box(ScenePart.Brick, x, y, 1, level, level + 1).map(shape =>
        shape.copy(matching = matching.orElse(Option.when(done && shape.face == SceneFace.Top)(SceneMatch.Correct))))
    }
    val cube = if world.cubes(y)(x) then box(ScenePart.Cube, x, y, 1, 0, cubeHeight) else Vector.empty
    val marked = world.marks(y)(x)
    val askedMark = comparison.fold(marked)(_.mark(x, y))
    // A missing mark lies where the target has it, on top of the bricks still missing below it.
    val mark = Option.when(marked || askedMark)(SceneShape(ScenePart.Mark, SceneFace.Top,
      top(x + 0.1, y + 0.1, 0.8, if marked then stack else asked),
      if !marked then Some(SceneMatch.Missing) else if !askedMark then Some(SceneMatch.Unexpected)
      else Option.when(done)(SceneMatch.Correct))).toVector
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
