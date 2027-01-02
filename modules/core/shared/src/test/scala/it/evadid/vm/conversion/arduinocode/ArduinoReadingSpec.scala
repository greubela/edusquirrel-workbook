package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, English, Python}
import it.evadid.vm.conversion.{Pipelines, ProgrammingStateConverter}
import it.evadid.vm.conversion.views.ModuleCodeUmlDiagram
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.Pipeline
import it.evadid.vm.conversion.pythoncode.BeToPython
import munit.FunSuite

class ArduinoReadingSpec extends FunSuite {
  private def read(source: String) = {
    val modules = ArduinoFrontend.single(source)
    val neutral = Pipeline.each(ArduinoFrontend.parse.andThen(ArduinoFrontend.local).adaptedFrom[it.evadid.vm.conversion.project.TextBasedProgramModule](Vector(_)))
      .andThen(ArduinoFrontend.resolving)(modules).orThrow
    val shared = Pipelines.neutralReading(neutral).orThrow
    ParsedProgramBuilder(ArduinoProfile).build(shared, KnownDependencies.libraries)
  }

  private val sketch =
      """int grenze = 300;
        |int werte[3];
        |
        |bool istTrocken(int feuchte) {
        |    return feuchte < grenze;
        |}
        |
        |void setup() {
        |    for (int i = 0; i < 3; i++) {
        |        werte[i] = i * 7 / 2;
        |    }
        |}
        |
        |void loop() {
        |    int feuchte = werte[2] % 4;
        |    if (istTrocken(feuchte)) {
        |        Serial.println("trocken");
        |    } else {
        |        Serial.print(feuchte);
        |    }
        |}
        |""".stripMargin

  test("what binding keeps as written of a sketch is Arduino C") {
    val kept = read("void setup() {\n    String text = \"an\";\n    text.blinke(true && !false);\n}\n").bound.program.subtree.collect {
      case unsupported: it.evadid.vm.code.errors.BeExpressionUnsupported => unsupported.originalSource
    }.toVector
    assertEquals(kept, Vector("text.blinke(true && !false)"))
  }

  test("a sketch with an array, C's division and remainder and console output reads as the shared tree") {
    val built = read(sketch)
    assertEquals(BeToPython.script(built.bound.program, English),
      """import math
        |
        |grenze: int = 300
        |werte: list[int] = [0] * 3
        |def ist_trocken(feuchte: int) -> bool:
        |    return feuchte < grenze
        |def setup():
        |    for i in range(3):
        |        werte[i] = int(i * 7 / 2)
        |def loop():
        |    feuchte: int = int(math.fmod(werte[2], 4))
        |    if ist_trocken(feuchte):
        |        print("trocken")
        |    else:
        |        print(feuchte, end="")
        |setup()
        |loop()""".stripMargin)
    assertEquals(built.undefinedFunctions, Vector.empty)
    // Written back, the sketch is its normalized form.
    assertEquals(BeToArduino.program(built.bound.program, English).text, sketch.trim
      .replace("i++", "i = i + 1"))
  }

  test("an array of arrays starts with rows of their own") {
    val python = BeToPython.script(read("int feld[2][3];\n\nvoid setup() {\n    feld[0][1] = 4;\n}\n").bound.program, English)
    assert(python.contains("feld: list[list[int]] = [[0] * 3 for _ in range(2)]") && python.contains("feld[0][1] = 4"), python)
    val namedSize = ProgrammingStateConverter.readState("int feld[2][N];\n\nvoid setup() {\n}\n", ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    val reasons = ProgrammingStateConverter.unsupported(namedSize).map(_.text)
    assert(reasons.size == 1 && reasons.head.contains("reasonarrayitemsneeded"), reasons)
    def reason(declaration: String) = ProgrammingStateConverter.unsupported(
      ProgrammingStateConverter.readState(s"struct Point { int x; };\n$declaration\n\nvoid setup() {\n}\n", ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]).map(_.text)
    assert(reason("int a[2][3][4];").exists(_.contains("reasonconstruct")) && !reason("int a[2][3][4];").exists(_.contains("reasontableparts")), reason("int a[2][3][4];"))
    assert(!reason("Point p[2][3];").exists(_.contains("reasontableparts")), reason("Point p[2][3];"))
  }

  test("an array of texts starts with empty texts") {
    val python = BeToPython.script(read("char words[3][10];\n\nvoid setup() {\n    Serial.println(words[0]);\n}\n").bound.program, English)
    assert(python.contains("words: list[str] = [\"\"] * 3"), python)
  }

  test("a part up to a text's end computes its text once") {
    val program = it.evadid.vm.conversion.ReadText.python("def phrase():\n    return 'squirrel'\n\nprint(phrase()[2:])\nprint(phrase()[0:2])\n").orThrow.program.expression
    val written = BeToArduino.program(program, English).text
    assert(written.contains("phrase().substring(2))") && written.contains("phrase().substring(0, 2)"), written)
  }

  test("a Python program writes as Arduino C, which reads as the same program") {
    val python =
      """from random import randint
        |def gruss(name: str, mal: int) -> str:
        |    text = "Hallo " + name
        |    for i in range(mal):
        |        text = text + "!"
        |    return text
        |
        |
        |def main():
        |    zahl = randint(1, 6)
        |    print(gruss("Ada", zahl % 3), len(gruss("Bo", 2)))
        |    while zahl > 0 and zahl != 4:
        |        zahl = zahl - 1
        |    print(str(zahl) + " Punkte", end="")
        |
        |
        |main()
        |""".stripMargin
    val program = it.evadid.vm.conversion.ReadText.python(python).orThrow.program.expression
    val sketch = BeToArduino.program(program, English).text
    assertEquals(sketch,
      """String gruss(String name, int mal) {
        |    String text = String("Hallo ") + name;
        |    for (int i = 0; i < mal; i = i + 1) {
        |        text = text + "!";
        |    }
        |    return text;
        |}
        |
        |void setup() {
        |    int zahl = random(1, 6 + 1);
        |    Serial.println(gruss("Ada", ((zahl % 3) + 3) % 3) + " " + gruss("Bo", 2).length());
        |    while (zahl > 0 && zahl != 4) {
        |        zahl = zahl - 1;
        |    }
        |    Serial.print(String(zahl) + " Punkte");
        |}""".stripMargin)
    assertEquals(BeToArduino.program(read(sketch).bound.program, English).text, sketch)
  }

  test("a sketch is a state of its own: converted to Python and back, and drawn with its functions") {
    val state = ProgrammingStateConverter.readState(sketch, ArduinoC).orThrow
    val python = ProgrammingStateConverter.convertToLanguage(state, Python).orThrow
    assert(python.asInstanceOf[ProgrammingStateTextBased].modules.head.text.contains("def ist_trocken(feuchte: int) -> bool:"))
    val back = ProgrammingStateConverter.convertToLanguage(python, ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assert(back.modules.head.text.contains("int grenze = 300;\nint werte[3];") || back.modules.head.text.contains("int werte[3];\nint grenze = 300;"), back.modules.head.text)
    val diagram = ModuleCodeUmlDiagram(state.asInstanceOf[ProgrammingStateTextBased])
    assertEquals(diagram.classes.map(_.name), Seq("__main__"))
    assertEquals(diagram.classes.head.functions.map(_.name), Seq("istTrocken", "setup", "loop"))
  }

  test("structs are not supported for now: a sketch keeps them as text, and a Python class has no Arduino C form") {
    val withStruct = "struct Pflanze {\n    int pin;\n};\n\nPflanze basilikum = {2};\n\nvoid setup() {\n    Serial.println(basilikum.pin);\n}\n"
    val state = ProgrammingStateConverter.readState(withStruct, ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(state.modules.head.text, withStruct.trim)
    val reasons = ProgrammingStateConverter.unsupported(state).map(_.text)
    assertEquals(reasons.size, 3, reasons)
    assert(reasons.forall(_.contains("reasonarduinostructs")), reasons)
    val python = ProgrammingStateConverter.readState("class Pflanze:\n    pin: int = 2\n", Python).orThrow
    assert(ProgrammingStateConverter.convertToLanguage(python, ArduinoC).toOption.isEmpty)
  }

  test("a blank sketch reads as the empty program, its setup()") {
    val blank = ProgrammingStateConverter.readState("", ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(blank.modules.head.text, ProgrammingStateTextBased.emptyProgramText(ArduinoC, Set.empty))
    assert(blank.modules.head.text.contains("void setup()"), blank.modules.head.text)
  }
}
