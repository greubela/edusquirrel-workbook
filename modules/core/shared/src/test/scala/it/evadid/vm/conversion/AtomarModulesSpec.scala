package it.evadid.vm.conversion

import it.evadid.vm.conversion.project.*

class AtomarModulesSpec extends munit.FunSuite {
  private val java = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)
  private val python = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)

  private def module(path: String, format: ModuleFormat, text: String) = TextBasedProgramModule(ModuleIdPathBased(path), format, text)

  private def atoms(found: Vector[TextBasedProgramModule]): Vector[(String, String)] = found.map(atom => atom.id.name -> atom.text)

  test("Java: one module per class, each with the package and all imports and the comments directly before it") {
    val shapes = module("src/Shapes.java", java,
      """package shapes;
        |import java.util.List;
        |
        |/** A circle. */
        |public class Circle {
        |    double r;
        |}
        |
        |// A square,
        |// with a side.
        |class Square {
        |    double side;
        |}
        |""".stripMargin)
    assertEquals(atoms(shapes.atomarModules), Vector(
      "src/Circle.java" -> "package shapes;\nimport java.util.List;\n\n/** A circle. */\npublic class Circle {\n    double r;\n}\n",
      "src/Square.java" -> "package shapes;\nimport java.util.List;\n\n// A square,\n// with a side.\nclass Square {\n    double side;\n}\n"))
  }

  test("a module of one class, or of global code only, is its own atom, unchanged") {
    val single = module("Main.java", java, "import java.util.List;\n\n// Start.\npublic class Main {\n}\n")
    assertEquals(single.atomarModules, Vector(single))
    val script = module("main.py", python, "import math\nprint(math.pi)\n")
    assertEquals(script.atomarModules, Vector(script))
    val uuid = TextBasedProgramModule(ModuleIdUuidBased(_root_.java.util.UUID.randomUUID()), java, "class Draft {")
    assertEquals(uuid.atomarModules, Vector(uuid))
  }

  test("Python: one module per class with the imports and its comments, and the global code under the module's id") {
    val program = module("main.py", python,
      """import math
        |
        |SIZE = 3
        |
        |# A box.
        |class Box:
        |    side = 1
        |
        |@decorated
        |class Ball:
        |    pass
        |
        |print(Box().side * math.pi)
        |""".stripMargin)
    assertEquals(atoms(program.atomarModules), Vector(
      "main.py" -> "import math\n\nSIZE = 3\n\nprint(Box().side * math.pi)\n",
      "Box.py" -> "import math\n\n# A box.\nclass Box:\n    side = 1\n",
      "Ball.py" -> "import math\n\n@decorated\nclass Ball:\n    pass\n"))
  }

  test("Java loose statements are the global code; class modules are unique ignoring case") {
    val loose = module("Main.java", java, "class Main {\n}\n\nclass main {\n}\n\nSystem.out.println(1);\n")
    assertEquals(loose.atomarModules.map(_.id.name), Vector("Main.java", "Main_2.java", "main_3.java"))
    assertEquals(loose.atomarModules.head.text, "System.out.println(1);\n")
  }
}
