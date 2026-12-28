package it.evadid.vm.execution.unittest

import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.core.util.error.SerializedException
import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.ExecutionRecording
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramEntry, ProgramLog, ProgramLogEntry, ProgramLogEvent, ProgramLogKind, ProgramRunRecord, ProgramRunRequest, ProgramValue, RunnableProgram}
import it.evadid.vm.execution.python.{PythonConsoleProgram, PythonModuleStubs, PythonRuntime}
import it.evadid.vm.modules.ArduinoFunctionality
import java.time.Instant
import it.evadid.vm.state.snap.SnapBlockCatalog
import upickle.default.*
import upickle.implicits.key

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

private[evadid] object ProgrammingTestRunner {
  case class Result(result: BeTestResult, programObservation: Option[ProgrammingTestProgramObservation] = None,
      testInvocation: Option[ProgrammingTestInvocation] = None, drawing: Option[List[TurtleCommand[Double]]] = None,
      drawingWithoutRecursion: Option[List[TurtleCommand[Double]]] = None,
      drawingOwnerRanges: Seq[(Int, Int)] = Nil, run: Option[ProgramRunRecord] = None,
      comparison: Option[AssertionComparison] = None) derives ReadWriter

  private given ExecutionContext = ExecutionContext.global

  /** What the harness script evaluates ([[script]]): one context entry, its fields named as the parameters of
    * `_eva_evaluate`, which receives them as keyword arguments.
    */
  private final case class HarnessRequest(source: String, tests: String,
      @key("turtle_primitives") turtlePrimitives: ujson.Value,
      @key("observe_program") observeProgram: Boolean,
      @key("publish_invocation") publishInvocation: Boolean,
      @key("publish_comparison") publishComparison: Boolean,
      @key("shared_module") sharedModule: Option[HarnessModule],
      @key("collect_drawing") collectDrawing: Boolean,
      @key("check_drawing_recursion") checkDrawingRecursion: Boolean,
      @key("drawing_owner") drawingOwner: Option[String],
      limits: HarnessLimits,
      mains: Map[String, HarnessMain],
      prelude: String,
      @key("default_entry") defaultEntry: Option[HarnessEntry]) derives ReadWriter

  /** Where `run_program()` without a main starts ([[ProgramTest.entry]]): the main method `main`, or the call of
    * `function` with `arguments`, each as its kind and its value as text (`int`, `float`, `bool`, `list` of ints).
    */
  private final case class HarnessEntry(main: Option[String], function: Option[String], arguments: Seq[(String, String)])
    derives ReadWriter

  private object HarnessEntry {
    /** `entry` in `program`; none for the program's own start, an error for a main method it does not have. */
    def of(entry: ProgramEntry, program: RunnableProgram.TestModule): Either[String, Option[HarnessEntry]] = entry match {
      case ProgramEntry.Startup(None) => Right(None)
      case ProgramEntry.Startup(Some(path)) => program.mains.collectFirst { case (name, main) if main.path == path => name }
        .map(name => Some(HarnessEntry(Some(name), None, Nil))).toRight(s"The program has no main method ${path.label}.")
      case ProgramEntry.Call(function, arguments) => Right(Some(HarnessEntry(None, Some(function.name), arguments.map {
        case ProgramValue.Bool(value) => "bool" -> value.toString
        case ProgramValue.Integer(value) => "int" -> value.toString
        case ProgramValue.Number(value) => "float" -> value.toString
        case ProgramValue.NumberList(values) => "list" -> values.mkString(",")
      })))
    }
  }

  /** The program run from a main method ([[RunnableProgram.TestMain]]), which `run_program(main=name)` starts. */
  private final case class HarnessMain(source: String, startup: Option[String]) derives ReadWriter

  /** The budgets the harness counts down ([[ExecutionLimits]], [[PythonRuntime]]'s `Budget`): executed lines,
    * characters written and turtle commands; a run past one is [[ExecutionOutcome.LimitExceeded]].
    */
  private final case class HarnessLimits(steps: Int, output: Int, commands: Int) derives ReadWriter

  private object HarnessRequest {
    val contextKey = "_eva_request"
  }

  /** The shared module a test calls into ([[RunnableProgram.SharedModule]]), its functions in order. */
  private final case class HarnessModule(startup: String, functions: Seq[String]) derives ReadWriter

  /** Why a run produced no verdict: the execution itself failed, so a forced grading runs it again. */
  private def executionFailed(message: String): Future[Result] = Future.failed(SerializedException(message))

  /** The turtle operations a drawing's rows hold, by every name a recording stub reports ([[ExecutionRecording]]). */
  private val turtleOperations = SnapBlockCatalog.Primitives.filter(_.operation.isDefined)
  private val turtlePrimitivesByCommand = turtleOperations.map(p => p.command -> p).toMap
  private val turtlePrimitives = ujson.Obj.from(turtleOperations.flatMap { primitive =>
    primitive.allPythonNames.map(_ -> ujson.Obj("command" -> primitive.command,
      "arity" -> primitive.arity, "inputs" -> writeJs(primitive.inputKinds.map(_.toString))))
  })

  /** Runs `tests` against `program` within `limits` ([[HarnessLimits]]). The result is the test's verdict
    * ([[BeTestResult]]); a run that could not reach one (no Python, an invalid test or harness report) fails with the
    * reason.
    */
  def execute(program: RunnableProgram.TestModule, tests: String,
      executor: ExecutionClient, observeProgram: Boolean = false, observeInvocation: Boolean = false,
      observeComparison: Boolean = false, collectDrawing: Boolean = false,
      checkDrawingUsesRecursion: Boolean = false, drawingOwner: Option[String] = None,
      limits: ExecutionLimits = ExecutionLimits.unitTest, entry: ProgramEntry = ProgramEntry.start): Future[Result] = {
    val source = program.source
    if source == null || tests == null || source.length > 32768 || tests.trim.isEmpty || tests.length > 8192 then
      executionFailed("The unit-test input is empty or exceeds its limits.")
    else HarnessEntry.of(entry, program).fold(error => Future.successful(Result(
      BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable(error))))), defaultEntry => {
      val harness = HarnessRequest(source, tests, turtlePrimitives, observeProgram, observeInvocation,
        observeComparison && observeInvocation, program.shared.map(module => HarnessModule(module.startup, module.functions.toSeq.sorted)),
        collectDrawing, checkDrawingUsesRecursion, drawingOwner, HarnessLimits(limits.maxSteps, limits.maxOutput, limits.maxCommands),
        program.mains.view.mapValues(main => HarnessMain(main.source, main.startup)).toMap, program.prelude, defaultEntry)
      val request = WorkerCommands.RunPythonRequest(script, context = Map(HarnessRequest.contextKey -> writeJs(harness)),
        captureStdout = false, captureStderr = false)
      val factory = WorkerCommands.runPython
      if !Try(factory.isHandledBy(executor, request)).getOrElse(false) then executionFailed("Unit-test execution is unavailable.")
      else Try(factory.sendCommandTo(executor, request)).fold(
        error => executionFailed(failure(error)),
        _.recoverWith { case NonFatal(error) => Future.failed(SerializedException(failure(error))) }.flatMap { reply =>
          val report = reply.result
          Try(require(report.stdout == "" && report.stderr == "")).flatMap(_ => Try(JsonText.read[HarnessReport](report.value) -> report.value.obj.keySet.toSet))
            .flatMap(decode(_, _, observeProgram, observeInvocation, observeComparison, program, collectDrawing, checkDrawingUsesRecursion, drawingOwner.isDefined, limits))
            .fold({
              case reason: SerializedException => Future.failed(reason)
              case _ => executionFailed("The unit-test service returned an invalid result.")
            }, Future.successful)
        })
    })
  }

  private def failure(error: Throwable): String =
    s"Unit-test execution failed: ${Option(error.getMessage).getOrElse(error.getClass.getSimpleName)}"

  /** What the harness script reports ([[script]]): the status and reason of the run, and what it observed. */
  private final case class HarnessReport(status: String, reason: String, programObservation: ujson.Value = ujson.Null,
      testInvocation: ujson.Value = ujson.Null, drawing: ujson.Value = ujson.Null,
      drawingWithoutRecursion: ujson.Value = ujson.Null, drawingOwnerRanges: ujson.Value = ujson.Null,
      run: ujson.Value = ujson.Null, comparison: ujson.Value = ujson.Null) derives ReadWriter

  /** The verdict of a run that reported `status` and `reason` (decision D6): a failed assertion, or the program's own
    * outcome (it could not be read, raised an error, or exceeded its limits); `None` where the run reached no verdict.
    */
  private def verdict(status: String, reason: String): Option[BeTestResult] = (status, reason) match {
    case ("passed", "") => Some(BeTestResult.Passed)
    case ("failed", "assertion") => Some(BeTestResult.Failed(TestFailure.Assertion))
    case ("failed", "student-syntax") => Some(BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable("The program cannot be read."))))
    case ("failed", "student-runtime") => Some(BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Failed("The program raised an error."))))
    case ("error", "execution-limit") => Some(BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.LimitExceeded)))
    case ("error", "program-execution" | "java-execution") =>
      Some(BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable("The program cannot be started as the test calls it."))))
    case _ => None
  }

  /** How the run a failed test reports ended ([[PythonConsoleProgram.outcome]]), its error as far as it concerns the
    * program ([[PythonConsoleProgram.programError]]: with the frames of its code where those are the student's lines).
    */
  private def runOutcome(value: ujson.Value, asWritten: Boolean): ExecutionOutcome = PythonConsoleProgram.outcome(value) match {
    case ExecutionOutcome.Failed(traceback) =>
      ExecutionOutcome.Failed(PythonConsoleProgram.programError(traceback, frames = asWritten).filter(_.nonEmpty).getOrElse(traceback))
    case other => other
  }

  /** The log the runtime collected of a test's run ([[PythonRuntime.collectedEntries]]). */
  private def runLog(value: ujson.Value): ProgramLog = {
    val entries = value("entries").arr.toVector.map(entry => entry.arr.toList match {
      case ujson.Str("Output") :: ujson.Str(text) :: Nil => ProgramLogEvent(Instant.EPOCH, ProgramLogKind.Output, text)
      case ujson.Str("Error") :: ujson.Str(text) :: Nil => ProgramLogEvent(Instant.EPOCH, ProgramLogKind.Error, text)
      case ujson.Str("Module") :: ujson.Str(call) :: Nil => ProgramLogEvent(Instant.EPOCH, PythonModuleStubs.entry(call))
      case other => throw IllegalArgumentException(s"Unknown log entry $other")
    })
    ProgramLog(entries)
  }

  private def decode(report: HarnessReport, fields: Set[String], observeProgram: Boolean, observeInvocation: Boolean, observeComparison: Boolean,
      program: RunnableProgram.TestModule, collectDrawing: Boolean, checkDrawingUsesRecursion: Boolean, checkOwner: Boolean,
      limits: ExecutionLimits): Try[Result] = Try {
    val status = report.status
    val reason = report.reason
    val result = verdict(status, reason) match {
      case Some(found) => found
      case None => (status, reason) match {
        case ("error", "invalid-tests") => throw SerializedException("The unit-test definition is invalid.")
        case ("error", "test-runtime") => throw SerializedException("The unit tests could not be evaluated.")
        case _ => throw IllegalArgumentException("Invalid unit-test result.")
      }
    }
    val drawingExpected = collectDrawing && status == "passed"
    require(fields("drawing") == drawingExpected)
    require(fields("drawingWithoutRecursion") == (drawingExpected && checkDrawingUsesRecursion))
    require(fields("drawingOwnerRanges") == (drawingExpected && checkOwner))
    val observed = fields -- Set("testInvocation", "drawing", "drawingWithoutRecursion", "drawingOwnerRanges", "run", "comparison")
    require(observed == Set("status", "reason") || observeProgram && observed == Set("status", "reason", "programObservation"))
    val observation = Option(report.programObservation).filter(_ != ujson.Null).map { found =>
      require(status == "passed" || status == "failed" && reason == "assertion")
      require(found.obj.keySet.toSet == Set("commandCount", "commands"))
      val count = found("commandCount").num
      require(count.isValidInt)
      val rows = found("commands").arr
      require(rows.size <= ProgrammingTestProgramObservation.PrefixLength)
      val commands = rows.toList.map { row =>
        require(row.arr.nonEmpty)
        val name = row.arr.head.str
        require(ProgrammingTestProgramObservation.commandArity(name).contains(row.arr.size - 1))
        TurtleCommand.fromText[Double](name, row.arr.tail.map(_.num).toList)
      }
      ProgrammingTestProgramObservation(count.toInt, commands)
    }
    val invocation = Option.when(observeInvocation && (drawingExpected || status == "failed" && reason == "assertion")) {
      Option(report.testInvocation).filter(_ != ujson.Null)
        .flatMap(found => ProgrammingTestInvocation.fromReport(found, observeComparison, name => program.mains.get(name).map(_.path))).filter { invocation =>
        invocation.entry match {
          case ProgramEntry.Call(function, _) => program.shared.exists(_.functions(function.name))
          case _: ProgramEntry.Startup => true
        }
      }
    }.flatten

    def drawing(rows: Seq[ujson.Value]): List[TurtleCommand[Double]] = {
      require(rows.size <= ProgrammingTestProgramObservation.MaxCommands)
      rows.toList.map { row =>
        val values = row.arr.toList
        val name = values.head.str
        val inputs = values.tail
        val kinds = turtlePrimitivesByCommand(name).inputKinds
        require(inputs.size == kinds.size)
        val args = inputs.zip(kinds).flatMap {
          case (value, SnapBlockCatalog.SnapInputKind.Numeric) =>
            require(value.num.isFinite)
            Some(value.num)
          case (value, SnapBlockCatalog.SnapInputKind.Bool) => Some(if value.bool then 1.0 else 0.0)
          case (value, _) =>
            require(value.strOpt.isDefined)
            None
        }
        TurtleCommand.fromText[Double](name, args, inputs.flatMap(_.strOpt))
      }
    }

    val drawn = Option(report.drawing).filter(_ != ujson.Null).map(rows => drawing(rows.arr.toSeq))
    val ranges = Option(report.drawingOwnerRanges).filter(_ != ujson.Null).toList.flatMap(_.arr.toList.map { row =>
      require(row.arr.size == 2 && row.arr.forall(_.num.isValidInt))
      (row(0).num.toInt, row(1).num.toInt)
    })
    require(ranges.size <= ProgrammingTestProgramObservation.MaxCommands)
    require(ranges.forall((start, end) => 0 <= start && start <= end && end <= drawn.fold(0)(_.size)))
    require(ranges.zip(ranges.drop(1)).forall((first, second) => first._2 <= second._1))
    val run = Option(report.run).filter(_ != ujson.Null).flatMap { found =>
      require(result != BeTestResult.Passed && found.obj.keySet.toSet == Set("entry", "log", "outcome"))
      ProgrammingTestInvocation.fromReport(found("entry"), mains = name => program.mains.get(name).map(_.path)).map(invocation =>
        ProgramRunRecord.Console(ProgramRunRequest(invocation.entry, limits, inputs = invocation.inputs), runOutcome(found("outcome"), program.asWritten), runLog(found("log"))))
    }
    val comparison = Option(report.comparison).filter(_ != ujson.Null).map { found =>
      require(result == BeTestResult.Failed(TestFailure.Assertion))
      AssertionComparison.fromReport(found)
    }
    Result(result, observation, invocation, drawn,
      Option(report.drawingWithoutRecursion).filter(_ != ujson.Null).map(rows => drawing(rows.arr.toSeq)), ranges, run, comparison)
  }

  /** The harness: it runs the program from its prelude, defining `_eva_record` ([[ExecutionRecording.record]]), to
    * which the recording stubs report each call.
    */
  private val script =
    """def _eva_evaluate(source, tests, turtle_primitives, observe_program, publish_invocation=False, publish_comparison=False, shared_module=None, collect_drawing=False, check_drawing_recursion=False, drawing_owner=None, limits=None, mains=None, prelude=None, default_entry=None):
    import ast
    import math
    import sys

    COMPARED = "_eva_compared"
    ARDUINO = ARDUINO_PREFIX
    MODULE = ARDUINO_MODULE

RUNTIME
    runs = 2 if check_drawing_recursion else 1
    # A test's run traces no calls of the program's own functions (Collected), so it spends no calls.
    budget = runtime.Budget(limits["steps"] * runs, limits["output"] * runs, limits["commands"], 0)
    collected = runtime.Collected()
    run = runtime.Run(prelude, budget, collected)
    last_run = {"started": False, "entry": None, "error": None}
    shared = isinstance(shared_module, dict)
    observed = [None]
    observation_allowed = [True]

    invocation_capture = {"bad": False, "count": 0, "record": None, "expected": None, "expected_commands": None}
    invocation_result = [None]
    invocation_getframe = sys._getframe if publish_invocation is True else None
    invocation_type, invocation_len, invocation_arguments = type, len, (list, tuple)

    def invocation_literal(node):
        if isinstance(node, ast.Constant):
            return type(node.value) in (type(None), bool, int, float, str)
        if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.UAdd, ast.USub)):
            return isinstance(node.operand, ast.Constant) and type(node.operand.value) in (int, float)
        if isinstance(node, (ast.List, ast.Tuple)):
            return all(invocation_literal(item) for item in node.elts)
        if isinstance(node, ast.Dict):
            return all(key is not None and invocation_literal(key) and invocation_literal(value)
                       for key, value in zip(node.keys, node.values))
        return False

    def invocation_call(node):
        while isinstance(node, ast.Subscript) and invocation_literal(node.slice):
            node = node.value
        return node if isinstance(node, ast.Call) and isinstance(node.func, ast.Name) else None

    def invocation_candidate():
        try:
            if len(tree.body) != 1 or not isinstance(tree.body[0], ast.Assert) or tree.body[0].msg is not None:
                return
            compare = tree.body[0].test
            if not isinstance(compare, ast.Compare) or len(compare.ops) != 1:
                return
            nodes = list(ast.walk(compare))
            forbidden = (ast.Lambda, ast.GeneratorExp, ast.ListComp, ast.SetComp, ast.DictComp,
                         ast.NamedExpr, ast.Await, ast.Yield, ast.YieldFrom, ast.Starred)
            if any(isinstance(node, forbidden) for node in nodes):
                return
            calls = [node for node in nodes if isinstance(node, ast.Call)]
            if len(calls) != 1 or any(keyword.arg is None for keyword in calls[0].keywords):
                return
            call = invocation_call(compare.left) if invocation_literal(compare.comparators[0]) else None
            if call is None and invocation_literal(compare.left):
                call = invocation_call(compare.comparators[0])
            if call is not calls[0]:
                return
            if publish_comparison is True and isinstance(compare.ops[0], ast.Eq):
                selected, literal = (compare.left, compare.comparators[0]) if invocation_call(compare.left) is call else (compare.comparators[0], compare.left)
                if (isinstance(selected, ast.Subscript) and selected.value is call and
                        isinstance(selected.slice, ast.Constant) and selected.slice.value == "commands"):
                    expected = ast.literal_eval(literal)
                    if type(expected) is list and all(type(command) is list for command in expected):
                        invocation_capture["expected_commands"] = command_snapshot(expected, 128)
            return call.func.id
        except Exception:
            invocation_capture["bad"] = True

    def invocation_arm(namespace, name):
        function = namespace.get(name)
        if function is run_program or shared and function is run_function:
            invocation_capture["expected"] = function.__code__

    def invocation_scalar(value):
        if type(value) is bool:
            return {"kind": "bool", "value": value}
        if type(value) is int and value.bit_length() <= 256:
            return {"kind": "int", "value": str(value)}
        if type(value) is float and math.isfinite(value):
            text = value.hex()
            negative = text.startswith("-")
            mantissa, exponent = text.lstrip("-")[2:].split("p")
            whole, fraction = mantissa.split(".")
            significand = int(whole + fraction.ljust(13, "0"), 16)
            bits = significand if whole == "0" else ((int(exponent) + 1023) << 52) | (significand & ((1 << 52) - 1))
            return {"kind": "double", "value": format(bits | (int(negative) << 63), "016x")}
        raise ValueError("Unsupported invocation scalar")

    def invocation_begin(target, arguments, main=None):
        try:
            if invocation_capture["bad"] or invocation_capture["expected"] is None:
                return None
            frame = invocation_getframe(1)
            if frame.f_back is None or frame.f_back.f_code is not test_code:
                return None
            invocation_capture["count"] += 1
            if frame.f_code is not invocation_capture["expected"] or invocation_capture["count"] != 1:
                raise ValueError("Ambiguous test invocation")
            if (target is not None and (invocation_type(target) is not str or invocation_len(target) > 256) or
                    invocation_type(arguments) not in invocation_arguments or invocation_len(arguments) > 8):
                raise ValueError("Unsupported invocation")
            if main is not None and (invocation_type(main) is not str or invocation_len(main) > 256):
                raise ValueError("Unsupported invocation")
            packet = {"target": target, "arguments": [invocation_scalar(value) for value in arguments]}
            if main is not None:
                packet["main"] = main
            invocation_capture["record"] = {"packet": packet, "complete": False}
            return invocation_capture["record"]
        except Exception:
            invocation_capture["bad"] = True
            return None

    def invocation_complete(record, commands):
        try:
            if record is not None:
                record["complete"] = True
                expected = invocation_capture["expected_commands"]
                if expected is not None:
                    actual = command_snapshot(commands, 128)
                    if actual is not None and actual != expected:
                        index = next((i for i, pair in enumerate(zip(actual, expected)) if pair[0] != pair[1]), min(len(actual), len(expected)))
                        record["packet"]["commandComparison"] = {"actualCount": len(actual), "expectedCount": len(expected),
                            "commandIndex": index, "actual": list(actual[index]) if index < len(actual) else None,
                            "expected": list(expected[index]) if index < len(expected) else None}
        except Exception:
            if record is not None:
                record["packet"].pop("commandComparison", None)

    def completed_invocation():
        record = invocation_capture["record"]
        if not invocation_capture["bad"] and invocation_capture["count"] == 1 and record and record["complete"]:
            return record["packet"]

    def invocation_failed(error):
        try:
            cursor = error.__traceback__
            while cursor is not None and cursor.tb_next is not None:
                cursor = cursor.tb_next
            if cursor is not None and cursor.tb_frame.f_code is test_code:
                invocation_result[0] = completed_invocation()
        except Exception:
            invocation_result[0] = None

    def result(status, reason=""):
        if budget.exceeded():
            status, reason = "error", "execution-limit"
        report = {"status": status, "reason": reason}
        if status == "failed" and reason == "assertion" and compared[0] is not None:
            report["comparison"] = compared[0]
        if last_run["started"] and last_run["entry"] is not None and (
                status == "failed" and reason in ("assertion", "student-runtime") or reason == "execution-limit"):
            error = last_run["error"] if reason == "student-runtime" else None
            report["run"] = {"entry": last_run["entry"], "log": collected.log(),
                "outcome": runtime.outcome(run, runtime.LimitExceeded() if reason == "execution-limit" else error)}
        if observe_program:
            report["programObservation"] = None
            if observation_allowed[0] and observed[0] is not None and (
                    status == "passed" or status == "failed" and reason == "assertion"):
                report["programObservation"] = {"commandCount": len(observed[0]),
                    "commands": [[command[0], *[float(value) for value in command[1:]]]
                        for command in observed[0][:32]]}
        if publish_invocation is True:
            report["testInvocation"] = invocation_result[0] if (
                status == "failed" and reason == "assertion") else None
        return report

    def suppress_observation():
        observation_allowed[0] = False
        observed[0] = None

    def command_snapshot(commands, limit):
        if invocation_type(commands) not in invocation_arguments or invocation_len(commands) > limit:
            return None
        by_command = {value["command"]: value for value in turtle_primitives.values()}
        for command in commands:
            if invocation_type(command) not in invocation_arguments or not command or invocation_type(command[0]) is not str:
                return None
            specification = by_command.get(command[0])
            if (specification is None or
                    any(kind != "Numeric" for kind in specification["inputs"]) or
                    len(command) != specification["arity"] + 1 or
                    any(type(value) not in (int, float) or not math.isfinite(value) or
                        abs(value) > 9007199254740991 for value in command[1:])):
                return None
        return tuple(tuple(command) for command in commands)

    def observe(commands):
        if not observe_program or not observation_allowed[0]:
            return
        frozen = command_snapshot(commands, 10000)
        if frozen is None:
            suppress_observation()
            return
        if observed[0] is not None and frozen != observed[0]:
            suppress_observation()
        else:
            observed[0] = frozen

    compared = [None]
    comparisons = []

    def operand(index):
        return ast.Subscript(ast.Name(COMPARED, ast.Load()), ast.Constant(index), ast.Load())

    def held_comparisons(tree):
        # The tests with each assert of one comparison split in two statements: the first binds both operands to
        # COMPARED, the second compares them. Each side is evaluated once, as written; a failed assertion reports them
        # (failed_comparison). Every other assert first clears COMPARED.
        body = []
        for node in tree.body:
            test = node.test
            if isinstance(test, ast.Compare) and len(test.ops) == 1:
                left, right = test.left, test.comparators[0]
                comparisons.append({"operator": type(test.ops[0]).__name__,
                    "expectedLeft": invocation_literal(left) and not invocation_literal(right)})
                value = ast.Tuple([ast.Constant(len(comparisons) - 1), left, right], ast.Load())
                check = ast.Assert(ast.Compare(operand(1), test.ops, [operand(2)]), node.msg)
            else:
                value, check = ast.Constant(None), node
            for statement in (ast.Assign([ast.Name(COMPARED, ast.Store())], value), check):
                body.append(ast.copy_location(statement, node))
        return ast.fix_missing_locations(ast.Module(body, []))

    def shown(value):
        # The value as Python writes it, cut to 200 characters; None where writing it fails.
        try:
            text = repr(value)
        except BaseException:
            return None
        if type(text) is not str:
            return None
        return text if len(text) <= 200 else text[:199] + "\u2026"

    def failed_comparison(namespace):
        # The comparison of the assert that failed, from the operands it bound to COMPARED.
        held = namespace.get(COMPARED)
        if type(held) is not tuple or len(held) != 3 or type(held[0]) is not int or not 0 <= held[0] < len(comparisons):
            return
        comparison = comparisons[held[0]]
        expected, actual = (held[1], held[2]) if comparison["expectedLeft"] else (held[2], held[1])
        expected, actual = shown(expected), shown(actual)
        if expected is not None and actual is not None:
            compared[0] = dict(comparison, expected=expected, actual=actual)

    try:
        tree = ast.parse(tests, filename=runtime.TESTS, mode="exec")
        if not tree.body or not all(isinstance(node, ast.Assert) for node in tree.body):
            return result("error", "invalid-tests")
        test_code = compile(held_comparisons(tree), runtime.TESTS, "exec", optimize=0)
    except BaseException:
        return result("error", "invalid-tests")
    invocation_name = invocation_candidate() if publish_invocation is True else None
    try:
        student_code = compile(source, runtime.PROGRAM, "exec", optimize=0)
    except SyntaxError:
        return result("failed", "student-syntax")
    except BaseException:
        return result("error", "execution-limit")

    class ProgramExecutionError(BaseException):
        pass

    commands = []
    function_type = type(result)

    def record(name, arguments, keywords):
        # A call of a recording stub of the program's execution Python (ExecutionRecording): an Arduino call as its
        # operation and arguments, a turtle call as a drawing's row.
        if name.startswith(ARDUINO):
            commands.append([name[len(ARDUINO):], *arguments])
            return
        specification = turtle_primitives.get(name)
        if specification is None:
            raise NameError(name)
        if keywords:
            raise TypeError("Turtle arguments are positional.")
        if len(arguments) != specification["arity"]:
            raise TypeError("Wrong number of Turtle arguments.")
        for kind, value in zip(specification["inputs"], arguments):
            if kind == "Numeric" and (type(value) not in (int, float) or not math.isfinite(value)):
                raise TypeError("Turtle arguments must be finite numbers.")
            if kind == "Bool" and type(value) is not bool:
                raise TypeError("This Turtle argument must be boolean.")
            if kind == "Color" and type(value) is not str:
                raise TypeError("This Turtle argument must be a color string.")
        commands.append([specification["command"], *arguments])

    run.recorders.append(record)

    def use_pins(pins):
        # The values the Arduino library's reads answer in the next run (ModuleInputs): a pin's name and its values in
        # order, a single number standing for a sequence of one.
        run.inputs.clear()
        if pins is None:
            return None
        if type(pins) is not dict or len(pins) > 32:
            raise ProgramExecutionError()
        inputs = {}
        for pin, values in pins.items():
            values = [values] if type(values) in (int, float) else values
            if (type(pin) is not str or not 0 < len(pin) <= 16 or type(values) not in (list, tuple) or len(values) > 256 or
                    any(type(value) not in (int, float) or not math.isfinite(value) for value in values)):
                raise ProgramExecutionError()
            inputs[pin] = [float(value) for value in values]
        run.inputs[MODULE] = inputs
        return inputs

    def fresh_module(entry):
        # The namespace a run of the program starts in, from `entry` (a test invocation's packet): the recording stubs
        # bound by its prelude. The collected log is this run's.
        collected.clear()
        last_run.update(started=True, entry=entry, error=None)
        return run.namespace()

    def entry_of(target, arguments, main=None, pins=None):
        try:
            packet = {"target": target, "arguments": [invocation_scalar(value) for value in arguments]}
            if main is not None:
                packet["main"] = main
            if pins:
                packet["pins"] = pins
            return packet
        except Exception:
            return None

    def watch_tests(frame, event):
        if (observe_program and event == "call" and frame.f_back is not None and
                frame.f_back.f_code.co_filename == runtime.TESTS):
            suppress_observation()

    run.watchers.append(watch_tests)

    run.__enter__()
    try:
        student = fresh_module(None if shared else entry_of(None, ()))
        try:
            if not shared:
                exec(student_code, student, student)
        except BaseException as error:
            if runtime.limited(run, error):
                return result("error", "execution-limit")
            last_run["error"] = error
            return result("failed", "student-runtime")

        if budget.exceeded():
            return result("error", "execution-limit")
        snapshot = tuple(tuple(command) for command in commands)
        invocations = [0]
        recursion_probe = None
        owner_ranges = None

        def initialized_module(entry):
            namespace = fresh_module(entry)
            commands.clear()
            exec(student_code, namespace, namespace)
            return namespace

        def drawing_without_recursion(name, args):
            def restrict(function, active, replacement):
                def call(*values):
                    if function in active:
                        result_type = function.__annotations__.get("return")
                        if result_type in (int, float, bool):
                            return result_type(replacement)
                        return "" if result_type is str else None
                    active.add(function)
                    try:
                        return function(*values)
                    finally:
                        active.remove(function)
                return call

            for replacement in (0, 1):
                try:
                    namespace = initialized_module(entry_of(name, args))
                    commands.clear()
                    active = set()
                    for method in shared_module["functions"]:
                        function = namespace.get(method)
                        if type(function) is function_type:
                            namespace[method] = restrict(function, active, replacement)
                    namespace[name](*args)
                    return list(commands)
                except (runtime.LimitExceeded, MemoryError, RecursionError):
                    raise
                except Exception:
                    continue
            return None

        def traced_call(function, arguments, namespace, only_name=None):
            codes = {namespace[name].__code__: name for name in shared_module["functions"]
                     if (only_name is None or name == only_name) and type(namespace.get(name)) is function_type}
            calls, parents = [], []
            depths, recursive_count = {}, 0

            def watch_call(frame, event):
                nonlocal recursive_count
                if frame.f_code not in codes:
                    return
                if event == "call":
                    if len(calls) >= 4096:
                        budget.spend(0, budget.left[0] + 1)
                    code = frame.f_code
                    depth = depths.get(code, 0)
                    if depth:
                        recursive_count += 1
                    depths[code] = depth + 1
                    values = None
                    if only_name is None and code.co_argcount <= 8:
                        local = frame.f_locals
                        args = tuple(local[key] for key in code.co_varnames[:code.co_argcount])
                        if all(type(v) is bool or type(v) is int and v.bit_length() <= 256 or
                               type(v) is float and math.isfinite(v) for v in args):
                            values = args
                    parent = parents[-1] if parents else None
                    parents.append(len(calls))
                    calls.append({"name": codes[code], "parent": parent, "arguments": values, "start": len(commands)})
                elif event == "return":
                    depths[frame.f_code] -= 1
                    calls[parents.pop()]["end"] = len(commands)

            run.watchers.append(watch_call)
            try:
                return function(*arguments), calls, recursive_count
            finally:
                run.watchers.remove(watch_call)

        def shared_call(name, arguments, captured, trace_calls, pins):
            nonlocal recursion_probe, owner_ranges
            if type(arguments) not in (list, tuple) or type(trace_calls) is not bool:
                raise ProgramExecutionError()
            pins = use_pins(pins)
            if captured is not None and pins:
                captured["packet"]["pins"] = pins
            if name is not None and name not in shared_module["functions"]:
                raise AssertionError()
            if name is not None:
                suppress_observation()
            namespace = initialized_module(entry_of(name, arguments, pins=pins))
            if name is not None:
                commands.clear()
                if check_drawing_recursion and all(type(v) in (int, float, bool, str) for v in arguments):
                    recursion_probe = (name, tuple(arguments))
            function = namespace.get(shared_module["startup"] if name is None else name)
            if not callable(function) or len(arguments) != function.__code__.co_argcount:
                if name is not None:
                    raise AssertionError()
                raise ProgramExecutionError()
            invocations[0] += 1
            track_owner = drawing_owner is not None and name is None
            if trace_calls or track_owner:
                value, calls, recursive_count = traced_call(function, arguments, namespace, None if trace_calls else drawing_owner)
                if track_owner:
                    owner_ranges = []
                    for call in calls:
                        if (call["name"] == drawing_owner and call["start"] < call["end"]
                                and (not owner_ranges or call["start"] >= owner_ranges[-1][1])):
                            owner_ranges.append([call["start"], call["end"]])
            else:
                value = function(*arguments)
            if name is None:
                observe(commands)
            invocation_complete(captured, commands)
            outcome = {"status": "Completed", "commands": [list(command) for command in commands], "value": value}
            if trace_calls:
                outcome["calls"] = calls
                outcome["recursiveCallCount"] = recursive_count
            return outcome

        def run_function(name, arguments=(), *, trace_calls=False, pins=None):
            captured = invocation_begin(name, arguments) if publish_invocation is True else None
            if type(name) is not str:
                raise ProgramExecutionError()
            return shared_call(name, arguments, captured, trace_calls, pins)

        def started_main(name, captured, pins):
            if type(name) is not str or name not in mains:
                raise ProgramExecutionError()
            main = mains[name]
            code = compile(main["source"], runtime.PROGRAM, "exec", optimize=0)
            pins = use_pins(pins)
            if captured is not None and pins:
                captured["packet"]["pins"] = pins
            namespace = fresh_module(entry_of(None, (), name, pins))
            commands.clear()
            invocations[0] += 1
            exec(code, namespace, namespace)
            if main["startup"] is not None:
                namespace[main["startup"]]()
            observe(commands)
            invocation_complete(captured, commands)
            return {"status": "Completed", "commands": [list(command) for command in commands]}

        def entry_argument(kind, text):
            if kind == "bool":
                return text == "true"
            if kind == "int":
                return int(text)
            if kind == "float":
                return float(text)
            return [int(value) for value in text.split(",") if value]

        def run_program(main=None, *, trace_calls=False, pins=None):
            # Without a main, the program starts at the test's entry: a main method or a call of its function.
            if main is None and default_entry is not None:
                if default_entry.get("function") is not None:
                    if not shared:
                        raise ProgramExecutionError()
                    return run_function(default_entry["function"],
                                        [entry_argument(kind, text) for kind, text in default_entry["arguments"]],
                                        trace_calls=trace_calls, pins=pins)
                main = default_entry["main"]
            captured_call = invocation_begin(None, (), main) if publish_invocation is True else None
            if main is not None:
                if trace_calls is not False:
                    raise ProgramExecutionError()
                return started_main(main, captured_call, pins)
            if shared:
                return shared_call(None, (), captured_call, trace_calls, pins)
            # The program ran before the tests, without inputs.
            if trace_calls is not False or pins is not None:
                raise ProgramExecutionError()
            recorded = snapshot
            observe(recorded)
            if publish_invocation is True:
                invocation_complete(captured_call, recorded)
            return {"status": "Completed", "commands": [list(command) for command in recorded]}

        namespace = {"run_function": run_function} if shared else student
        namespace["run_program"] = run_program
        if publish_invocation is True:
            invocation_arm(namespace, invocation_name)
        try:
            exec(test_code, namespace, namespace)
            if drawing_owner is not None and (not collect_drawing or invocations[0] != 1 or owner_ranges is None):
                return result("error", "invalid-tests")
            if check_drawing_recursion:
                if not collect_drawing or recursion_probe is None or invocations[0] != 1:
                    return result("error", "invalid-tests")
                drawing = list(commands)
                alternate = drawing_without_recursion(*recursion_probe)
                commands[:] = drawing
        except (runtime.LimitExceeded, MemoryError, RecursionError):
            return result("error", "execution-limit")
        except ProgramExecutionError:
            return result("error", "program-execution")
        except AssertionError as error:
            failed_comparison(namespace)
            if publish_invocation is True:
                invocation_failed(error)
            return result("failed", "assertion")
        except BaseException as error:
            cursor = error.__traceback__
            while cursor is not None:
                if cursor.tb_frame.f_code.co_filename == runtime.PROGRAM:
                    last_run["error"] = error
                    return result("failed", "student-runtime")
                cursor = cursor.tb_next
            return result("error", "test-runtime")
        if shared and invocations[0] == 0:
            return result("error", "invalid-tests")
        if collect_drawing and (not shared or invocations[0] != 1):
            return result("error", "invalid-tests")
        report = result("passed")
        if collect_drawing and report["status"] == "passed":
            report["drawing"] = commands
            if check_drawing_recursion:
                report["drawingWithoutRecursion"] = alternate
            if drawing_owner is not None:
                report["drawingOwnerRanges"] = owner_ranges
            if publish_invocation is True:
                report["testInvocation"] = completed_invocation()
        return report
    finally:
        run.__exit__(None, None, None)

_eva_evaluate(**_eva_request)
""".replace("RUNTIME\n", PythonRuntime.bound("runtime", "    ") + "\n")
    .replace("ARDUINO_PREFIX", ujson.Str(ExecutionRecording.arduinoCall("")).render())
    .replace("ARDUINO_MODULE", ujson.Str(ArduinoFunctionality.moduleName).render())
}
