package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, English}
import it.evadid.vm.conversion.Pipelines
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

  test("a sketch with a struct, an array, C's division and remainder and console output reads as the shared tree") {
    val sketch =
      """struct Pflanze {
        |  int pin;
        |  int grenze;
        |};
        |
        |Pflanze basilikum = {2, 300};
        |int werte[3];
        |
        |bool istTrocken(Pflanze p, int feuchte) {
        |  return feuchte < p.grenze;
        |}
        |
        |void setup() {
        |  Serial.begin(9600);
        |  for (int i = 0; i < 3; i++) {
        |    werte[i] = i * 7 / 2;
        |  }
        |}
        |
        |void loop() {
        |  int feuchte = werte[2] % 4;
        |  if (istTrocken(basilikum, feuchte)) {
        |    Serial.println("trocken");
        |  } else {
        |    Serial.print(feuchte);
        |  }
        |}
        |""".stripMargin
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
        |    serial.begin(9600)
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
    // The Arduino library follows with its own commit.
    assertEquals(built.undefinedFunctions, Vector("Serial.begin"))
  }
}
