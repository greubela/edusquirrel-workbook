package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.layer.{AppliedPattern, Pipeline, PipelineLayer, PipelineStepInfo, PatternInfo, StepResult, SyncPipeline}
import it.evadid.vm.conversion.pythoncode.PythonModuleWriter
import it.evadid.vm.execution.ProgramFile
import it.evadid.vm.execution.python.PythonRuntime
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.modules.ArduinoFunctionality
import it.evadid.vm.modules.ArduinoFunctionality.{Kind, Operation}
import it.evadid.vm.state.ProgrammingStateBeExpression
import upickle.default.ReadWriter

/** A program as Python runs it observably ([[ExecutionRecording]]): `prelude`, which binds the recording stubs, then
  * the program's `files` in order. All run in one namespace, each file compiled apart under its own name, so its lines
  * keep their numbers.
  */
final case class ExecutionModule(prelude: String, files: Vector[ProgramFile]) derives ReadWriter

/** Execution Python: the program's code written so that each call of a predefined module goes to a recording stub,
  * the pattern `execution-recording`. The stubs (the module [[module]], generated from the turtle's operation table,
  * [[TurtleOperations]]) report each call to `_eva_record(name, args, kwargs)`, which the runtime that runs the program
  * defines; they draw nothing. Output needs no stub: the streams see every way a program writes.
  *
  *   - A converted program's turtle calls are written as calls of the stubs, e.g. `forward(100)` as
  *     `_eva_turtle.forward(100)` ([[converted]]).
  *   - Python as written keeps its files' texts, as rewriting its call sites could not follow aliases
  *     (`from turtle import *`, `t = turtle`); its prelude also binds the stubs as the module `turtle` and as the
  *     program's globals ([[written]]).
  *
  * Every prelude also binds the Arduino library as the class `Arduino` ([[arduino]]), which a converted program calls
  * instead of the class its Python form defines: its commands and reads report to `_eva_record` as `Arduino.<name>`, a
  * read answering its pin's next value from `_eva_inputs` ([[inputs]], as [[it.evadid.vm.execution.ModuleInputs]]
  * answers) with the value as the keyword `answered`; `millis` answers the delays so far.
  */
object ExecutionRecording {
  val id = "execution-recording"

  /** The recording stub module calls go to. */
  val module = "_eva_turtle"

  /** The function the stubs report a call to, `_eva_record(name, args, kwargs)`: the runtime's. */
  val record = "_eva_record"

  private val info = PatternInfo(id, relevant = false)
  private val stepInfo = PipelineStepInfo(id, PipelineLayer.Writing)

  /** The values a run's reads answer, `{module: {input: [values]}}`, bound by the runtime that runs the program. */
  val inputs = "_eva_inputs"

  /** What the Arduino stubs report a call as: `Arduino.pinMode`. */
  def arduinoCall(operation: String): String = s"${ArduinoFunctionality.moduleName}.$operation"

  /** The stubs' functions: every Python spelling of each turtle operation. */
  val turtleNames: Seq[String] = TurtleOperations.operations.flatMap(operation => operation.name +: (operation.aliases ++ operation.pythonName))
    .distinct.filter(name => SourceNames.validName(name, Python)).sorted

  /** Python that binds [[module]] (also as the module `turtle`, so `import turtle` reaches the stubs); with
    * `globals`, also each stub as a global of the program, as Python as written calls them unqualified.
    */
  def prelude(globals: Boolean): String = {
    val names = ujson.Arr.from(turtleNames).render()
    val bound = if globals then
      s"""for _eva_name in $module.__all__:
         |    globals().setdefault(_eva_name, getattr($module, _eva_name))
         |del _eva_name
         |""".stripMargin
    else ""
    s"""def _eva_stubs():
       |    import sys
       |    import types
       |    stubs = types.ModuleType("turtle")
       |    def stub(name):
       |        def call(*args, **kwargs):
       |            $record(name, args, kwargs)
       |        return call
       |    stubs.__all__ = $names
       |    for name in stubs.__all__:
       |        setattr(stubs, name, stub(name))
       |    sys.modules["turtle"] = stubs
       |    return stubs
       |$module = _eva_stubs()
       |del _eva_stubs
       |""".stripMargin + bound + arduino
  }

  /** Python that binds the class `Arduino`, the stubs of the Arduino library, generated from its table
    * ([[ArduinoFunctionality.operations]]): constants as fields, commands and reads as static methods that report each
    * call, `millis` the delays so far. A read counts the reads of its operation and pin since the namespace was made,
    * as the interpreter does.
    */
  private[vm] lazy val arduino: String = {
    val name = ArduinoFunctionality.moduleName
    val constants = ArduinoFunctionality.operations.collect { case Operation(constant, _, _, Kind.Constant(value)) => s"    $constant = $value" }
    val pins = ujson.Obj.from(ArduinoFunctionality.operations.collect {
      case Operation(pin, _, _, Kind.Constant(value)) if pin.matches("A[0-9]") => value.toString -> ujson.Str(pin)
    }).render()
    val methods = ArduinoFunctionality.operations.filterNot(_.isConstant).map { operation =>
      val parameters = operation.parameters.mkString(", ")
      val arguments = operation.parameters.map(_ + ", ").mkString
      val body = operation.kind match {
        case Kind.Command if operation.name == "delay" =>
          s"""$record("${arduinoCall(operation.name)}", ($arguments), {})
             |        state["clock"] += milliseconds""".stripMargin
        case Kind.Command => s"""$record("${arduinoCall(operation.name)}", ($arguments), {})"""
        case Kind.Clock => "return state[\"clock\"]"
        case _ =>
          s"""value = read("${operation.name}", ${operation.parameters.head})
             |        $record("${arduinoCall(operation.name)}", ($arguments), {"answered": value})
             |        return value""".stripMargin
      }
      s"""    @staticmethod
         |    def ${operation.name}($parameters):
         |        $body""".stripMargin
    }
    s"""def _eva_arduino():
       |    state = {"clock": 0, "reads": {}}
       |    pins = $pins
       |
       |    def read(operation, pin):
       |        whole = type(pin) is int or type(pin) is float and pin == int(pin)
       |        key = pins.get(str(int(pin)), str(int(pin))) if whole else str(pin)
       |        values = $inputs.get("$name", {}).get(key, [])
       |        count = state["reads"].get((operation, key), 0)
       |        state["reads"][(operation, key)] = count + 1
       |        value = values[min(count, len(values) - 1)] if values else 0
       |        return int(value) if value == int(value) else value
       |
       |    class $name:
       |${(constants ++ methods.flatMap(Seq("", _))).mkString("\n").linesIterator.map(line => if line.isEmpty then line else "    " + line).mkString("\n")}
       |
       |    return $name
       |$name = _eva_arduino()
       |del _eva_arduino
       |""".stripMargin
  }

  /** Python as written as execution Python: its files, after the prelude that binds the stubs as `turtle` and globals. */
  val written: SyncPipeline[Vector[ProgramFile], ExecutionModule] = Pipeline.syncFromFunction(stepInfo) { (files: Vector[ProgramFile]) =>
    StepResult.Succeeded(ExecutionModule(prelude(globals = true), files), Vector(applied))
  }

  /** A converted program as execution Python: written as one module ([[PythonModuleWriter]] with the recording stubs),
    * each part Python cannot run raising where a run reaches it ([[RunnableSource]]).
    */
  def converted(program: ProgrammingStateBeExpression): SyncPipeline[Unit, ExecutionModule] = {
    val writer = PythonModuleWriter(Some(module), PipelineStepInfo("be-to-execution-python", PipelineLayer.Writing))
    Pipeline.syncFromFunction(stepInfo)((_: Unit) => StepResult.Succeeded(RunnableSource.prepared(program), Vector.empty))
      .andThen(RunnableSource.module(writer).map(text => ExecutionModule(prelude(globals = false), Vector(ProgramFile(PythonRuntime.programFile, text)))))
  }

  /** The report of the recording stubs a converted `expression` calls: one, where it calls the turtle at all. */
  private[conversion] def recordedCalls(expression: BeExpression): Vector[Diagnostic] =
    Option.when(expression.subtree.exists {
      case call: BeFunctionCall => TurtleOperations.isTurtleMethod(call.funcDef)
      case _ => false
    })(applied).toVector

  private def applied: Diagnostic = AppliedPattern.unlocated(info, info.description)
}
