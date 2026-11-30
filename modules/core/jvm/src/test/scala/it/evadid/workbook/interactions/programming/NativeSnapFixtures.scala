package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog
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
    val raw = it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured.fromRaw(source)
    raw.withMetaInformation(raw.metaInformation.copy(mainIsModule = true))
  }

  val programs: List[(String, ProgrammingState)] = List(
    "py-repeat" -> ProgrammingState.fromRaw("for _ in range(4):\n    forward(50)\n    right(90)\n", Python),
    "py-variables" -> ProgrammingState.fromRaw("n = 3\nsize = 10\nfor _ in range(n * 2):\n    forward(size)\n    size = size + 5\n    left(360 / n)\n", Python),
    "py-counting" -> ProgrammingState.fromRaw("for i in range(1, 6):\n    forward(i * 10)\n    right(72)\nfor j in range(5, 0, -1):\n    back(j)\n", Python),
    "py-if-while" -> ProgrammingState.fromRaw("x = 0\nwhile x < 100:\n    if x % 20 == 0:\n        pen_up()\n    else:\n        pen_down()\n    forward(10)\n    x = x + 10\n", Python),
    "py-function" -> ProgrammingState.fromRaw("def square(side):\n    for _ in range(4):\n        forward(side)\n        right(90)\n\nsquare(30)\nsquare(60)\n", Python),
    "py-power" -> ProgrammingState.fromRaw("side = 2\nforward(side ** 3)\nright(90)\n", Python),
    "py-reporters" -> ProgrammingState.fromRaw("def double(x: float) -> float:\n    return x * 2\n\ndef big(n: float) -> bool:\n    return n > 10\n\ndef fact(n: float) -> float:\n    if n <= 1:\n        return 1\n    return n * fact(n - 1)\n\nif big(double(fact(3))):\n    forward(double(5))\n", Python),
    "py-print" -> ProgrammingState.fromRaw("name = \"Ada\"\nprint(\"Hello \" + name)\n", Python),
    // Texts, maths and a loop over a list's items; trim, contains and pi are blocks the project defines.
    "py-text" -> ProgrammingState.fromRaw("import math\nforward(len(\"  abc  \".strip()))\nif \"ell\" in \"hello\":\n    forward(5)\n" +
      "if \"xyz\" in \"hello\":\n    forward(100)\nforward(math.floor(2.5 + 0.5))\nforward(math.pi)\nforward(len(\"  \".strip()) + 1)\n" +
      "forward(len(\"Hey\".upper() + \"x\"))\nfor step in [2, 4]:\n    forward(step)\n" +
      "values = [3, 1, 4]\nvalues.insert(1, 9)\nvalues.pop(0)\nif 4 in values:\n    forward(6)\nforward(index_of(values, 4) + 10)\n" +
      "forward(index_of(values, 7) + 20)\nforward(len(\"a,b,,c\".split(\",\")))\n" +
      "def index_of(items, value):\n    return items.index(value) if value in items else -1\n", Python),
    "java-loop" -> moduleJava("public class Main {\n  public static void main(String[] args) {\n    for (int i = 0; i < 4; i++) {\n      forward(40);\n      right(90);\n    }\n  }\n}\n"),
    // Types Snap cannot show live in its code-mapping headers, which the native editor must keep.
    "java-types" -> moduleJava("class Main {\n    static int count = 3;\n    static double size = 2.5;\n\n    static int twice(int n) {\n" +
      "        return n * 2;\n    }\n\n    static void koch(double laenge, int tiefe) {\n        Turtle.forward(laenge * tiefe);\n    }\n\n" +
      "    public static void main(String[] args) {\n        koch(twice(count) * size, 1);\n    }\n}\n"),
    // A block's own variables keep their types as lines of its header, under the signature.
    "py-local-types" -> ProgrammingState.fromRaw("def spiral(size: int, turns: int):\n    step: int = size * 2\n" +
      "    done: bool = False\n    for k in range(turns):\n        forward(step + k)\n    done = True\n\nspiral(5, 3)\n", Python))

  def read(name: String): String = Files.readString(directory.resolve(name), StandardCharsets.UTF_8)
  def all: Vector[String] = {
    val files = Files.list(directory)
    try files.iterator().asScala.map(_.getFileName.toString).filter(_.endsWith(".xml")).toVector.sorted finally files.close()
  }

  /** Writes the generator's inputs: the published embroidery projects, our writer's output for [[programs]]
    * and the editor's extra primitives.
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
    // The editor injects these primitives into the bundled TurtleStitch; the generator does the same.
    val extras = ujson.Arr.from(SnapTurtleCatalog.ExtraPrimitives.flatMap(primitive => primitive.extraSpec.map(spec => ujson.Obj(
      "selector" -> primitive.snapSelector, "category" -> spec.category, "spec" -> spec.spec, "defaults" -> ujson.Arr.from(spec.defaults)))))
    Files.writeString(target.resolve("extra-primitives.json"), ujson.write(extras, 2), StandardCharsets.UTF_8)
  }
}
