package it.evadid.vm.conversion.dependencies

import it.evadid.vm.modules.ArduinoFunctionality
import it.evadid.vm.modules.ArduinoFunctionality.{Kind, Operation}

/** The class `Arduino` the download of a Python or Java program adds, generated from the library's table
  * ([[ArduinoFunctionality.operations]]): constants as fields, commands that do nothing but wait for `delay`, reads that
  * answer 0 and `millis` the time since the program started. The board is simulated only where the program runs in the
  * workbook ([[it.evadid.vm.execution.BeProgramInterpreter]]).
  */
private[conversion] object ArduinoLibrary {
  private val constants = ArduinoFunctionality.operations.collect { case Operation(name, _, _, Kind.Constant(value)) => name -> value }
  private val functions = ArduinoFunctionality.operations.filterNot(_.isConstant)

  val python: String = {
    val fields = constants.map((name, value) => s"    $name = $value")
    val methods = functions.map { operation =>
      val body = operation.kind match {
        case Kind.Command if operation.name == "delay" => "Arduino.time.sleep(milliseconds / 1000)"
        case Kind.Command => "pass"
        case Kind.Clock => "return int((Arduino.time.monotonic() - Arduino._start) * 1000)"
        case _ => "return 0"
      }
      s"""    @staticmethod
         |    def ${operation.name}(${operation.parameters.mkString(", ")}):
         |        $body""".stripMargin
    }
    (Seq(s"class ${ArduinoFunctionality.moduleName}:", "    import time", "    _start = time.monotonic()") ++ fields ++
      methods.flatMap(Seq("", _))).mkString("\n")
  }

  val java: String = {
    val fields = constants.map((name, value) => s"    static final int $name = $value;")
    val methods = functions.map { operation =>
      val parameters = operation.parameters.map("int " + _).mkString(", ")
      val (result, body) = operation.kind match {
        case Kind.Command if operation.name == "delay" =>
          "void" -> "try { Thread.sleep(milliseconds); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }"
        case Kind.Command => "void" -> ""
        case Kind.Clock => "int" -> "return (int) ((System.nanoTime() - START) / 1000000);"
        case _ => "int" -> "return 0;"
      }
      s"    static $result ${operation.name}($parameters) {${if body.isEmpty then "" else s" $body "}}"
    }
    (Seq(s"class ${ArduinoFunctionality.moduleName} {", "    private static final long START = System.nanoTime();") ++ fields ++
      Seq("") ++ methods ++ Seq("}")).mkString("\n")
  }
}
