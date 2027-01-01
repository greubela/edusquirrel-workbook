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
import it.evadid.vm.execution.turtle.{TurtleOperation, TurtleOperations, TurtlePathBuilder}
import it.evadid.vm.modules.{ArduinoFunctionality, RobotFunctionality}
import it.evadid.vm.execution.robot.{RobotBridge, RobotWorld}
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
  * defines and which returns the call's JSON ([[it.evadid.vm.execution.python.PythonModuleStubs.Recorded]]); they draw
  * nothing. A query of the turtle ([[TurtleOperation.query]]) reports nothing, as in the interpreter: it answers from
  * the position the stubs keep ([[turtleMoves]]). Output needs no stub: the streams see every way a program writes.
  *
  *   - A converted program's turtle calls are written as calls of the stubs, e.g. `forward(100)` as
  *     `_eva_turtle.forward(100)` ([[converted]]).
  *   - Python as written keeps its files' texts, as rewriting its call sites could not follow aliases
  *     (`from turtle import *`, `t = turtle`); its prelude also binds the stubs as the module `turtle` and as the
  *     program's globals ([[written]]).
  *
  * Every prelude also binds the Arduino library as the class `Arduino` ([[arduino]]), which a converted program calls
  * instead of the class its download adds: its commands and reads report to `_eva_record` as `Arduino.<name>`, a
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

  /** The Python function `moved(turtle, operation, numbers)`: the turtle's x, y (pointing up) and heading after a call of
    * `operation` (its canonical name) with the recorded `numbers`; a call that fits no operation moves nothing, as it
    * draws nothing. These are the moves of [[TurtlePathBuilder]] a second time, so that the stubs know their position
    * themselves, as Python's own turtle does, and a run need not ask Scala in its middle. `TurtleQueriesInPythonSpec`
    * keeps both alike.
    */
  private val turtleMoves: String =
    s"""    def near_zero(value):
       |        # So that a turtle back at the start is there: 0, not -1.8e-14.
       |        return 0.0 if abs(value) < 1e-10 else value
       |
       |    def moved(turtle, operation, numbers):
       |        x, y, heading = turtle
       |
       |        def placed(to_x, to_y):
       |            return near_zero(to_x), near_zero(to_y), heading
       |
       |        def walked(distance):
       |            angle = math.radians(heading)
       |            return placed(x + math.cos(angle) * distance, y + math.sin(angle) * distance)
       |
       |        def turned(angle):
       |            return x, y, (heading + angle) % 360
       |
       |        def arc(side, radius, extent=360, steps=None):
       |            # Chords with half a turn before and after, as Python's turtle draws a circle.
       |            if steps is None:
       |                steps = 1 + int(min(11 + abs(radius) / 6, 59) * abs(extent) / 360)
       |            if not 1 <= steps <= ${Int.MaxValue} or steps != int(steps):
       |                raise ValueError(${ujson.Str(TurtlePathBuilder.invalidSteps).render()})
       |            turn = math.copysign(1, radius) * side * extent / steps
       |            chord = 2 * abs(radius) * math.sin(math.radians(extent / steps / 2))
       |            there = moved(turtle, "left", [turn / 2])
       |            for _ in range(int(steps)):
       |                there = moved(moved(there, "forward", [chord]), "left", [turn])
       |            return moved(there, "right", [turn / 2])
       |
       |        match operation, *numbers:
       |            case "forward", distance: return walked(distance)
       |            case "backward", distance: return walked(-distance)
       |            case "left", angle: return turned(angle)
       |            case "right", angle: return turned(-angle)
       |            case "setheading", angle: return x, y, angle % 360
       |            case "goto", to_x, to_y: return placed(to_x, to_y)
       |            case "setx", to_x: return placed(to_x, y)
       |            case "sety", to_y: return placed(x, to_y)
       |            case ("home",) | ("reset",): return 0.0, 0.0, 0.0
       |            case "circle", radius, *rest if len(rest) <= 2: return arc(1, radius, *rest)
       |            case "arc_left", radius, extent: return arc(1, radius, extent)
       |            case "arc_right", radius, extent: return arc(-1, radius, extent)
       |        return turtle""".stripMargin

  /** Python that binds [[module]] (also as the module `turtle`, so `import turtle` reaches the stubs); with
    * `globals`, also each stub as a global of the program, as Python as written calls them unqualified.
    */
  def prelude(globals: Boolean): String = {
    val names = ujson.Arr.from(turtleNames).render()
    val operations = turtleNames.flatMap(name => TurtleOperations.named(name).map(name -> _))
    val canonical = ujson.Obj.from(operations.map((name, operation) => name -> ujson.Str(operation.name))).render()
    val queries = ujson.Obj.from(operations.flatMap((name, operation) =>
      operation.query.map(query => name -> ujson.Num(query.ordinal)))).render()
    val bound = if globals then
      s"""for _eva_name in $module.__all__:
         |    globals().setdefault(_eva_name, getattr($module, _eva_name))
         |del _eva_name
         |""".stripMargin
    else ""
    s"""def _eva_stubs():
       |    import json
       |    import math
       |    import sys
       |    import types
       |    stubs = types.ModuleType("turtle")
       |$turtleMoves
       |    turtle = (0.0, 0.0, 0.0)
       |    canonical = $canonical
       |    def stub(name):
       |        def call(*args, **kwargs):
       |            nonlocal turtle
       |            turtle = moved(turtle, canonical[name], json.loads($record(name, args, kwargs))["numbers"])
       |        return call
       |    def query(index):
       |        return lambda: turtle[index]
       |    queries = $queries
       |    stubs.__all__ = $names
       |    for name in stubs.__all__:
       |        setattr(stubs, name, query(queries[name]) if name in queries else stub(name))
       |    sys.modules["turtle"] = stubs
       |    return stubs
       |$module = _eva_stubs()
       |del _eva_stubs
       |""".stripMargin + bound + arduino + robot
  }

  /** Python that binds the class `Arduino`, the stubs of the Arduino library, generated from its table
    * ([[ArduinoFunctionality.operations]]): constants as fields, commands and reads as static methods that report each
    * call, `millis` the delays so far. A read counts the reads of its operation and pin since the namespace was made,
    * as the interpreter does.
    */
  private[vm] lazy val arduino: String = {
    val name = ArduinoFunctionality.moduleName
    val constants = ArduinoFunctionality.operations.collect { case Operation(constant, _, Kind.Constant(value)) => s"    $constant = $value" }
    val pins = ujson.Obj.from(ArduinoFunctionality.operations.collect {
      case Operation(pin, _, Kind.Constant(value)) if pin.matches("A[0-9]") => value.toString -> ujson.Str(pin)
    }).render()
    val methods = ArduinoFunctionality.operations.filterNot(_.isConstant).map { operation =>
      val parameters = ArduinoFunctionality.method(operation).inputs.map(_.name.universalInterpretation())
      val arguments = parameters.map(_ + ", ").mkString
      val body = operation.kind match {
        case Kind.Command if operation.name == "delay" =>
          s"""$record("${arduinoCall(operation.name)}", ($arguments), {})
             |        state["clock"] += milliseconds""".stripMargin
        case Kind.Command => s"""$record("${arduinoCall(operation.name)}", ($arguments), {})"""
        case Kind.Clock => "return state[\"clock\"]"
        case _ =>
          s"""value = read("${operation.name}", ${parameters.head})
             |        $record("${arduinoCall(operation.name)}", ($arguments), {"answered": value})
             |        return value""".stripMargin
      }
      s"""    @staticmethod
         |    def ${operation.name}(${parameters.mkString(", ")}):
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

  /** What the robot stubs report a call as: `Robot.turn_left`. */
  def robotCall(operation: String): String = s"${RobotFunctionality.moduleName}.$operation"

  /** Python that binds the class `Robot`, the stubs of the robot library, generated from its table
    * ([[RobotFunctionality.operations]]): each spelling of an operation is a static method that applies the operation to
    * the run's world through the worker's bridge ([[RobotBridge]], the module `_eva_robot`), which holds the world's
    * rules, and reports the call, a query with its answer as 1 or 0. The world starts as the run's input
    * (`_eva_inputs`), kept as its JSON text; a refused action raises the world's reason.
    */
  private[vm] lazy val robot: String = {
    val spellings = ujson.Arr.from(RobotFunctionality.operations.flatMap(operation =>
      operation.spellings.filter(SourceNames.validName(_, Python)).map(spelling => ujson.Arr(spelling, operation.canonical, robotCall(operation.canonical))))).render()
    s"""def _eva_robot():
       |    import json
       |    state = {"world": $inputs.get("${RobotFunctionality.moduleName}")}
       |
       |    def operation(name, reported):
       |        def run():
       |            if state["world"] is None:
       |                raise RuntimeError(${ujson.Str(RobotWorld.noWorld).render()})
       |            import ${RobotBridge.module} as bridge
       |            result = json.loads(bridge.${RobotBridge.function}(state["world"], name))
       |            if "error" in result:
       |                raise RuntimeError(result["error"])
       |            state["world"] = result["world"]
       |            answered = result.get("answered")
       |            if answered is None:
       |                $record(reported, (), {})
       |                return None
       |            $record(reported, (), {"answered": 1 if answered else 0})
       |            return answered
       |        return staticmethod(run)
       |
       |    class ${RobotFunctionality.moduleName}:
       |        pass
       |
       |    for spelling, name, reported in $spellings:
       |        setattr(${RobotFunctionality.moduleName}, spelling, operation(name, reported))
       |    return ${RobotFunctionality.moduleName}
       |${RobotFunctionality.moduleName} = _eva_robot()
       |del _eva_robot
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
      case call: BeFunctionCall => TurtleOperations.isTurtleMethod(call.signature)
      case _ => false
    })(applied).toVector

  private def applied: Diagnostic = AppliedPattern.unlocated(info, info.description)
}
