package it.evadid.vm.execution.python

import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.ExecutionRecording
import it.evadid.vm.execution.{ExecutionLimits, ModuleInputs, ProgramEntry, ProgramFile, ProgramValue}

/** The Python runtime every Pyodide run of a program uses, a console's ([[PythonConsoleProgram]]) as a unit test's
  * ([[it.evadid.vm.execution.unittest.ProgrammingTestRunner]]): the module `_eva_runtime` ([[bound]]) with
  *
  *  - `Run(prelude, budget, report, steps, inputs, end, seed)`, a run of a program's execution Python: `namespace()` gives the
  *    fresh namespace a run of the program starts in, the libraries' modules made by `prelude` with `_eva_library` ([[ExecutionRecording.library]]), for the run alone (their calls reach
  *    `_eva_record`, [[ExecutionRecording.record]], which counts them against the budget and reports them; their reads
  *    answer from the run's `inputs`, `_eva_inputs`, [[ExecutionRecording.inputs]], and its `input` the lines of
  *    those inputs, [[ModuleInputs.lines]]); while the
  *    run is entered (`with run:`), what it writes is counted against the budget and reported, and each call of a
  *    function the program defines is reported. The program is its files ([[it.evadid.vm.execution.ProgramFile]]):
  *    `compiled(files)` compiles each under its name, the run's program files from then on, and
  *    `execute(codes, namespace)` runs them in order in one namespace, which each file's module name imports, so that
  *    `from Circle import Circle` finds what the file defines. A run that traces `lines` (a unit test's) or records
  *    `steps` (the debugger's) does so with one trace function, which also counts each executed line of the program's
  *    files and its tests ([[testsFile]]) against the budget, records each line as a step up to `steps`
  *    and tells the run's `watchers` of the calls and returns of the program's code. Any other run (a console's, a
  *    grader's, the live mode's) traces only calls, which costs next to nothing: it counts no lines but the calls of the program's own
  *    functions, and its worker's time limit stops it ([[ExecutionLimits]]). A run that records steps, or only its `end`,
  *    reports its final state; with a `seed` the program's `random` starts from it;
  *  - `Budget(steps, output, commands, calls)`, the counts a run may spend ([[ExecutionLimits]]: executed lines,
  *    characters written, recorded module calls, traced calls of the program's own functions); spending past one raises
  *    `LimitExceeded`, which also ends a run that catches it;
  *  - the reports: `Streamed(console, calls)` passes the run's entries to the worker's console module as they happen
  *    ([[PythonConsoleProgram.traceModule]]), with the calls of the program's own functions when `calls`
  *    ([[it.evadid.vm.execution.ProgramRunRequest.recordCalls]]);
  *    `Collected()` keeps every entry for the run's record ([[collectedEntries]]) but no calls of the program's own
  *    functions, so that a test's run, which traces its lines, is bounded by them;
  *  - `outcome(run, error)`, how a run ended: `{"outcome": "Completed"}`, `{"outcome": "LimitExceeded"}` (a budget,
  *    the recorded steps, memory or the recursion depth ran out) or `{"outcome": "Failed", "error": traceback}`.
  */
object PythonRuntime {
  /** The file name the Python a converted program prints runs as ([[it.evadid.vm.execution.ProgramFile]]); Python as
    * written runs as its modules' names. A traceback names a file in the frames of its code.
    */
  val programFile = "<workbook>"

  /** The file name a unit test's assertions run as. */
  val testsFile = "<workbook-tests>"

  /** The file name the execution Python's prelude runs as. */
  val preludeFile = "<eva-prelude>"

  /** The kinds of a `Collected` report's entries: `["Output", text]`, `["Error", text]` and `["Module", json]` ([[PythonModuleStubs.Recorded]]); a report holds them as `{"entries": [...]}`.
    */
  val collectedEntries: Seq[String] = Seq("Output", "Error", "Module")

  /** Python statements that bind `name` to the runtime module, each line indented by `indent`. */
  def bound(name: String, indent: String = ""): String = {
    val names = ujson.Obj("PROGRAM" -> programFile, "TESTS" -> testsFile, "PRELUDE" -> preludeFile,
      "RECORD" -> ExecutionRecording.record, "INPUTS" -> ExecutionRecording.inputs, "LIBRARY" -> ExecutionRecording.library, "LINES" -> ModuleInputs.linesKey,
      "END_OF_INPUT" -> ModuleInputs.endOfInput, "MAX_ITEMS" -> ProgramStep.maxItems,
      "MAX_ITEM_DEPTH" -> ProgramStep.maxItemDepth, "MAX_VALUE_LENGTH" -> ProgramStep.maxValueLength)
    s"""$name = __import__("types").ModuleType("_eva_runtime")
       |$name.__dict__.update(${names.render()})
       |exec(compile(${ujson.Str(source).render()}, "<eva-runtime>", "exec"), $name.__dict__)""".stripMargin
      .linesIterator.map(indent + _).mkString("\n")
  }

  /** `files` as `Run.compiled` takes them: `[name, text, module]` each, `module` null for a file without one
    * ([[ProgramFile.module]]).
    */
  def fileList(files: Vector[ProgramFile]): ujson.Value =
    ujson.Arr.from(files.map(file => ujson.Arr(file.name, file.text, file.module.fold[ujson.Value](ujson.Null)(ujson.Str(_)))))

  /** The Python expression of `files` as `Run.compiled` takes them ([[fileList]]). */
  def files(files: Vector[ProgramFile]): String =
    parsed(fileList(files))

  /** The Python expression of `call` as `Run.main` takes it, `[function, arguments]`, or `None`. */
  def call(call: Option[ProgramEntry.Call]): String =
    call.fold("None")(call => parsed(ujson.Arr(ujson.Str(call.function.name), argumentList(call.arguments))))

  /** `values` as the runtime's `arguments` reads them: each its kind (`int`, `float`, `bool`, `list` of ints) and its
    * value as text, so that a whole number keeps its type and its digits.
    */
  def argumentList(values: Seq[ProgramValue]): ujson.Value = ujson.Arr.from(values.map { value =>
    val (kind, text) = value match {
      case ProgramValue.Bool(value) => "bool" -> value.toString
      case ProgramValue.Integer(value) => "int" -> value.toString
      case ProgramValue.Number(value) => "float" -> value.toString
      case ProgramValue.NumberList(values) => "list" -> values.mkString(",")
    }
    ujson.Arr(kind, text)
  })

  private def parsed(value: ujson.Value): String = s"__import__(\"json\").loads(${ujson.Str(JsonText.render(value)).render()})"

  /** The Python call whose JSON a budget of `limits` is: `Budget(steps, output, commands, calls)`. */
  def budget(runtime: String, limits: ExecutionLimits, runs: Int = 1): String =
    s"$runtime.Budget(${limits.maxSteps * runs}, ${limits.maxOutput * runs}, ${limits.maxCommands}, ${limits.maxCalls})"

  /** The runtime's Python; [[bound]] defines the names it reads: the file names `PROGRAM`, `TESTS` and `PRELUDE`, the
    * name of the recording function `RECORD`, the name of the inputs `INPUTS`, the key of their lines `LINES` and why
    * reading past them fails `END_OF_INPUT`, and the bounds `MAX_ITEMS`, `MAX_ITEM_DEPTH` and
    * `MAX_VALUE_LENGTH`.
    */
  private val source: String =
    """import builtins
import json
import math
import sys
import traceback
import types
# Bound here, so a program replacing sys._getframe does not change where its calls are recorded.
from sys import _getframe


class LimitExceeded(BaseException):
    pass


def arguments(values):
    # The values of a call, each as its kind and text (PythonRuntime.argumentList).
    def read(kind, text):
        if kind == "bool":
            return text == "true"
        if kind == "int":
            return int(text)
        if kind == "float":
            return float(text)
        return [int(value) for value in text.split(",") if value]
    return [read(kind, text) for kind, text in values]


class Budget:
    def __init__(self, steps, output, commands, calls):
        self.left = [steps, output, commands, calls]

    def exceeded(self):
        return any(left < 0 for left in self.left)

    def spend(self, index, amount):
        self.left[index] -= amount
        if self.left[index] < 0:
            raise LimitExceeded()


def shown(value):
    try:
        return builtins.repr(value)
    except Exception:
        return "?"


def recorded(name, args, kwargs, at):
    # The JSON of a recorded call (PythonModuleStubs.Recorded): its finite numbers (not booleans), its texts, what a
    # read answered and the program's line that made it.
    numbers = [float(value) for value in args if type(value) in (int, float) and math.isfinite(value)]
    texts = [value for value in args if type(value) is str]
    call = {"call": name, "numbers": numbers, "texts": texts}
    answered = kwargs.get("answered")
    if type(answered) in (int, float) and math.isfinite(answered):
        call["answered"] = float(answered)
    if at is not None:
        call["at"] = at
    return json.dumps(call)


class Streamed:
    def __init__(self, console, calls):
        self.console = console
        self.calls = calls

    def output(self, kind, text, stream):
        stream.write(text)

    def call(self, owner, text):
        self.console.call(owner, text)

    def module(self, call):
        self.console.module(call)

    def step(self, state):
        self.console.step(json.dumps(state))


class Collected:
    calls = False

    def __init__(self):
        self.clear()

    def clear(self):
        self.entries = []

    def add(self, entry):
        self.entries.append(entry)

    def output(self, kind, text, stream):
        self.add([kind, text])

    def call(self, owner, text):
        pass

    def module(self, call):
        self.add(["Module", call])

    def step(self, state):
        pass

    def log(self):
        return {"entries": list(self.entries)}


class Output:
    encoding = "utf-8"

    def __init__(self, run, kind, stream):
        self.run = run
        self.kind = kind
        self.stream = stream

    def write(self, text):
        self.run.budget.spend(1, len(text))
        self.run.report.output(self.kind, text, self.stream)
        return len(text)

    def flush(self):
        self.stream.flush()

    def isatty(self):
        return False


def parts(value, depth, seen):
    # What a reader can unfold: elements, entries, an object's data attributes; not a value inside itself.
    if depth >= MAX_ITEM_DEPTH or builtins.id(value) in seen:
        return []
    try:
        if builtins.isinstance(value, (builtins.list, builtins.tuple)):
            pairs = [("[" + builtins.str(index) + "]", item) for index, item in builtins.enumerate(value[:MAX_ITEMS])]
        elif builtins.isinstance(value, builtins.dict):
            pairs = [(shown(key), item) for key, item in builtins.list(value.items())[:MAX_ITEMS]]
        elif builtins.hasattr(value, "__dict__") and not builtins.isinstance(value, (builtins.type, types.ModuleType)) and not builtins.callable(value):
            pairs = [(key, item) for key, item in builtins.list(builtins.vars(value).items())
                     if not key.startswith("__") and not builtins.callable(item)][:MAX_ITEMS]
        else:
            return []
    except Exception:
        return []
    inside = seen | {builtins.id(value)}
    return [described(key, item, False, depth + 1, inside) for key, item in pairs]


def described(name, value, parameter, depth, seen):
    entry = {"name": name, "value": shown(value)[:MAX_VALUE_LENGTH]}
    if parameter:
        entry["parameter"] = True
    kind = builtins.type(value)
    # The program's classes are those its shared namespace defines, which runs as __main__.
    if builtins.getattr(kind, "__module__", None) == "__main__":
        entry["instance"] = {"className": kind.__name__, "identity": builtins.format(builtins.id(value), "x")}
    items = parts(value, depth, seen)
    if items:
        entry["items"] = items
    return entry


def variables(local, module, parameters):
    # At module level the program's data, not its definitions, the turtle functions, modules or the run's inputs.
    return [described(name, value, name in parameters, 0, builtins.frozenset()) for name, value in builtins.list(local.items())
            if not name.startswith("__") and not (module and (name == INPUTS or builtins.callable(value) or builtins.isinstance(value, types.ModuleType)))]


def parameters_of(code):
    # Positional and keyword-only parameters, then *args and **kwargs (CO_VARARGS, CO_VARKEYWORDS).
    count = code.co_argcount + code.co_kwonlyargcount + (1 if code.co_flags & 0x4 else 0) + (1 if code.co_flags & 0x8 else 0)
    return builtins.frozenset(code.co_varnames[:count])


def place(frame):
    # Where a frame of the program's code is (ProgramLine): its file and line.
    return {"file": frame.f_code.co_filename, "line": frame.f_lineno}


class Imported(types.ModuleType):
    # One of the program's own modules as another imports it: the namespace all the program's files share.
    def __init__(self, name, namespace):
        super().__init__(name)
        self.__dict__["_eva_namespace"] = namespace

    def __getattr__(self, attribute):
        try:
            return self.__dict__["_eva_namespace"][attribute]
        except KeyError:
            raise AttributeError(attribute) from None


def frames_of(frame, files):
    frames = []
    current = frame
    while current is not None:
        if current.f_code.co_filename in files:
            module = current.f_code.co_name == "<module>"
            entry = {"at": place(current), "variables": variables(current.f_locals, module,
                     builtins.frozenset() if module else parameters_of(current.f_code))}
            if not module:
                entry["function"] = current.f_code.co_name
            frames.append(entry)
        current = current.f_back
    frames.reverse()
    return frames


class Run:
    def __init__(self, prelude, budget, report, steps=None, lines=True, inputs=None, end=False, seed=None):
        self.prelude = compile(prelude, PRELUDE, "exec")
        self.inputs = {} if inputs is None else inputs
        self.lines = lines or steps is not None
        self.budget = budget
        self.report = report
        self.steps = steps
        self.end = end
        self.seed = seed
        self.random = None
        self.step_count = 0
        self.last_at = None
        self.files = frozenset((PROGRAM,))
        self.replaced = {}
        self.recorders = []
        self.watchers = []
        self.previous = None
        self.lines_read = 0

    def read_line(self, prompt=""):
        # Python's input(): the prompt is output, the answer the input's next line; there is none past the last.
        sys.stdout.write(builtins.str(prompt))
        lines = self.inputs.get(LINES, [])
        if self.lines_read >= builtins.len(lines):
            raise EOFError(END_OF_INPUT)
        self.lines_read += 1
        return lines[self.lines_read - 1]

    def namespace(self):
        namespace = {"__name__": "__main__", "input": self.read_line, RECORD: self.record, INPUTS: self.inputs, LIBRARY: self.library}
        exec(self.prelude, namespace, namespace)
        del namespace[LIBRARY]
        return namespace

    def library(self, name, members):
        # Makes the module `name` of a library, with its members.
        module = types.ModuleType(name)
        module.__dict__.update(members)
        self.provide(name, module)
        return module

    def provide(self, name, module):
        # What `import name` gives the program until the run is left.
        if name not in self.replaced:
            self.replaced[name] = (name in sys.modules, sys.modules.get(name))
        sys.modules[name] = module

    def flush(self):
        # Streams are line-buffered: text written before an entry enters the log first.
        sys.stdout.flush()
        sys.stderr.flush()

    def record(self, name, args, kwargs):
        # Returns the call as it was reported.
        for recorder in self.recorders:
            recorder(name, args, kwargs)
        self.budget.spend(2, 1)
        self.flush()
        call = recorded(name, args, kwargs, self.site())
        self.report.module(call)
        return call

    def site(self):
        # The place in the program's code that made the call: the innermost frame of one of the program's files.
        frame = _getframe(2)
        while frame is not None and frame.f_code.co_filename not in self.files:
            frame = frame.f_back
        return None if frame is None else place(frame)

    def compiled(self, files):
        # The program's files ([name, text, module]) compiled under their names, the run's program files from now on.
        codes = [(compile(text, name, "exec"), module) for name, text, module in files]
        self.files = frozenset(name for name, _, _ in files)
        if self.end and files:
            name, text, _ = files[-1]
            self.last_at = {"file": name, "line": builtins.max(1, builtins.len(text.splitlines()))}
        return codes

    def execute(self, codes, namespace):
        # Runs the compiled files in order in `namespace`, which each file's module name imports.
        for _, module in codes:
            if module is not None:
                self.provide(module, Imported(module, namespace))
        for code, _ in codes:
            exec(code, namespace, namespace)

    def trace(self, frame, event, argument):
        code = frame.f_code
        program = code.co_filename in self.files
        if not program and code.co_filename != TESTS:
            return None
        if event == "line":
            self.budget.spend(0, 1)
            if self.steps is not None and program:
                self.step(frame)
        elif program and (event == "call" or event == "return"):
            if event == "call" and self.report.calls:
                self.call(frame)
            for watcher in self.watchers:
                watcher(frame, event)
        return self.trace

    def profile(self, frame, event, argument):
        if event == "call" and frame.f_code.co_filename in self.files:
            self.call(frame)

    def call(self, frame):
        code = frame.f_code
        name = code.co_name
        # Only the program's own functions (CO_OPTIMIZED; class bodies are not), and not generators or coroutines,
        # which would repeat at every resumption.
        if name.startswith("<") or not code.co_flags & 0x1 or code.co_flags & 0x2A0:
            return
        if name.startswith("__") and name.endswith("__") and name != "__init__":
            return
        self.budget.spend(3, 1)
        if not self.report.calls:
            return
        local = frame.f_locals
        parameters = list(code.co_varnames[:code.co_argcount + code.co_kwonlyargcount])
        owner = ""
        if parameters and parameters[0] == "self" and "self" in local:
            owner = builtins.type(local["self"]).__name__
            parameters = parameters[1:]
        elif parameters and parameters[0] == "cls" and builtins.isinstance(local.get("cls"), builtins.type):
            owner = local["cls"].__name__
            parameters = parameters[1:]
        arguments = ", ".join(shown(local[parameter]) for parameter in parameters if parameter in local)
        self.flush()
        if name == "__init__" and owner:
            self.report.call("", owner + "(" + arguments + ")")
        else:
            self.report.call(owner, name + "(" + arguments + ")")

    def step(self, frame):
        if self.step_count >= self.steps:
            raise LimitExceeded()
        self.step_count += 1
        self.last_at = place(frame)
        self.flush()
        self.report.step({"at": self.last_at, "frames": frames_of(frame, self.files)})

    def ended(self, failed, namespace):
        # The state the run ended in, at the line of the last step (a run that records only this state: the program's last line): the calls the error left, else the module's.
        if self.last_at is None:
            return
        sys.settrace(None)
        sys.setprofile(None)
        inner = None
        while failed is not None:
            if failed.tb_frame.f_code.co_filename in self.files:
                inner = failed.tb_frame
            failed = failed.tb_next
        frames = frames_of(inner, self.files) if inner is not None else [{"at": self.last_at, "variables": variables(namespace, True, builtins.frozenset())}]
        self.flush()
        state = {"at": self.last_at, "frames": frames, "ended": True}
        if self.end:
            state["names"] = list({**builtins.__dict__, **namespace})
        self.report.step(state)

    def __enter__(self):
        self.previous = (sys.gettrace(), sys.getprofile(), sys.stdout, sys.stderr)
        sys.stdout = Output(self, "Output", sys.stdout)
        sys.stderr = Output(self, "Error", sys.stderr)
        if self.seed is not None:
            import random
            self.random = (random, random.getstate())
            random.seed(self.seed)
        if self.lines:
            sys.settrace(self.trace)
        else:
            sys.setprofile(self.profile)
        return self

    def __exit__(self, kind, error, failed):
        trace, profile, stdout, stderr = self.previous
        sys.settrace(trace)
        sys.setprofile(profile)
        if self.random is not None:
            module, state = self.random
            module.setstate(state)
        try:
            sys.stdout.flush()
            sys.stderr.flush()
        except BaseException:
            pass
        sys.stdout, sys.stderr = stdout, stderr
        for module, (had, previous) in self.replaced.items():
            if had:
                sys.modules[module] = previous
            else:
                sys.modules.pop(module, None)
        self.replaced = {}
        return False

    def main(self, files, call=None):
        # Runs the program's files from a fresh namespace, then the call `[function, arguments]` of a run that starts
        # at one; how it ended (outcome).
        codes = self.compiled(files)
        with self:
            # The prelude provides the libraries' modules, which the run replaces again.
            namespace = self.namespace()
            try:
                self.execute(codes, namespace)
                if call is not None:
                    name, *members = call[0].split(".")
                    function = namespace[name]
                    for member in members:
                        function = getattr(function, member)
                    function(*arguments(call[1]))
            except BaseException as error:
                self.ended(error.__traceback__, namespace)
                return outcome(self, error)
            self.ended(None, namespace)
        return outcome(self, None)


def limited(run, error):
    return run.budget.exceeded() or isinstance(error, (LimitExceeded, MemoryError, RecursionError))


def outcome(run, error):
    if limited(run, error):
        return {"outcome": "LimitExceeded"}
    if error is None:
        return {"outcome": "Completed"}
    return {"outcome": "Failed", "error": "".join(traceback.format_exception(builtins.type(error), error, error.__traceback__))}
"""
}
