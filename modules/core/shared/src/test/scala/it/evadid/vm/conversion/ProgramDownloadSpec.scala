package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, ProgrammingProjectFormat, ProjectCodec, RawProgram, SourceKind, TextBasedProgramModule}
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.content.wip.RobotQuests
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

/** What a download holds: the normalized program with the files of the libraries it uses, which an import knows again. */
class ProgramDownloadSpec extends FunSuite {
  private given scala.concurrent.ExecutionContext = munitExecutionContext

  private def file(state: ProgrammingState, language: ProgrammingLanguage) =
    ProgramDownload.file(state, language, "Ein Projekt", ProjectCodec.fixedTime).get.orThrow

  private def imported(file: ProgramDownload.File, dependencies: Set[BeDependency] = Set.empty) =
    ProgramImport.readFile(s"projekt.${file.format.fileExtension}", file.bytes).map { read =>
      val raw = read.toOption.get
      raw.modules.map(module => module.id.name -> module.text).toMap -> ProgrammingStateConverter.convert(raw, raw.associatedLanguage, dependencies).orThrow
    }

  private def python(text: String, library: BeDependency) = ProgrammingState.fromRaw(text, Python, Set(library))

  test("a program is downloaded normalized, with the files of its libraries as they are") {
    val java = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n        Turtle.fd(5);\n        Turtle.right(90);\n    }\n}",
      Java, Set(KnownDependencies.turtle))
    imported(file(java, Java)).map { (files, _) =>
      assert(files("Main.java").contains("Turtle.forward(5);") && files("Main.java").contains("Turtle.turnRight(90);"), files("Main.java"))
      assertEquals(files("Turtle.java").trim, KnownDependencies.turtle.delivered(Java).head.text.trim)
    }
  }

  test("Python is one file while it needs no other, else a folder; an import knows the libraries' files again") {
    assertEquals(file(python("import turtle\n\nturtle.forward(10)\n", KnownDependencies.turtle), Python).format,
      ProgrammingProjectFormat.source(SourceKind.PythonModule))
    val robot = python("from robot import Robot\n\nRobot.move()\n", KnownDependencies.robot)
    val download = file(robot, Python)
    assertEquals(download.format, ProgrammingProjectFormat.PythonFolder("Ein Projekt"))
    imported(download).map { (files, read) =>
      assertEquals(files.keySet, Set("main.py", "robot.py", "robot_world.py", "robot_window.py", "robot_worlds.py"))
      assertEquals(ProgrammingStateConverter.toBytes(read.state, download.format).orThrow.toSeq, download.bytes.toSeq, "reads back as it is")
      assertEquals(read.added, Set(KnownDependencies.robot))
    }
  }

  test("a downloaded robot program starts in the world of its inputs, else in the library's empty one") {
    val world = RobotQuests.chapters.head.quests.head.worlds.head._1
    val program = python("from robot import Robot\n\nRobot.move()\n", KnownDependencies.robot)
    val inputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, world)

    def start(language: ProgrammingLanguage, name: String, inputs: ModuleInputs) =
      imported(ProgramDownload.file(program, language, "Ein Projekt", ProjectCodec.fixedTime, inputs).get.orThrow).map { (files, _) =>
        val text = files(name)
        JsonText.read[RobotWorld](text.substring(text.indexOf('{', text.indexOf("\"\"\"")), text.lastIndexOf('}', text.lastIndexOf("\"\"\"")) + 1))
      }

    for {
      python <- start(Python, "robot_worlds.py", inputs)
      java <- start(Java, "RobotWorlds.java", inputs)
      empty <- start(Java, "RobotWorlds.java", ModuleInputs.none)
      emptyInPython <- start(Python, "robot_worlds.py", ModuleInputs.none)
    } yield {
      assertEquals(Seq(python, java), Seq(world, world))
      assertEquals(emptyInPython, empty)
      assert(empty.bricks.flatten.forall(_ == 0) && !empty.marks.flatten.contains(true) && !empty.cubes.flatten.contains(true))
    }
  }

  test("a class of the program's own, named like a library's, takes its file's place") {
    val own = ProgrammingState.fromRaw("class Main {\n    public static void main(String[] args) {\n        Turtle.forward(5);\n    }\n}\n\n" +
      "class Turtle {\n    static void forward(int n) {\n        System.out.println(n);\n    }\n}", Java)
    imported(file(own, Java)).map((files, _) => assert(files("Turtle.java").contains("System.out.println(n)"), files))
  }

  private def module(name: String, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(name), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)

  test("a program of several modules is downloaded as one normalized program, as typed while it does not read") {
    val circle = Vector(
      module("main.py", "from kreis import Kreis, zeichneKreis\n\nk = Kreis(3)\nk.radius += 1\nzeichneKreis(k)\n"),
      module("kreis.py", "from turtle import *\n\n\nclass Kreis:\n    def __init__(self, radius: int):\n        self.radius = radius\n\n\ndef zeichneKreis(k: Kreis):\n    fd(k.radius)\n"))
    val state = ProgrammingStateTextBased(circle, Set(KnownDependencies.turtle))
    val written = new String(file(state, Python).bytes, UTF_8)
    assert(written.contains("turtle.forward(k.radius)") && written.contains("k = Kreis(3)") && !written.contains("from kreis"), written)
    val analysis = ProgrammingStateConverter.conversionAnalysis(state, Seq(Python), normalize = true)
    assert(ProgramDownload.consequence(state, Python, analysis).exists(_.isInstanceOf[Consequence.Changes]), analysis.targets)
    // What the one program leaves out of a module is named, as normalizing one module names it.
    val java = ProgrammingStateTextBased(Vector("Main.java" -> "class Main {\n    public static void main(String[] args) {\n        Turtle.fd(Helper.twice(5));\n    }\n}",
      "Helper.java" -> "/* Doubles numbers. */\nclass Helper {\n    static int twice(int x) {\n        return 2 * x;\n    }\n}").map((name, text) =>
      TextBasedProgramModule(ModuleIdPathBased(name), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text)), Set(KnownDependencies.turtle))
    ProgrammingStateConverter.conversionAnalysis(java, Seq(Java)).targets(Java) match {
      case Consequence.Changes(changes) => assert(changes.exists(change => change.message.getInLanguage(English) == "Left out: /* Doubles numbers. */" &&
        change.location.exists(_.module.name == "Helper.java")), changes)
      case other => fail(other.toString)
    }
    val unfinished = ProgrammingStateTextBased(circle :+ module("offen.py", "def zeichneKreis(k):\n    pass"), Set(KnownDependencies.turtle))
    imported(file(unfinished, Python)).map((files, _) => assertEquals(files.keySet, Set("main.py", "kreis.py", "offen.py")))
  }
}
