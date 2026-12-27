package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.{ModuleInputs, ProgramRun, ProgramRunRequest}
import it.evadid.vm.modules.{ArduinoCommand, BeModules}
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

class ArduinoLibrarySpec extends FunSuite {
  private val sketch =
    """int grenze = 500;
      |
      |void setup() {
      |    Serial.begin(9600);
      |    pinMode(LED_BUILTIN, OUTPUT);
      |}
      |
      |void loop() {
      |    int feuchte = analogRead(A0);
      |    if (feuchte < grenze) {
      |        digitalWrite(LED_BUILTIN, HIGH);
      |    }
      |    delay(1000);
      |    Serial.println(analogRead(A0) + millis());
      |}""".stripMargin

  private def text(state: it.evadid.vm.state.ProgrammingState) = state.asInstanceOf[ProgrammingStateTextBased].modules.head.text

  test("a sketch's library calls are recorded, its reads answer the pin's values in order") {
    val state = ProgrammingStateConverter.readState(sketch, ArduinoC).orThrow
    val inputs = ModuleInputs.none.withValues("Arduino", "A0", Vector(300, 700))
    val run = ProgramRun.of(state, ProgramRunRequest(inputs = inputs))
    assertEquals(run.log.entries.map(_.entry).collect { case it.evadid.vm.execution.ProgramLogEntry.Module(it.evadid.vm.modules.ModuleCommand.Arduino(command), _) => command }, Vector(
      ArduinoCommand("serialBegin", Seq(9600)), ArduinoCommand("pinMode", Seq(13, 1)), ArduinoCommand("analogRead", Seq(14), Some(300)),
      ArduinoCommand("digitalWrite", Seq(13, 1)), ArduinoCommand("delay", Seq(1000)), ArduinoCommand("analogRead", Seq(14), Some(700))))
    assertEquals(run.log.entries.map(_.entry.message).last, "1700\n")
  }

  test("Python and Java call the library through the class Arduino, and read back as the same sketch") {
    val state = ProgrammingStateConverter.readState(sketch, ArduinoC).orThrow
    val python = ProgrammingStateConverter.convertToLanguage(state, Python).orThrow
    assert(text(python).contains("Arduino.pinMode(Arduino.LED_BUILTIN, Arduino.OUTPUT)"), text(python))
    assert(text(python).contains("feuchte: int = Arduino.analogRead(Arduino.A0)"), text(python))
    val java = ProgrammingStateConverter.convertToLanguage(state, Java).orThrow
    assert(text(java).contains("Arduino.digitalWrite(Arduino.LED_BUILTIN, Arduino.HIGH);"), text(java))
    assertEquals(text(ProgrammingStateConverter.convertToLanguage(python, ArduinoC).orThrow), sketch)
  }
}
