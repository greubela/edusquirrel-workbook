package it.evadid.vm.test

import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.workbook.elements.interactionElements.programming.{ProgrammingTestInvocation, ProgrammingTestProgramObservation}
import it.evadid.vm.conversion.unittest.ProgramForUnitTestExecution
import it.evadid.workbook.elements.interactionElements.programming.state.snap.SnapTurtleCatalog
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

private[evadid] object ProgrammingTestRunner {
  case class Result(result: BeTestResult, programObservation: Option[ProgrammingTestProgramObservation] = None,
      testInvocation: Option[ProgrammingTestInvocation] = None, drawing: Option[List[TurtleCommand[Double]]] = None,
      drawingWithoutRecursion: Option[List[TurtleCommand[Double]]] = None,
      drawingOwnerRanges: Seq[(Int, Int)] = Nil)

  private given ExecutionContext = ExecutionContext.global
  private val unavailable = Result(BeTestResult.Error("Unit-test execution is unavailable."))
  private val invalidResult = Result(BeTestResult.Error("The unit-test service returned an invalid result."))
  private val turtlePrimitivesByCommand = SnapTurtleCatalog.Primitives.map(p => p.turtleCommand -> p).toMap
  private val turtlePrimitives = ujson.Obj.from(SnapTurtleCatalog.Primitives.flatMap { primitive =>
    primitive.allPythonNames.map(_ -> ujson.Obj("command" -> primitive.turtleCommand,
      "arity" -> primitive.arity, "inputs" -> writeJs(primitive.inputKinds.map(_.toString))))
  })

  def execute(program: ProgramForUnitTestExecution, tests: String,
      clients: Seq[ExecutionClient], observeProgram: Boolean = false, observeInvocation: Boolean = false,
      observeComparison: Boolean = false, collectDrawing: Boolean = false,
      checkDrawingUsesRecursion: Boolean = false, drawingOwner: Option[String] = None): Future[Result] = {
    val source = program.pythonSource
    val sourceLimit = if program.commandEntryPoint.isDefined then 131072 else 32768
    if source == null || tests == null || source.length > sourceLimit || tests.trim.isEmpty || tests.length > 8192 then
      Future.successful(Result(BeTestResult.Error("The unit-test input is empty or exceeds its limits.")))
    else {
      val request = WorkerCommands.RunPythonRequest(script, context = Map(
        "_eva_source" -> ujson.Str(source), "_eva_tests" -> ujson.Str(tests),
        "_eva_entry_point" -> program.commandEntryPoint.fold[ujson.Value](ujson.Null)(entryPoint =>
          ujson.Obj("functionName" -> entryPoint.functionName, "methods" -> writeJs(entryPoint.methodIdsByName))),
        "_eva_observe_program" -> ujson.Bool(observeProgram),
        "_eva_publish_invocation" -> ujson.Bool(observeInvocation),
        "_eva_publish_command_comparison" -> ujson.Bool(observeComparison && observeInvocation),
        "_eva_turtle_primitives" -> turtlePrimitives) ++ Option.when(collectDrawing)("_eva_collect_drawing" -> ujson.True) ++
        Option.when(checkDrawingUsesRecursion)("_eva_check_drawing_recursion" -> ujson.True) ++
        drawingOwner.map(name => "_eva_drawing_owner" -> ujson.Str(name)) ++ program.sharedModule.map(module =>
          "_eva_shared_module" -> ujson.Obj("startup" -> module.startup, "functions" -> writeJs(module.functions.toSeq.sorted))),
        captureStdout = false, captureStderr = false)
      val factory = WorkerCommands.runPython
      val command = ExecutionCommand(factory.name, writeJs(request))
      Try(clients.find(_.canExecuteCommand(command))).toOption.flatten match {
        case None => Future.successful(unavailable)
        case Some(client) => Try(factory.sendCommandTo(client, request)).fold(
          _ => Future.successful(unavailable),
          _.map { reply =>
            val report = reply.result
            if report.stdout == "" && report.stderr == "" && report.callbackOps == Nil then
              decode(report.value, observeProgram, observeInvocation, observeComparison, program, collectDrawing, checkDrawingUsesRecursion, drawingOwner.isDefined)
            else invalidResult
          }.recover { case NonFatal(_) => unavailable })
      }
    }
  }

  private def decode(value: ujson.Value, observeProgram: Boolean, observeInvocation: Boolean, observeComparison: Boolean,
      program: ProgramForUnitTestExecution, collectDrawing: Boolean, checkDrawingUsesRecursion: Boolean, checkOwner: Boolean): Result = Try {
    require(value != null)
    val drawingExpected = collectDrawing && value("status").str == "passed"
    require(value.obj.contains("drawing") == drawingExpected)
    require(value.obj.contains("drawingWithoutRecursion") == (drawingExpected && checkDrawingUsesRecursion))
    require(value.obj.contains("drawingOwnerRanges") == (drawingExpected && checkOwner))
    val keys = value.obj.keySet.toSet -- Set("testInvocation", "drawing", "drawingWithoutRecursion", "drawingOwnerRanges")
    require(keys == Set("status", "reason") || observeProgram && keys == Set("status", "reason", "programObservation"))
    val status = value("status").str
    val reason = value("reason").str
    val result = (status, reason) match {
      case ("passed", "") => BeTestResult.Passed
      case ("failed", "assertion" | "student-syntax" | "student-runtime") => BeTestResult.Failed
      case ("error", "invalid-tests") => BeTestResult.Error("The unit-test definition is invalid.")
      case ("error", "execution-limit") => BeTestResult.Error("The unit-test execution exceeded its limits.")
      case ("error", "test-runtime") => BeTestResult.Error("The unit tests could not be evaluated.")
      case ("error", "program-execution" | "java-execution") => BeTestResult.Error("The program invocation did not complete.")
      case _ => throw IllegalArgumentException("Invalid unit-test result.")
    }
    val observation = value.obj.get("programObservation").filter(_ != ujson.Null).map { report =>
      require(status == "passed" || status == "failed" && reason == "assertion")
      require(report.obj.keySet.toSet == Set("commandCount", "commands"))
      val count = report("commandCount").num
      require(count.isValidInt)
      val rows = report("commands").arr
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
      value.obj.get("testInvocation").flatMap(ProgrammingTestInvocation.fromReport(_, observeComparison)).filter { invocation =>
        invocation.target.forall(name => program.commandEntryPoint.exists(_.methodIdsByName.contains(name)) ||
          program.sharedModule.exists(_.functions(name)))
      }
    }.flatten
    def drawing(rows: ujson.Value): List[TurtleCommand[Double]] = {
      require(rows.arr.size <= ProgrammingTestProgramObservation.MaxCommands)
      rows.arr.toList.map { row =>
        val values = row.arr.toList
        val name = values.head.str
        val inputs = values.tail
        val kinds = turtlePrimitivesByCommand(name).inputKinds
        require(inputs.size == kinds.size)
        val args = inputs.zip(kinds).flatMap {
          case (value, SnapTurtleCatalog.SnapInputKind.Numeric) =>
            require(value.num.isFinite)
            Some(value.num)
          case (value, SnapTurtleCatalog.SnapInputKind.Bool) => Some(if value.bool then 1.0 else 0.0)
          case (value, _) =>
            require(value.strOpt.isDefined)
            None
        }
        TurtleCommand.fromText[Double](name, args, inputs.flatMap(_.strOpt))
      }
    }
    val drawn = value.obj.get("drawing").map(drawing)
    val ranges = value.obj.get("drawingOwnerRanges").toList.flatMap { data =>
      require(data.arr.size <= ProgrammingTestProgramObservation.MaxCommands)
      val count = drawn.fold(0)(_.size)
      val intervals = data.arr.toList.map { row =>
        require(row.arr.size == 2 && row.arr.forall(_.num.isValidInt))
        val (start, end) = (row(0).num.toInt, row(1).num.toInt)
        require(0 <= start && start <= end && end <= count)
        (start, end)
      }
      require(intervals.zip(intervals.drop(1)).forall((first, second) => first._2 <= second._1))
      intervals
    }
    Result(result, observation, invocation, drawn,
      value.obj.get("drawingWithoutRecursion").filterNot(_ == ujson.Null).map(drawing), ranges)
  }.getOrElse(invalidResult)

  private val script = """def _eva_evaluate(source, tests, entry_point, turtle_primitives, observe_program, publish_invocation=False, publish_comparison=False, shared_module=None, collect_drawing=False, check_drawing_recursion=False, drawing_owner=None):
    import ast
    import math
    import sys

    runs = 2 if check_drawing_recursion else 1
    budget = [250000 * runs, 4096 * runs, 10000]
    compiled = isinstance(entry_point, dict)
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
                        invocation_capture["expected_commands"] = command_snapshot(evidence_commands(expected), 128)
            return call.func.id
        except Exception:
            invocation_capture["bad"] = True

    def invocation_arm(namespace, name):
        function = namespace.get(name)
        if function is run_program or compiled and function is invoke or shared and function is run_function:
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

    def invocation_begin(target, arguments):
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
            packet = {"target": target, "arguments": [invocation_scalar(value) for value in arguments]}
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
                    actual = command_snapshot(evidence_commands(commands), 128)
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
        if any(remaining < 0 for remaining in budget):
            status, reason = "error", "execution-limit"
        report = {"status": status, "reason": reason}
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
            if (specification is None or specification["command"] == "receive_go" or
                    any(kind != "Numeric" for kind in specification["inputs"]) or
                    len(command) != specification["arity"] + 1 or
                    any(type(value) not in (int, float) or not math.isfinite(value) or
                        abs(value) > 9007199254740991 for value in command[1:])):
                return None
        return tuple(tuple(command) for command in commands)

    def evidence_commands(commands):
        if not compiled:
            return commands
        # Java reports include a reserved zero for each parameterless pen control.
        return [command[:1] if len(command) == 2 and command[0] in ("penup", "pendown")
                and type(command[1]) in (int, float) and command[1] == 0 else command
                for command in commands]

    def observe(commands):
        if not observe_program or not observation_allowed[0]:
            return
        frozen = command_snapshot(evidence_commands(commands), 10000)
        if frozen is None:
            suppress_observation()
            return
        if observed[0] is not None and frozen != observed[0]:
            suppress_observation()
        else:
            observed[0] = frozen

    try:
        tree = ast.parse(tests, filename="<workbook-tests>", mode="exec")
        if not tree.body or not all(isinstance(node, ast.Assert) for node in tree.body):
            return result("error", "invalid-tests")
        test_code = compile(tree, "<workbook-tests>", "exec", optimize=0)
    except BaseException:
        return result("error", "invalid-tests")
    invocation_name = invocation_candidate() if publish_invocation is True else None
    try:
        student_code = compile(source, "<student-source>", "exec", optimize=0)
    except SyntaxError:
        return result("error", "program-execution") if compiled else result("failed", "student-syntax")
    except BaseException:
        return result("error", "execution-limit")

    class BudgetExceeded(BaseException):
        pass

    class ProgramExecutionError(BaseException):
        pass

    commands = []

    def primitive(specification):
        def record(*arguments):
            if len(arguments) != specification["arity"]:
                raise TypeError("Wrong number of Turtle arguments.")
            for kind, value in zip(specification["inputs"], arguments):
                if kind == "Numeric" and (type(value) not in (int, float) or not math.isfinite(value)):
                    raise TypeError("Turtle arguments must be finite numbers.")
                if kind == "Bool" and type(value) is not bool:
                    raise TypeError("This Turtle argument must be boolean.")
                if kind == "Color" and type(value) is not str:
                    raise TypeError("This Turtle argument must be a color string.")
            if specification["command"] != "receive_go":
                budget[2] -= 1
                if budget[2] < 0:
                    raise BudgetExceeded()
                commands.append([specification["command"], *arguments])
        return record

    def trace(frame, event, argument):
        if frame.f_code.co_filename in ("<student-source>", "<workbook-tests>"):
            if (observe_program and event == "call" and frame.f_code.co_filename == "<student-source>" and
                    frame.f_back is not None and frame.f_back.f_code.co_filename == "<workbook-tests>"):
                suppress_observation()
            frame.f_trace_opcodes = True
            if event in ("line", "opcode"):
                budget[0] -= 1
                if budget[0] < 0:
                    raise BudgetExceeded()
        return trace

    class Output:
        encoding = "utf-8"

        def write(self, text):
            budget[1] -= len(text)
            if budget[1] < 0:
                raise BudgetExceeded()
            return len(text)

        def flush(self):
            pass

        def isatty(self):
            return False

    previous = (sys.gettrace(), sys.stdout, sys.stderr, sys.modules.get("turtle"))
    try:
        sys.stdout = Output()
        sys.stderr = Output()
        primitives = {name: primitive(specification) for name, specification in turtle_primitives.items()}
        student = dict(primitives)
        # `import turtle` and `from turtle import *` resolve to the same recorded primitives as bare calls.
        turtle_module = type(sys)("turtle")
        turtle_module.__dict__.update(student)
        turtle_module.__all__ = list(student)
        sys.modules["turtle"] = turtle_module
        sys.settrace(trace)
        student["__name__"] = "__main__"
        try:
            if not shared:
                exec(student_code, student, student)
        except (BudgetExceeded, MemoryError, RecursionError):
            return result("error", "execution-limit")
        except BaseException:
            return result("error", "program-execution") if compiled else result("failed", "student-runtime")

        if any(remaining < 0 for remaining in budget):
            return result("error", "execution-limit")
        snapshot = tuple(tuple(command) for command in commands)
        invocations = [0]
        recursion_probe = None
        owner_ranges = None

        def initialized_module():
            namespace = dict(primitives, __name__="__main__")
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
                    namespace = initialized_module()
                    commands.clear()
                    active = set()
                    for method in shared_module["functions"]:
                        function = namespace.get(method)
                        if type(function) is type(trace):
                            namespace[method] = restrict(function, active, replacement)
                    namespace[name](*args)
                    return list(commands)
                except (BudgetExceeded, MemoryError, RecursionError):
                    raise
                except Exception:
                    continue
            return None

        def traced_call(function, arguments, namespace, only_name=None):
            codes = {namespace[name].__code__: name for name in shared_module["functions"]
                     if (only_name is None or name == only_name) and type(namespace.get(name)) is type(trace)}
            calls, parents = [], []
            depths, recursive_count = {}, 0

            def record(frame, event, argument):
                nonlocal recursive_count
                base_trace = trace(frame, event, argument)
                if frame.f_code not in codes:
                    return base_trace
                if event == "call":
                    if len(calls) >= 4096:
                        budget[0] = -1
                        raise BudgetExceeded()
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
                return record

            sys.settrace(record)
            try:
                return function(*arguments), calls, recursive_count
            finally:
                sys.settrace(trace)

        def shared_call(name, arguments, captured, trace_calls):
            nonlocal recursion_probe, owner_ranges
            if type(arguments) not in (list, tuple) or type(trace_calls) is not bool:
                raise ProgramExecutionError()
            if name is not None and name not in shared_module["functions"]:
                raise AssertionError()
            if name is not None:
                suppress_observation()
            namespace = initialized_module()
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

        def run_function(name, arguments=(), *, trace_calls=False):
            captured = invocation_begin(name, arguments) if publish_invocation is True else None
            if type(name) is not str:
                raise ProgramExecutionError()
            return shared_call(name, arguments, captured, trace_calls)

        def invoke(methodName=None, arguments=()):
            captured_call = invocation_begin(methodName, arguments) if publish_invocation is True else None
            if observe_program and (methodName is not None or arguments):
                suppress_observation()
            if not compiled or (methodName is not None and
                    (type(methodName) is not str or methodName not in entry_point["methods"])):
                raise ProgramExecutionError()
            invocations[0] += 1
            execute = student[entry_point["functionName"]]
            method = None if methodName is None else entry_point["methods"][methodName]
            invocation = execute(method, arguments)
            if invocation.get("status") != "Completed":
                raise ProgramExecutionError()
            if methodName is None and not arguments:
                observe(invocation["commands"])
            if publish_invocation is True:
                invocation_complete(captured_call, invocation["commands"])
            return invocation

        def run_program(*, trace_calls=False):
            captured_call = invocation_begin(None, ()) if publish_invocation is True else None
            if shared:
                return shared_call(None, (), captured_call, trace_calls)
            if trace_calls is not False:
                raise ProgramExecutionError()
            recorded = invoke()["commands"] if compiled else snapshot
            if not compiled:
                observe(recorded)
            if publish_invocation is True:
                invocation_complete(captured_call, recorded)
            return {"status": "Completed", "commands": [list(command) for command in recorded]}

        namespace = {"run_function": run_function} if shared else {"run_java": invoke} if compiled else student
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
        except (BudgetExceeded, MemoryError, RecursionError):
            return result("error", "execution-limit")
        except ProgramExecutionError:
            return result("error", "program-execution")
        except AssertionError as error:
            if publish_invocation is True:
                invocation_failed(error)
            return result("failed", "assertion")
        except BaseException as error:
            cursor = error.__traceback__
            while cursor is not None:
                if not compiled and cursor.tb_frame.f_code.co_filename == "<student-source>":
                    return result("failed", "student-runtime")
                cursor = cursor.tb_next
            return result("error", "test-runtime")
        if (compiled or shared) and invocations[0] == 0:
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
        sys.settrace(previous[0])
        sys.stdout, sys.stderr = previous[1], previous[2]
        if previous[3] is None:
            sys.modules.pop("turtle", None)
        else:
            sys.modules["turtle"] = previous[3]

_eva_evaluate(_eva_source, _eva_tests, _eva_entry_point, _eva_turtle_primitives, _eva_observe_program, globals().get("_eva_publish_invocation", False), globals().get("_eva_publish_command_comparison", False), globals().get("_eva_shared_module"), globals().get("_eva_collect_drawing", False), globals().get("_eva_check_drawing_recursion", False), globals().get("_eva_drawing_owner"))
"""
}
