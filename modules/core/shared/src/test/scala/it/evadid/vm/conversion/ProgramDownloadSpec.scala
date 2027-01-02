package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, ProgrammingProjectFormat, ProjectCodec, SourceKind, TextBasedProgramModule}
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.content.wip.RobotQuests
import munit.FunSuite

import scala.concurrent.Future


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
      assertEquals(files.keySet, Set("main.py", "robot.py"))
      assertEquals(ProgrammingStateConverter.toBytes(read.state, download.format).orThrow.toSeq, download.bytes.toSeq, "reads back as it is")
      assertEquals(read.added, Set(KnownDependencies.robot))
    }
  }

  test("a downloaded robot program starts in the world of its inputs, else in the library's empty one") {
    val world = RobotQuests.chapters.head.quests.head.worlds.head._1
    val program = python("from robot import Robot\n\nRobot.move()\n", KnownDependencies.robot)
    val inputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, world)

    def start(language: ProgrammingLanguage, name: String, inputs: ModuleInputs) =
      imported(ProgramDownload.file(program, language, "Ein Projekt", ProjectCodec.fixedTime, inputs).get.orThrow).map { (files, read) =>
        assertEquals(read.added, Set(KnownDependencies.robot), "an import knows the library with any start world")
        JsonText.read[RobotWorld](files(name).split("\"\"\"").map(_.trim).find(_.startsWith("{")).get)
      }

    for {
      python <- start(Python, "robot.py", inputs)
      java <- start(Java, "Robot.java", inputs)
      empty <- start(Java, "Robot.java", ModuleInputs.none)
      emptyInPython <- start(Python, "robot.py", ModuleInputs.none)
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

  private def main(text: String) = module("main.py", text)

  private val circle = module("kreis.py", "from turtle import *\n\nmaxRadius = 50\nzaehler = 0\n\n\nclass Kreis:\n    def __init__(self, radius: int):\n        self.radius = radius\n\n\n" +
    "def zeichneKreis(k: Kreis):\n    global zaehler\n    zaehler += 1\n    fd(k.radius)\n")

  /** The modules of a downloaded Python program by path. */
  private def downloaded(modules: TextBasedProgramModule*) =
    imported(file(ProgrammingStateTextBased(modules.toVector, Set(KnownDependencies.turtle)), Python)).map(_._1)

  test("each Python module is downloaded normalized, with the imports of what it uses from the others as a library's are written") {
    Future.traverse(Seq("from kreis import Kreis, zeichneKreis, maxRadius, zaehler\n\nk = Kreis(maxRadius)\nk.radius += 1\nzeichneKreis(k)\nprint(zaehler)\n",
      "import kreis\n\nk = kreis.Kreis(kreis.maxRadius)\nk.radius += 1\nkreis.zeichneKreis(k)\nprint(kreis.zaehler)\n")) { text =>
      downloaded(circle, main(text)).flatMap { files =>
        assert(files("kreis.py").contains("def zeichne_kreis(k: Kreis):\n    global zaehler\n    zaehler = zaehler + 1\n    turtle.forward(k.radius)"), files)
        assertEquals(files("main.py").trim, "import kreis\nfrom kreis import Kreis\n\nk: Kreis\ndef main():\n    global k\n    k = Kreis(kreis.max_radius)\n" +
          "    k.radius = k.radius + 1\n    kreis.zeichne_kreis(k)\n    print(kreis.zaehler)\nmain()")
        // Normalized once, a program stays as it is.
        downloaded(files.toSeq.collect { case (name, text) if name != "turtle.py" => module(name, text.trim) }*).map(again => assertEquals(again, files))
      }
    }.flatMap(_ =>
      // A class is known by its own name, so a variable may have the module's.
      downloaded(circle, main("from kreis import Kreis\nkreis = Kreis(3)\n"))).map(files =>
      assert(files("main.py").contains("from kreis import Kreis\n") && files("main.py").contains("    kreis = Kreis(3)"), files))
  }

  test("a module's function named in an f-string's format field keeps the modules as typed, a class is imported") {
    val circle = module("kreis.py", "class Kreis:\n    zahl = 3\n\n\ndef flaeche(r):\n    return 3 * r\n")
    for {
      function <- downloaded(circle, main("from kreis import flaeche\nprint(  f\"{flaeche(3):.2f}\")\n"))
      whole <- downloaded(circle, main("import kreis\nprint(  f\"{kreis.flaeche(3):.2f}\")\n"))
      owner <- downloaded(circle, main("from kreis import Kreis\nprint(  f\"{Kreis.zahl:.2f}\")\n"))
    } yield {
      assert(function("main.py").contains("from kreis import flaeche\nprint(  f\"{flaeche(3):.2f}\")"), function)
      assert(whole("main.py").contains("import kreis\nprint(  f\"{kreis.flaeche(3):.2f}\")"), whole)
      assert(owner("main.py").contains("from kreis import Kreis\n") && owner("main.py").contains("f\"{Kreis.zahl:.2f}\""), owner)
    }
  }

  test("what a program imports from a library stays imported, also where its source is kept as typed") {
    Future.traverse(Seq(
      // Python's math has more than the workbook's.
      "from math import *\nprint(sin(2))\n" -> Seq("import math\n", "print(math.sin(2))"),
      "from math import sqrt\nprint([sqrt(x) for x in [1, 4]])\n" -> Seq("import math\n", "print([math.sqrt(x) for x in [1, 4]])"),
      "from turtle import *\ndef ecke(n, laenge=3):\n    fd(laenge)\n    begin_fill()\necke(3)\n" ->
        Seq("import turtle\n", "def ecke(n, laenge=3):\n    turtle.fd(laenge)\n    turtle.begin_fill()"),
      // The fields of an f-string with a format, and of strings beside each other, name things too.
      "import math\nprint(f\"{math.pi:.2f}\")\n" -> Seq("import math\n", "print(f\"{math.pi:.2f}\")"),
      "import math\nprint(f\"{math.pi:{3 + 2}}\" \"!\")\n" -> Seq("import math\n", "f\"{math.pi:{3 + 2}}\" \"!\""),
      "from math import sqrt\nprint([f\"{sqrt(x)}\" for x in [4]])\n" -> Seq("import math\n", "f\"{math.sqrt(x)}\""),
      "from math import pi\nprint(  f\"{pi:.2f}\")\n" -> Seq("from math import pi\nprint(  f\"{pi:.2f}\")"),
      "import math as m\nprint(  f\"{m.pi:.3f}\")\n" -> Seq("import math as m\nprint(  f\"{m.pi:.3f}\")"),
      "from math import pi\nprint(  f\"a{pi}\" \"b\")\n" -> Seq("from math import pi\nprint(  f\"a{pi}\" \"b\")"),
      // A format is no name of Python's math.
      "from math import *\nx = sqrt(2)\nprint(f\"{x:e}\")\n" -> Seq("import math\n", "math.sqrt(2)", "f\"{x:e}\""),
      // The imported name is used before the program gives it its own value, or is one only then.
      "from math import pi\npi  =  round(pi, 2)\n" -> Seq("from math import pi\npi  =  round(pi, 2)"),
      "from random import *\nrandom  =  random()\n" -> Seq("from random import *\nrandom  =  random()"),
      "from math import *\nprint(  f\"{e:.2f}\")\ne = 3\n" -> Seq("from math import *\nprint(  f\"{e:.2f}\")"),
      "from math import *\nx = 0\nif x > 0:\n    e  =  1\nprint(e)\n" -> Seq("from math import *\nx = 0\nif x > 0:\n    e  =  1"),
      "from math import *\nx = 0\nif x > 0:\n    e = 1\nelse:\n    e = 2\nprint(e, sqrt(4))\n" -> Seq("import math\n", "print(e, math.sqrt(4))"),
      "from turtle import *\nfor i in range(4):\n    color = \"red\"\n    pencolor(color)\n" -> Seq("import turtle\n", "turtle.color(color)"),
      "from math import *\nmatch [1, 2]:\n    case [e, f] if e < f:\n        print(e, sin(f))\n" -> Seq("import math\n", "case [e, f] if e < f:", "print(e, math.sin(f))"),
      // A type hint names its class.
      "from turtle import Turtle\ndef los(t: Turtle):\n    t.forward(  3)\n" -> Seq("from turtle import Turtle\ndef los(t: Turtle):\n    t.forward(  3)"),
      // The program's own variable hides the module, and a function's import is no longer the module's.
      "from random import randint\nrandom  =  randint(1, 6)\n" -> Seq("from random import randint\nrandom  =  randint(1, 6)"),
      "import os\ndef ort():\n    return  os.getcwd()\nprint(ort())\n" -> Seq("import os\ndef ort():\n    return  os.getcwd()"))) { (text, kept) =>
      downloaded(main(text)).map(files => assert(kept.forall(files("main.py").contains), files))
    }
  }

  test("source kept as typed names the program's functions as the normalized modules define them") {
    val uses = "from kreis import flaecheVon, zeichneKreis\n\nergebnis = flaecheVon(2)\nalle = [flaecheVon(k) for k in [1, 2]]\nzeichneKreis(ergebnis)\n"
    // A list comprehension, a default value and a local named like a variable of another module have no shared form.
    downloaded(module("kreis.py", "def flaecheVon(r):\n    return  r * r\n\n\ndef zeichneKreis(k, farbe=1):\n    ergebnis  =  k\n    print(ergebnis)\n"), main(uses)).flatMap { files =>
      assert(files("kreis.py").contains("def flaecheVon(r: int) -> int:\n    return r * r\n") &&
        files("kreis.py").contains("def zeichneKreis(k, farbe=1):\n    ergebnis = k\n    print(ergebnis)"), files)
      assert(Seq("import kreis\n", "ergebnis = kreis.flaecheVon(2)\n", "alle = [kreis.flaecheVon(k) for k in [1, 2]]\n", "kreis.zeichneKreis(ergebnis)\n")
        .forall(files("main.py").contains), files)
      downloaded(files.toSeq.collect { case (name, text) if name != "turtle.py" => module(name, text.trim) }*).map(again => assertEquals(again, files))
    }
  }

  test("Python modules no import connects, or that do not run as one program, are downloaded as typed") {
    Future.traverse(Seq(
      // The variable hides the module whose function the program calls.
      Seq(circle, main("from kreis import *\nkreis = Kreis(3)\nzeichneKreis(kreis)\n")),
      // One program cannot tell functions of one name apart.
      Seq(circle, main("from kreis import *\nx  =  Kreis(3)\n"), module("offen.py", "def zeichneKreis(k):\n    pass")),
      // Each module has a variable of its own by one name.
      Seq(module("kreis.py", "wert  =  2.5"), main("import kreis\nwert  =  7\nprint(wert)")),
      // A module runs code only when it is started itself, or two modules run code.
      Seq(module("kreis.py", "def zeichne(r):\n    print(r)\nif __name__ == \"__main__\":\n    zeichne(5)"), main("import kreis\nkreis.zeichne( 3 )")),
      Seq(module("kreis.py", "print( 1 )"), main("import kreis\ndef zeichne():\n    print( 2 )")),
      Seq(module("a.py", "print( 1 )"), module("b.py", "print( 2 )")),
      // Another module's variable is set.
      Seq(circle, main("import kreis\nkreis.zaehler  =  3\n")),
      // A name is the other module's first, then its own.
      Seq(circle, main("from kreis import zaehler\nprint(zaehler)\nzaehler  =  3\n")),
      // The modules import each other.
      Seq(module("a.py", "import b\ndef eins():\n    return  b.zwei()"), module("b.py", "import a\ndef zwei():\n    return  a.eins()"))))(modules =>
       downloaded(modules*).map(files => modules.foreach(module =>
        assertEquals(files(module.id.name).trim, module.text.trim))))
  }

  test("each Java class stays in its file, and what normalizing leaves out is named") {
    val java = ProgrammingStateTextBased(Vector("Main.java" -> "class Main {\n    public static void main(String[] args) {\n        Turtle.fd(Helper.twice(5));\n    }\n}",
      "Farbe.java" -> "enum Farbe { ROT, BLAU }",
      "Helper.java" -> "/* Doubles numbers. */\n// Helps.\nclass Helper {\n    static int twice(int x) {\n        return 2 * x;\n    }\n}").map((name, text) =>
      TextBasedProgramModule(ModuleIdPathBased(name), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text)), Set(KnownDependencies.turtle))
    val normalized = ProgrammingStateConverter.normalization(java).get.state.modules.map(module => module.id.name -> module.text).toMap
    assert(normalized("Main.java").contains("Turtle.forward(Helper.twice(5))") && normalized("Helper.java").startsWith("// Helps.\nclass Helper") &&
      normalized("Farbe.java").trim == "enum Farbe {\n    ROT, BLAU\n}", normalized)
    ProgramDownload.consequence(java, Java, ProgrammingStateConverter.conversionAnalysis(java, Seq(Java), normalize = true)) match {
      case Some(Consequence.Changes(changes)) => assert(changes.exists(change => change.message.getInLanguage(English) == "Left out: /* Doubles numbers. */" &&
        change.location.exists(_.module.name == "Helper.java")), changes)
      case other => fail(other.toString)
    }
  }
}
