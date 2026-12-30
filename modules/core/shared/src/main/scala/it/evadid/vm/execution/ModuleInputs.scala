package it.evadid.vm.execution

import upickle.default.ReadWriter

/** What a predefined module's reads answer in a run, whatever engine runs it: for each module (by its name,
  * [[it.evadid.vm.modules.BeModule.name]]) and each of its inputs (an Arduino pin, `"A0"`) a sequence of values. The
  * `n`-th read of an input answers its `n`-th value, every later read its last; an input without values answers 0
  * ([[answer]]). `lines` are the run's input, which reading a line takes one after another
  * ([[it.evadid.vm.code.defining.BeIntrinsic.ReadLine]]); a read past the last one fails the run. Part of a run's
  * request ([[ProgramRunRequest.inputs]]), so that runs with the same inputs share a run.
  */
final case class ModuleInputs(byModule: Map[String, Map[String, Vector[Double]]] = Map.empty, lines: Vector[String] = Vector.empty)
    derives ReadWriter {
  /** The values `input` of `module` answers, in order. */
  def values(module: String, input: String): Vector[Double] = byModule.get(module).flatMap(_.get(input)).getOrElse(Vector.empty)

  /** What the read numbered `read` (from 0) of `input` of `module` answers. */
  def answer(module: String, input: String, read: Int): Double = {
    val known = values(module, input)
    known.lift(read).orElse(known.lastOption).getOrElse(0.0)
  }

  /** The `index`-th line (from 0) of the input, if there is one. */
  def line(index: Int): Option[String] = lines.lift(index)

  /** These inputs as the Python runtime takes them ([[it.evadid.vm.execution.python.PythonRuntime]]'s `inputs`): a
    * dictionary `{module: {input: [values]}}` with the lines under [[linesKey]], written as JSON, which Python reads as
    * the same literal.
    */
  def python: String = ujson.Obj.from(byModule.map((module, inputs) =>
    module -> ujson.Obj.from(inputs.map((input, values) => input -> ujson.Arr.from(values.map(ujson.Num(_)))))) ++
    Option.when(lines.nonEmpty)(ModuleInputs.linesKey -> ujson.Arr.from(lines.map(ujson.Str(_))))).render()

  /** These inputs with `values` for `input` of `module`. */
  def withValues(module: String, input: String, values: Vector[Double]): ModuleInputs =
    copy(byModule = byModule.updated(module, byModule.getOrElse(module, Map.empty).updated(input, values)))
}

object ModuleInputs {
  /** No input given: every read answers 0. */
  val none: ModuleInputs = ModuleInputs()

  /** Why a run that reads past the last line of its input fails, as Python says it. */
  val endOfInput = "EOFError: EOF when reading a line"

  /** The key of the input's lines in [[ModuleInputs.python]], which names no module. */
  val linesKey = "_lines"
}
