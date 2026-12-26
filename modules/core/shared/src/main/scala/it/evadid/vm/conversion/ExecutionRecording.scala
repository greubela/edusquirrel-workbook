package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.layer.{AppliedPattern, Pipeline, PipelineLayer, PipelineStepInfo, PatternInfo, StepResult, SyncPipeline}
import it.evadid.vm.conversion.pythoncode.PythonModuleWriter
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.state.ProgrammingStateBeExpression
import upickle.default.ReadWriter

/** A program as Python runs it observably ([[ExecutionRecording]]): `prelude`, which binds the recording stubs, then
  * the program's `source`. Both run in one namespace, the prelude apart, so the source keeps its line numbers.
  */
final case class ExecutionModule(prelude: String, source: String) derives ReadWriter

/** Execution Python: the program's code written so that each call of a predefined module goes to a recording stub,
  * the pattern `execution-recording`. The stubs (the module [[module]], generated from the turtle's operation table,
  * [[TurtleOperations]]) report each call to `_eva_record(name, args, kwargs)`, which the runtime that runs the program
  * defines; they draw nothing. Output needs no stub: the streams see every way a program writes.
  *
  *   - A converted program's turtle calls are written as calls of the stubs, e.g. `forward(100)` as
  *     `_eva_turtle.forward(100)` ([[converted]]).
  *   - Python as written keeps its text, as rewriting its call sites could not follow aliases (`from turtle import *`,
  *     `t = turtle`); its prelude also binds the stubs as the module `turtle` and as the program's globals ([[written]]).
  */
object ExecutionRecording {
  val id = "execution-recording"

  /** The recording stub module calls go to. */
  val module = "_eva_turtle"

  /** The function the stubs report a call to, `_eva_record(name, args, kwargs)`: the runtime's. */
  val record = "_eva_record"

  private val info = PatternInfo(id, relevant = false)
  private val stepInfo = PipelineStepInfo(id, PipelineLayer.Writing)

  /** The stubs' functions: every Python spelling of each turtle operation. */
  val turtleNames: Seq[String] = TurtleOperations.operations.flatMap(operation => operation.name +: (operation.aliases ++ operation.pythonName))
    .distinct.filter(name => name.matches("[A-Za-z_][A-Za-z0-9_]*") && !keywords(name)).sorted

  private def keywords: Set[String] = Set("False", "None", "True", "and", "as", "assert", "async", "await", "break", "class",
    "continue", "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is",
    "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield")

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
       |""".stripMargin + bound
  }

  /** Python as written as execution Python: its text, after the prelude that binds the stubs as `turtle` and globals. */
  val written: SyncPipeline[String, ExecutionModule] = Pipeline.syncFromFunction(stepInfo) { (text: String) =>
    StepResult.Succeeded(ExecutionModule(prelude(globals = true), text), Vector(applied))
  }

  /** A converted program as execution Python: written as one module ([[PythonModuleWriter]] with the recording stubs),
    * each part Python cannot run raising where a run reaches it ([[RunnableSource]]).
    */
  def converted(program: ProgrammingStateBeExpression): SyncPipeline[Unit, ExecutionModule] = {
    val writer = PythonModuleWriter(Some(module), PipelineStepInfo("be-to-execution-python", PipelineLayer.Writing))
    Pipeline.syncFromFunction(stepInfo)((_: Unit) => StepResult.Succeeded(program.copy(expression = RunnableSource.raising(program.expression)), Vector.empty))
      .andThen(writer.written(English).map(written => ExecutionModule(prelude(globals = false), RunnableSource.withDefinition(writer.whole(written)))))
  }

  /** The report of the recording stubs a converted `expression` calls: one, where it calls the turtle at all. */
  private[conversion] def recordedCalls(expression: BeExpression): Vector[Diagnostic] =
    Option.when(expression.subtree.exists {
      case call: BeFunctionCall => TurtleOperations.isTurtleMethod(call.funcDef)
      case _ => false
    })(applied).toVector

  private def applied: Diagnostic = AppliedPattern.unlocated(info, info.description)
}
