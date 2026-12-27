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
    ParsedProgramBuilder(ArduinoC).build(shared, KnownDependencies.libraries)
  }

  private val sketch =
      """struct Pflanze {
        |    int pin;
        |    int grenze;
        |};
        |
        |Pflanze basilikum = {2, 300};
        |int werte[3];
        |
        |bool istTrocken(Pflanze p, int feuchte) {
        |    return feuchte < p.grenze;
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
        |    if (istTrocken(basilikum, feuchte)) {
        |        Serial.println("trocken");
        |    } else {
        |        Serial.print(feuchte);
        |    }
        |}
        |""".stripMargin

  test("a sketch with a struct, an array, C's division and remainder and console output reads as the shared tree") {
    val built = read(sketch)
    assertEquals(BeToPython.script(built.bound.program, English),
      """import math
        |
        |class Pflanze:
        |    grenze: int
        |    pin: int
        |
        |    def __init__(self, pin: int, grenze: int):
        |        self.pin = pin
        |        self.grenze = grenze
        |basilikum: Pflanze = Pflanze(2, 300)
        |werte: list[int] = [0] * 3
        |def ist_trocken(p: Pflanze, feuchte: int) -> bool:
        |    return feuchte < p.grenze
        |def setup():
        |    for i in range(3):
        |        werte[i] = int(i * 7 / 2)
        |def loop():
        |    feuchte: int = int(math.fmod(werte[2], 4))
        |    if ist_trocken(basilikum, feuchte):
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

  test("a Python program writes as Arduino C, which reads as the same program") {
    val python =
      """def gruss(name: str, mal: int) -> str:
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

  test("a sketch is a state of its own: converted to Python and back, and drawn with its structs") {
    val state = ProgrammingStateConverter.readState(sketch, ArduinoC).orThrow
    val python = ProgrammingStateConverter.convertToLanguage(state, Python).orThrow
    assert(python.asInstanceOf[ProgrammingStateTextBased].modules.head.text.contains("def ist_trocken(p: Pflanze, feuchte: int) -> bool:"))
    val back = ProgrammingStateConverter.convertToLanguage(python, ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assert(back.modules.head.text.startsWith("struct Pflanze {"), back.modules.head.text)
    val diagram = ModuleCodeUmlDiagram(state.asInstanceOf[ProgrammingStateTextBased])
    assertEquals(diagram.classes.map(_.name), Seq("__main__", "Pflanze"))
    assertEquals(diagram.classes.head.functions.map(_.name), Seq("istTrocken", "setup", "loop"))
  }

  test("a blank sketch reads as the empty program, its setup()") {
    val blank = ProgrammingStateConverter.readState("", ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(blank.modules.head.text, ProgrammingStateTextBased.emptyProgramText(ArduinoC))
    assert(blank.modules.head.text.contains("void setup()"), blank.modules.head.text)
  }
}
