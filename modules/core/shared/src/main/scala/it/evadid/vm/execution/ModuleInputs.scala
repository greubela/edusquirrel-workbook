package it.evadid.vm.execution

import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.{BeModules, RobotFunctionality}
import upickle.default.ReadWriter
import upickle.implicits.key

/** What one predefined module is given before a run, whatever engine runs it. */
enum ModuleInput derives ReadWriter {
  /** The values an Arduino pin's reads answer (`"A0"` → its values in order): the `n`-th read of a pin answers its `n`-th
    * value, every later read its last; a pin without values answers 0 ([[ModuleInputs.answer]]).
    */
  @key("Pins") case Pins(values: Map[String, Vector[Double]])

  /** The world the robot starts in. */
  @key("World") case World(world: RobotWorld)

  /** This input as the Python runtime takes it: the pins as a dictionary of lists, a world as its JSON text, which the
    * robot's stubs pass to the worker's bridge ([[it.evadid.vm.execution.robot.RobotBridge]]).
    */
  def python: ujson.Value = this match {
    case Pins(values) => ujson.Obj.from(values.map((pin, numbers) => pin -> ujson.Arr.from(numbers.map(ujson.Num(_)))))
    case World(world) => ujson.Str(JsonText.write(world))
  }
}

/** What the predefined modules are given in a run, by module name ([[it.evadid.vm.modules.BeModule.name]]), and `lines`,
  * the run's input, which reading a line takes one after another ([[it.evadid.vm.code.defining.BeIntrinsic.ReadLine]]);
  * a read past the last one fails the run. Part of a run's request ([[ProgramRunRequest.inputs]]), so that runs with
  * the same inputs share a run.
  */
final case class ModuleInputs(byModule: Map[String, ModuleInput] = Map.empty, lines: Vector[String] = Vector.empty)
    derives ReadWriter {
  private def pins(module: String): Map[String, Vector[Double]] = byModule.get(module).collect { case ModuleInput.Pins(values) => values }
    .getOrElse(Map.empty)

  /** What the read numbered `read` (from 0) of `input` of `module` answers. */
  def answer(module: String, input: String, read: Int): Double = {
    val known = pins(module).getOrElse(input, Vector.empty)
    known.lift(read).orElse(known.lastOption).getOrElse(0.0)
  }

  /** The `index`-th line (from 0) of the input, if there is one. */
  def line(index: Int): Option[String] = lines.lift(index)

  /** The world `module` starts in, if it was given one. */
  def world(module: String): Option[RobotWorld] = byModule.get(module).collect { case ModuleInput.World(world) => world }

  /** Why `program` cannot run with these inputs, none where it can: a program that calls the robot needs a world. The one
    * place both engines ask before a run starts ([[ProgramRun.of]], `ProgramTraceAnnotator.unsupported`), so that such a
    * run is unrunnable, not an error of the program.
    */
  def missing(program: BeExpression): Option[String] =
    Option.when(world(RobotFunctionality.moduleName).isEmpty && program.moduleCalls(BeModules.Robot).nonEmpty)(RobotWorld.noWorld)

  /** These inputs as the Python runtime takes them ([[it.evadid.vm.execution.python.PythonRuntime]]'s `inputs`): a
    * dictionary `{module: input}` ([[ModuleInput.python]]) with the lines under [[ModuleInputs.linesKey]], written as
    * JSON, which Python reads as the same literal.
    */
  def python: String = JsonText.render(ujson.Obj.from(byModule.map((module, input) => module -> input.python) ++
    Option.when(lines.nonEmpty)(ModuleInputs.linesKey -> ujson.Arr.from(lines.map(ujson.Str(_))))))

  /** These inputs with `values` for the pin `input` of `module`. */
  def withValues(module: String, input: String, values: Vector[Double]): ModuleInputs =
    copy(byModule = byModule.updated(module, ModuleInput.Pins(pins(module).updated(input, values))))

  /** These inputs with `world` as the world `module` starts in. */
  def withWorld(module: String, world: RobotWorld): ModuleInputs = copy(byModule = byModule.updated(module, ModuleInput.World(world)))
}

object ModuleInputs {
  /** No input given: every read answers 0, and the robot has no world. */
  val none: ModuleInputs = ModuleInputs()

  /** Why a run that reads past the last line of its input fails, as Python says it. */
  val endOfInput = "EOFError: EOF when reading a line"

  /** The key of the input's lines in [[ModuleInputs.python]], which names no module. */
  val linesKey = "_lines"
}
