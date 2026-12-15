package it.evadid.homepage.ultrichdemo.runtime

import com.raquo.airstream.state.Var
import it.evadid.distribution.clients.WebWorkerExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.WorkbookWorker
import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Runs the demo's Python tests on a worker of its own through the workbook's `runPython` command: the source, tests
  * and fixtures travel as the request's context, the configured packages load before the run, and the worker
  * captures what the program prints.
  */
object PythonRuntimeService {

  private given ExecutionContext = queue

  private case class Session(client: WebWorkerExecutionClient, ready: Future[Unit])
  private val session = Var(Option.empty[Session])

  def isReady: Boolean = session.now().exists(_.ready.value.exists(_.isSuccess))

  def warmup(): Unit = { client(); () }

  def terminateWorker(): Unit = {
    val previous = session.now()
    session.set(None)
    previous.foreach(_.client.close())
  }

  def run(request: PythonRunRequest): Future[PythonRunResult] =
    execute(client(), RunPythonRequest(script, context = context(request), packages = request.packages))
      .map(decodeResult)
      .recover { case ex =>
        PythonRunResult(
          status = PythonRunStatus.RuntimeError,
          tests = Seq.empty,
          stdout = "",
          stderr = "",
          error = Option(ex.getMessage).filter(_.nonEmpty).orElse(Some(ex.getClass.getSimpleName)),
          score = 0.0
        )
      }

  private def execute(client: WebWorkerExecutionClient, request: RunPythonRequest): Future[RunPythonResult] =
    WorkerCommands.runPython.sendCommandTo(client, request).map(_.result)

  // PythonFeedbackRuntime bounds each run and terminates the worker on its timeout; the client's own limit only
  // catches a worker that never answers.
  private def client(): WebWorkerExecutionClient = session.now().map(_.client).getOrElse {
    val client = WorkbookWorker.create(timeoutMilliseconds = 300000)
    session.set(Some(Session(client, execute(client, RunPythonRequest("")).map(_ => ()))))
    client
  }

  private def context(request: PythonRunRequest): Map[String, ujson.Value] = {
    def test(test: PythonUnitTest, hidden: Boolean) = ujson.Obj("name" -> test.name, "code" -> test.code,
      "weight" -> test.weight, "hidden" -> hidden, "hint" -> test.hint.filterNot(_ => hidden).fold[ujson.Value](ujson.Null)(ujson.Str(_)))
    Map(
      "_eva_code_source" -> ujson.Str(request.code),
      "_eva_tests" -> ujson.Arr.from(request.visibleTests.map(test(_, hidden = false)) ++ request.hiddenTests.map(test(_, hidden = true))),
      "_eva_fixtures" -> ujson.Arr.from(request.fixtures.map(fixture =>
        ujson.Obj("path" -> fixture.path, "content" -> fixture.content, "isBinary" -> fixture.isBinary))))
  }

  /** Runs the source, then each test in the source's namespace, and returns the report as its final value. */
  private val script = """import ast
import json
import sys
import traceback
import time

_tests = _eva_tests
_fixtures = _eva_fixtures
_code_source = _eva_code_source

result = {
  "status": "success",
  "tests": [],
  "error": None,
  "score": 0.0
}

try:
  namespace = {}
  namespace['_student_source'] = _code_source

  import pathlib
  import base64

  for fixture in _fixtures:
    path = fixture["path"]
    data = fixture["content"]
    is_binary = fixture["isBinary"]
    path_obj = pathlib.Path(path)
    if not path_obj.parent.exists():
      path_obj.parent.mkdir(parents=True, exist_ok=True)
    mode = "wb" if is_binary else "w"
    with open(path, mode) as handle:
      if is_binary:
        handle.write(base64.b64decode(data))
      else:
        handle.write(data)

  exec(compile(_code_source, "<student-source>", "exec"), namespace, namespace)

  total_weight = sum(test.get("weight", 1.0) for test in _tests) or 1.0
  earned = 0.0

  def _eval_simple_assert(code, ns):
    try:
      tree = ast.parse(code)
      if len(tree.body) != 1 or not isinstance(tree.body[0], ast.Assert):
        return None
      test_node = tree.body[0].test
      if isinstance(test_node, ast.Compare) and len(test_node.ops) == 1 and len(test_node.comparators) == 1:
        op = test_node.ops[0]
        if not isinstance(op, (ast.Eq, ast.In)):
          return None
        left_expr = ast.Expression(test_node.left)
        right_expr = ast.Expression(test_node.comparators[0])
        left_val = eval(compile(left_expr, "<assert>", "eval"), ns, ns)
        right_val = eval(compile(right_expr, "<assert>", "eval"), ns, ns)
        return (op, left_val, right_val)
      return None
    except Exception:
      return None

  for test in _tests:
    start = time.perf_counter()
    entry = {
      "name": test.get("name", "Unnamed test"),
      "hidden": bool(test.get("hidden", False)),
      "hint": test.get("hint"),
      "status": "passed",
      "message": None,
      "durationMs": 0.0,
      "weight": test.get("weight", 1.0)
    }
    try:
      test_code = test.get("code", "")
      maybe_eval = _eval_simple_assert(test_code, namespace)
      if maybe_eval is not None:
        op, left_val, right_val = maybe_eval
        if isinstance(op, ast.In):
          ok = left_val in right_val
        else:
          ok = left_val == right_val
        if ok:
          earned += entry["weight"]
        else:
          entry["status"] = "failed"
          entry["message"] = f"expected={right_val} actual={left_val}"
      else:
        exec(compile(test_code, "<feedback-test>", "exec"), namespace, namespace)
        earned += entry["weight"]
    except AssertionError as assertion_error:
      entry["status"] = "failed"
      entry["message"] = str(assertion_error)
    except Exception:
      entry["status"] = "errored"
      entry["message"] = traceback.format_exc()
      result["status"] = "runtime-error"
    finally:
      entry["durationMs"] = (time.perf_counter() - start) * 1000.0
      result["tests"].append(entry)

  result["score"] = max(0.0, min(1.0, earned / total_weight))
  if result["status"] == "success" and result["score"] < 1.0:
    result["status"] = "failed"
except Exception:
  result["status"] = "runtime-error"
  result["error"] = traceback.format_exc()

result
"""

  private def decodeResult(report: RunPythonResult): PythonRunResult = {
    val value = report.value
    val status = value("status").str match {
      case "success"       => PythonRunStatus.Success
      case "failed"        => PythonRunStatus.Failed
      case "runtime-error" => PythonRunStatus.RuntimeError
      case _               => PythonRunStatus.RuntimeError
    }
    val tests = value("tests").arr
      .map { entry =>
        val st = entry("status").str match {
          case "passed"  => PythonTestStatus.Passed
          case "failed"  => PythonTestStatus.Failed
          case "errored" => PythonTestStatus.Errored
          case _         => PythonTestStatus.Errored
        }
        PythonTestResult(
          name = entry("name").str,
          status = st,
          isHidden = entry("hidden").bool,
          message = toOptionString(entry("message")),
          durationMs = entry("durationMs").num,
          hint = toOptionString(entry("hint"))
        )
      }
      .toSeq
    val error = toOptionString(value("error"))
    val score = value("score").num

    PythonRunResult(status, tests, report.stdout, report.stderr, error, score)
  }

  private def toOptionString(value: ujson.Value): Option[String] =
    value.strOpt.filter(_.nonEmpty)
}
