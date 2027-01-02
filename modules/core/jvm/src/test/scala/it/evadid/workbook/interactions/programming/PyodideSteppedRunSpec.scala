package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.execution.python.{StepFrame, StepInstance, StepVariable}
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramLine, ProgramLogEvent, ProgramLogKind, ProgramEngine, ProgramRunRecord, ProgramRecording, ProgramRunRequest}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.workbook.interactions.programming.forms.{ExecutionWorker, ProgramFormCommands, ProgramForms, ProgramWorkers}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration

/** Stepped runs of Python programs ([[ProgramRunRequest.recording]]) in a local CPython as the worker runs them
  * ([[CPythonRuntime]]).
  */
class PyodideSteppedRunSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  override def munitIgnore: Boolean = !CPythonRuntime.available

  private val execution = new TestExecutionContext() {
    private val client = CPythonRuntime.programClient

    override lazy val programs: ProgramForms =
      ProgramForms(ProgramFormCommands.execution, ProgramWorkers(isolated = _ => Some(ExecutionWorker(client, () => ()))))
  }

  /** The steps of `program`, joined from its parts as an answer's annotation joins them (also when it ends as the
    * answer's result, [[FeedbackRun.Ended]]), and the reason it did not complete.
    */
  private def steps(program: ProgrammingState, maxSteps: Int = ExecutionLimits.defaultRecordedSteps): Future[(ProgramRunRecord.Stepped, Option[String])] = {
    val request = AnnotationRequest.Run(ProgramRunRequest(limits = ExecutionLimits(maxRecordedSteps = maxSteps), recording = ProgramRecording.Steps,
      engine = ProgramEngine.Pyodide))
    val parts = State(ProgramRunFormat.empty(program, request))
    ProgramRunAnnotator().annotate(program, request, execution, part => parts.update(ProgramRunFormat.append(_, part)))
      .result.transform(outcome => scala.util.Success(outcome match {
        case scala.util.Success(run) => (run, run.failure.map(_.technical))
        case scala.util.Failure(FeedbackRun.Ended(part: ProgramRunRecord)) =>
          val joined = ProgramRunFormat.append(parts.now(), part)
          (joined, joined.failure.map(_.technical))
        case scala.util.Failure(failure) => (parts.now(), Some(failure.getMessage))
      }).map((run, failure) => (run.asInstanceOf[ProgramRunRecord.Stepped], failure)))
  }

  private def variable(name: String, value: String, parameter: Boolean = false, items: Vector[StepVariable] = Vector.empty) =
    StepVariable(name, value, parameter, items)

  test("a Python program runs line by line: each step holds its line, the calls with their variables and what it logged") {
    val program = ProgrammingState.fromRaw(
      """from turtle import *
        |
        |def square(size):
        |    for side in range(2):
        |        forward(size)
        |        left(90)
        |    return size * 2
        |
        |total = 0
        |for length in [10, 20]:
        |    print("length", length)
        |    total = total + square(length)
        |print(total)
        |missing()
        |""".stripMargin, Python)
    steps(program).map { (run, failure) =>
      val inSquare = Vector(4, 5, 6, 4, 5, 6, 4, 7)
      assertEquals(run.steps.map(_.at.line), Vector(1, 3, 9, 10, 11, 12) ++ inSquare ++ Vector(10, 11, 12) ++ inSquare ++ Vector(10, 13, 14, 14))
      assertEquals(run.steps.map(_.ended), Vector.fill(run.steps.size - 1)(false) :+ true, "the final state ends the run")
      assertEquals(run.steps.last.frames, Vector(StepFrame(None, ProgramLine("main.py", 14), Vector(variable("total", "60"), variable("length", "20")))),
        "the final state after the error, at the line of the step before it")
      assertEquals(run.steps(7).frames, Vector(
        StepFrame(None, ProgramLine("main.py", 12), Vector(variable("total", "0"), variable("length", "10"))),
        StepFrame(Some("square"), ProgramLine("main.py", 5), Vector(variable("size", "10", parameter = true), variable("side", "0")))),
        "the module's data without its definitions, then the call running the line with its parameter")
      assertEquals(ProgramLogEvent.text(run.steps(4).log, ProgramLogKind.Output), "length 10\n", "what running line 11 printed")
      val drawn = Vector(10.0, 20.0).flatMap(size => Vector.fill(2)(Vector(TurtleCommand.Forward(size), TurtleCommand.Left(90.0))).flatten)
      assertEquals(run.turtleCommandsBefore(run.steps.size), drawn, "the commands of the traced turtle calls")
      assertEquals(run.turtleCommandsBefore(10).size, 2, "forward(10) and left(90) ran before step 10")
      assertEquals(ProgramLogEvent.text(run.logBefore(run.steps.size), ProgramLogKind.Output), "length 10\nlength 20\n60\n")
      assert(failure.exists(message => message.contains("line 14") && message.contains("NameError")), failure.toString)
    }
  }

  test("a stepped run stops after its exercise's step limit, ends with its final state; only Python runs line by line") {
    for {
      (endless, stopped) <- steps(ProgrammingState.fromRaw("while True:\n    pass\n", Python), maxSteps = 50)
      (finished, _) <- steps(ProgrammingState.fromRaw("class P:\n    def __init__(self, x):\n        self.x = x\n\nx = 1\ny = [x, {'a': P(2)}]\nz = 0\n", Python))
      (_, java) <- steps(ProgrammingState.fromRaw("class Main { static void main(String[] args) { System.out.println(1); } }", Java))
    } yield {
      assertEquals(endless.steps.count(!_.ended), 50)
      assertEquals(endless.outcome, ExecutionOutcome.LimitExceeded, stopped.toString)
      assertEquals(finished.steps.map(step => (step.at.line, step.ended)).takeRight(3), Vector(3 -> false, 7 -> false, 7 -> true))

      // An object's repr and its identity name its address.
      def erased(found: StepVariable): StepVariable = found.copy(value = found.value.replaceAll("<[^>]*>", "<P>"), items = found.items.map(erased),
        instance = found.instance.map(_.copy(identity = "")))

      assertEquals(finished.steps.last.frames.map(frame => frame.copy(variables = frame.variables.map(erased))), Vector(StepFrame(None, ProgramLine("main.py", 7), Vector(
        variable("x", "1"), variable("y", "[1, {'a': <P>}]", items = Vector(variable("[0]", "1"),
          variable("[1]", "{'a': <P>}", items = Vector(variable("'a'", "<P>", items = Vector(variable("x", "2"))).copy(instance = Some(StepInstance("P", ""))))))), variable("z", "0")))),
        "the module's variables after the last line, with their elements, entries and attributes to unfold")
      assertEquals(java, Some(ProgramTraceAnnotator.onlyPythonSteps.technical))
    }
  }

  test("a program of several Python modules runs line by line: each step and call names the file of its line") {
    import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
    import it.evadid.vm.state.ProgrammingStateTextBased
    def python(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)

    val program = ProgrammingStateTextBased(Vector(python("main.py", "from Box import Box\nb = Box(3)\nprint(b.size)\n"),
      python("Box.py", "class Box:\n    def __init__(self, size):\n        self.size = size\n")), Set.empty)
    steps(program).map { (run, failure) =>
      assertEquals(failure, None)
      assertEquals(run.steps.filterNot(_.ended).map(_.at), Vector(ProgramLine("Box.py", 1), ProgramLine("Box.py", 1), ProgramLine("Box.py", 2), ProgramLine("main.py", 1),
        ProgramLine("main.py", 2), ProgramLine("Box.py", 3), ProgramLine("main.py", 3)))
      assertEquals(run.steps(5).frames.map(_.at), Vector(ProgramLine("main.py", 2), ProgramLine("Box.py", 3)), "the module code, then the constructor; the class body's first line steps as the module's and the class's")
    }
  }
}
