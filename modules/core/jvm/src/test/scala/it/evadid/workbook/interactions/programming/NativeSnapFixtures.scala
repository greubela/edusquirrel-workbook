package it.evadid.workbook.interactions.programming

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.vm.state.snap.SnapBlockCatalog
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardCopyOption}
import scala.jdk.CollectionConverters.*

/** Native TurtleStitch exports in `src/test/resources/snap-native`: the bundled editor loaded each project and saved it.
  *
  * Regenerate after changing the Snap writer or upgrading the bundled editor:
  * {{{
  * sbt 'coreJVM/Test/runMain it.evadid.workbook.interactions.programming.NativeSnapFixtures tmp/work/snap-native/inputs'
  * node tools/dev/generate-native-snap-fixtures.mjs tmp/work/snap-native/inputs modules/core/jvm/src/test/resources/snap-native
  * }}}
  */
object NativeSnapFixtures {
  val directory: Path = Path.of(sys.props("user.dir"), "modules", "core", "jvm", "src", "test", "resources", "snap-native")
  val embroideryProjects: Path = Path.of(sys.props("user.dir"), "resources", "workbookresources", "embroidery", "existingProjects")

  /** Programs written by our Snap writer; the native export of each must mean the same program. */

  /** Java whose Main holds module code (`mainIsModule`), as the fixtures were recorded: Snap shows it as a green flag. */
  private def moduleJava(source: String): ProgrammingState = {
    val raw = ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)
    raw
  }

  val programs: List[(String, ProgrammingState)] = List(
    "py-text-intrinsics" -> ProgrammingState.fromRaw(
      "t = '  Ab c  '\nforward(len(t.strip()))\nif t.strip().upper() == 'AB C':\n    forward(7)\n" +
        "if 'csv' in 'a csv b':\n    forward(8)\nforward(len('csvcsv'.split('csv')))\n", Python, KnownDependencies.libraries),
    "py-list-intrinsics" -> ProgrammingState.fromRaw(
      "items = [2, 4, 6]\nitems.insert(1, 3)\nforward(items.pop(2))\nforward(index_of(items, 6))\nforward(items[1])\n", Python, KnownDependencies.libraries),
    "py-math-intrinsics" -> ProgrammingState.fromRaw(
      "import math\nif math.pi > 3:\n    forward(math.floor(-2.5 + 0.5))\n", Python, KnownDependencies.libraries),
    "py-repeat" -> ProgrammingState.fromRaw("for _ in range(4):\n    forward(50)\n    right(90)\n", Python, KnownDependencies.libraries),
    "py-variables" -> ProgrammingState.fromRaw("n = 3\nsize = 10\nfor _ in range(n * 2):\n    forward(size)\n    size = size + 5\n    left(360 / n)\n", Python, KnownDependencies.libraries),
    "py-counting" -> ProgrammingState.fromRaw("for i in range(1, 6):\n    forward(i * 10)\n    right(72)\nfor j in range(5, 0, -1):\n    back(j)\n", Python, KnownDependencies.libraries),
    "py-if-while" -> ProgrammingState.fromRaw("x = 0\nwhile x < 100:\n    if x % 20 == 0:\n        pen_up()\n    else:\n        pen_down()\n    forward(10)\n    x = x + 10\n", Python, KnownDependencies.libraries),
    "py-function" -> ProgrammingState.fromRaw("def square(side):\n    for _ in range(4):\n        forward(side)\n        right(90)\n\nsquare(30)\nsquare(60)\n", Python, KnownDependencies.libraries),
    "py-power" -> ProgrammingState.fromRaw("side = 2\nforward(side ** 3)\nright(90)\n", Python, KnownDependencies.libraries),
    "py-reporters" -> ProgrammingState.fromRaw("def double(x: float) -> float:\n    return x * 2\n\ndef big(n: float) -> bool:\n    return n > 10\n\ndef fact(n: float) -> float:\n    if n <= 1:\n        return 1\n    return n * fact(n - 1)\n\nif big(double(fact(3))):\n    forward(double(5))\n", Python, KnownDependencies.libraries),
    "py-print" -> ProgrammingState.fromRaw("name = \"Ada\"\nprint(\"Hello \" + name)\n", Python, KnownDependencies.libraries),
    "java-loop" -> moduleJava("public class Main {\n  public static void main(String[] args) {\n    for (int i = 0; i < 4; i++) {\n      forward(40);\n      right(90);\n    }\n  }\n}\n"),
    // Types Snap cannot show live in its code-mapping headers, which the native editor must keep.
    "java-types" -> moduleJava("class Main {\n    static int count = 3;\n    static double size = 2.5;\n\n    static int twice(int n) {\n" +
      "        return n * 2;\n    }\n\n    static void koch(double laenge, int tiefe) {\n        Turtle.forward(laenge * tiefe);\n    }\n\n" +
      "    public static void main(String[] args) {\n        koch(twice(count) * size, 1);\n    }\n}\n"),
    // A block's own variables keep their types as lines of its header, under the signature.
    "py-local-types" -> ProgrammingState.fromRaw("def spiral(size: int, turns: int):\n    step: int = size * 2\n" +
      "    done: bool = False\n    for k in range(turns):\n        forward(step + k)\n    done = True\n\nspiral(5, 3)\n", Python, KnownDependencies.libraries),
    // Comments on blocks and locals declared without a value, which are script variables where they stand.
    "py-comments-locals" -> ProgrammingState.fromRaw("def side(n: int):\n    # one side\n    k: int\n    k = n\n    forward(abs(-k))\n" +
      "    right(90)\n\ndef main():\n    # four sides\n    m: int\n    m = 7 // 2\n    side(m)\n\nmain()\n", Python, KnownDependencies.libraries))

  def read(name: String): String = Files.readString(directory.resolve(name), StandardCharsets.UTF_8)

  def all: Vector[String] = {
    val files = Files.list(directory)
    try files.iterator().asScala.map(_.getFileName.toString).filter(_.endsWith(".xml")).toVector.sorted finally files.close()
  }

  /** Writes the generator's inputs: the published embroidery projects, our writer's output for [[programs]]
    * and the categories and blocks the editor adds.
    */
  def main(args: Array[String]): Unit = {
    val target = Path.of(args.headOption.getOrElse("tmp/work/snap-native/inputs"))
    Files.createDirectories(target)
    val published = Files.list(embroideryProjects)
    try published.iterator().asScala.filter(_.toString.endsWith(".xml")).foreach(path =>
      Files.copy(path, target.resolve(path.getFileName), StandardCopyOption.REPLACE_EXISTING)) finally published.close()
    programs.foreach { (name, program) =>
      val xml = program.toSnapXml
      Files.writeString(target.resolve(s"$name.xml"), xml, StandardCharsets.UTF_8)
    }
    // The editor adds these categories and blocks to the bundled Snap; the generator does the same.
    val extras = ujson.Obj(
      "categories" -> ujson.Arr.from(SnapBlockCatalog.ExtraCategories.map((category, color) =>
        ujson.Obj("name" -> category.xml, "color" -> ujson.Arr(color.red, color.green, color.blue)))),
      "blocks" -> ujson.Arr.from(SnapBlockCatalog.InjectedBlocks.map((selector, spec) => ujson.Obj("selector" -> selector, "type" -> spec.blockType,
        "category" -> spec.category, "spec" -> spec.spec, "defaults" -> ujson.Arr.from(spec.defaults)))))
    Files.writeString(target.resolve("extra-primitives.json"), ujson.write(extras, 2), StandardCharsets.UTF_8)
  }
}
