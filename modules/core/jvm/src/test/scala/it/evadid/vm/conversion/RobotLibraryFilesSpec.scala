package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python}
import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.modules.RobotFunctionality.{Kind, Operation}
import it.evadid.vm.naming.NamingStyle
import it.evadid.workbook.content.wip.RobotQuests
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import scala.util.Random

/** The robot library's Java and Python files repeat the rules of [[RobotWorld]], as a downloaded project runs without the
  * workbook: in every quest's world, each command of a random walk, by its English or its German name, changes the world,
  * answers or refuses there as the workbook's robot does.
  */
class RobotLibraryFilesSpec extends FunSuite {
  private val random = Random(20270101)

  private val walks: Seq[(RobotWorld, Seq[Operation])] = RobotQuests.chapters.flatMap(_.quests).flatMap(_.worlds).map((start, _) =>
    start -> Seq.fill(60)(RobotFunctionality.operations(random.nextInt(RobotFunctionality.operations.size))))

  private def names(operations: Seq[Operation], style: NamingStyle): Seq[String] =
    operations.zipWithIndex.map((operation, index) => operation.spelled(if index % 2 == 0 then English else German, style))

  private def shown(world: RobotWorld): String = {
    def grid(rows: Vector[Vector[Int]]) = rows.map(_.mkString(" ")).mkString("/")
    s"${world.robot.x} ${world.robot.y} ${world.robot.heading.ordinal} ${grid(world.bricks)} ${grid(world.marks.map(_.map(if _ then 1 else 0)))}"
  }

  /** What the workbook's robot answers to each command of each walk, and the world then. */
  private lazy val expected: String = walks.map { (start, operations) =>
    operations.scanLeft((start, "")) { case ((world, _), operation) => operation.kind match {
      case Kind.Does(action) => world(action).fold((world, _), (_, "done"))
      case Kind.Asks(query) => (world, world.answer(query).toString)
    } }.tail.map((world, answer) => s"$answer: ${shown(world)}").mkString("\n")
  }.mkString("\n")

  test("the Java files follow the workbook's rules") {
    val check =
      """class Main {
        |    static String walk(String world, String[] names) throws Exception {
        |        java.lang.reflect.Field current = Robot.class.getDeclaredField("world");
        |        current.setAccessible(true);
        |        java.lang.reflect.Method of = current.getType().getDeclaredMethod("of", String.class);
        |        of.setAccessible(true);
        |        current.set(null, of.invoke(null, world));
        |        StringBuilder log = new StringBuilder();
        |        for (String name : names) {
        |            String answer;
        |            try {
        |                Object result = Robot.class.getDeclaredMethod(name).invoke(null);
        |                answer = result == null ? "done" : result.toString();
        |            } catch (java.lang.reflect.InvocationTargetException refused) {
        |                answer = refused.getCause().getMessage();
        |            }
        |            Object now = current.get(null);
        |            log.append(answer + ": " + field(now, "x") + " " + field(now, "y") + " " + field(now, "heading") + " "
        |                + grid((int[][]) field(now, "bricks")) + " " + grid((int[][]) field(now, "marks")) + "\n");
        |        }
        |        return log.toString();
        |    }
        |    static Object field(Object world, String name) throws Exception {
        |        java.lang.reflect.Field field = world.getClass().getDeclaredField(name);
        |        field.setAccessible(true);
        |        return field.get(world);
        |    }
        |    static String grid(int[][] rows) {
        |        StringBuilder text = new StringBuilder();
        |        for (int[] row : rows) text.append(java.util.Arrays.toString(row).replaceAll("[\\[\\],]", "") + "/");
        |        return text.substring(0, text.length() - 1);
        |    }
        |}""".stripMargin
    val program = JavaTestRuntime.compileAll(Seq("Main" -> JavaTestRuntime.withLibraries(check)))("Main").fold(log => fail(log), identity)
    val walk = program.loadClass("Main").getDeclaredMethod("walk", classOf[String], classOf[Array[String]])
    walk.setAccessible(true)
    val log = walks.map((start, operations) => walk.invoke(null, JsonText.write(start), names(operations, NamingStyle.CamelCase).toArray).toString).mkString
    assertEquals(log.trim, expected)
  }

  test("the Python files follow the workbook's rules") {
    val directory = Files.createTempDirectory("robot-library-")
    KnownDependencies.robot.delivered(Python).foreach(file => Files.writeString(directory.resolve(s"${file.name}.py"), file.text, UTF_8))
    Files.writeString(directory.resolve("check.py"),
      """import json, sys
        |from robot import Robot, _Window, _World
        |
        |# The window needs a screen; the rules do not.
        |_Window.show = lambda world, changed: None
        |
        |def grid(rows):
        |    return "/".join(" ".join(map(str, row)) for row in rows)
        |
        |for line in sys.stdin:
        |    world, names = json.loads(line)
        |    Robot._Robot__world = _World.of(world)
        |    for name in names:
        |        try:
        |            result = getattr(Robot, name)()
        |            answer = "done" if result is None else str(result).lower()
        |        except RuntimeError as refused:
        |            answer = str(refused)
        |        now = Robot._Robot__world
        |        print(f"{answer}: {now.x} {now.y} {now.heading} {grid(now.bricks)} {grid(now.marks)}")
        |""".stripMargin, UTF_8)
    val input = directory.resolve("walks.txt")
    Files.writeString(input, walks.map((start, operations) => JsonText.render(ujson.Arr(JsonText.write(start),
      ujson.Arr.from(names(operations, NamingStyle.SnakeCase).map(ujson.Str(_)))))).mkString("\n"), UTF_8)
    val process = new ProcessBuilder("python3", directory.resolve("check.py").toString).redirectErrorStream(true).redirectInput(input.toFile).start()
    val log = new String(process.getInputStream.readAllBytes(), UTF_8)
    process.waitFor()
    assertEquals(log.trim, expected)
  }
}
