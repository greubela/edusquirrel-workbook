package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, English}
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.javacode.BeToJava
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

  test("a sketch reads as the shared tree and writes as Python") {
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
    println(BeToPython.script(built.bound.program, English))
    println(BeToJava.program(built.bound.program, English))
    println(built.undefinedFunctions)
  }
}
