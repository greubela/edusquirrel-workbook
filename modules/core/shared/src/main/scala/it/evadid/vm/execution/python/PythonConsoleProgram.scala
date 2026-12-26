package it.evadid.vm.execution.python


/** Runs a Python file with console-only turtle methods, restoring the interpreter's module afterward. */
object PythonConsoleProgram {
  /** The JavaScript module through which [[PythonTurtleCalls.Traced]] calls reach the run's log: its
    * `call(receiver, call)` records `receiver -> call` of the program's own code, or only `call` without a receiver;
    * `module(json)` records a call of a module's recording stub ([[PythonModuleStubs.Recorded]]); `step(json)` records
    * a [[it.evadid.vm.execution.ProgramLogKind.Step]] of a stepped run.
    */
  val traceModule = "_edusquirrel_console"

  /** The file name the program runs as: a traceback names it in the frames of the program's code. */
  val programFile = "<workbook>"

  /** `source` with the stub module `turtle` ([[PythonModuleStubs]]) whose calls print themselves
    * ([[PythonTurtleCalls.Logged]]) or enter the run's log as typed module calls through [[traceModule]]
    * ([[PythonTurtleCalls.Traced]]); its functions are also bound as the program's globals. Traced runs also log each call of a function
    * the program defines, with its arguments: `square(100)`, a method as `Box -> size(2)` (without `self`), a
    * constructor as `Box(1)`. Special methods other than constructors, generators, coroutines, lambdas and
    * comprehensions are not logged. A stepped run (traced only, at most `steps` steps) also logs each line of the program before it runs as a
    * [[ProgramLogKind.Step]] ([[ProgramStep]]: the line and the program's calls with their variables), and stops with a
    * `StepLimitReached` error before a step beyond `steps`. When it ends, also by an error, it logs its final state
    * as a last step ([[ProgramStep.ended]]): at the line of the step before it, with the calls the error left, or the
    * module's variables.
    */
  def wrap(source: String, calls: PythonTurtleCalls, steps: Option[Int] = None): String = {
    require(calls != PythonTurtleCalls.Native, "Native turtle calls run the source as written")
    require(steps.isEmpty || calls == PythonTurtleCalls.Traced, "Steps enter the log of traced runs")
    require(steps.forall(_ > 0), "A stepped run runs at least one step")
    val traced = if calls == PythonTurtleCalls.Traced then "True" else "False"
    val stepped = if steps.isDefined then "True" else "False"
    val maxSteps = steps.getOrElse(0)
    val names = ujson.Arr.from(PythonModuleStubs.turtleNames).render()
    val literal = ujson.Str(source).render()
    val record = PythonModuleStubs.recordFunction("console.module").linesIterator.map("    " + _).mkString("\n")
    val file = ujson.Str(programFile).render()
    s"""def __edusquirrel_run_program():
       |    import sys
       |    import types
       |    import builtins
       |    import json
       |    if $traced:
       |        import $traceModule as console
       |    def shown(value):
       |        try:
       |            return builtins.repr(value)
       |        except Exception:
       |            return "?"
       |    def trace_function(frame, event, arg):
       |        code = frame.f_code
       |        name = code.co_name
       |        # Only calls of the program's own functions (CO_OPTIMIZED; class bodies are not), and not generators or
       |        # coroutines, which would repeat at every resumption.
       |        if event != "call" or code.co_filename != $file or name.startswith("<") or not code.co_flags & 0x1 or code.co_flags & 0x2A0:
       |            return
       |        if name.startswith("__") and name.endswith("__") and name != "__init__":
       |            return
       |        local = frame.f_locals
       |        parameters = list(code.co_varnames[:code.co_argcount + code.co_kwonlyargcount])
       |        owner = ""
       |        if parameters and parameters[0] == "self" and "self" in local:
       |            owner = builtins.type(local["self"]).__name__
       |            parameters = parameters[1:]
       |        elif parameters and parameters[0] == "cls" and builtins.isinstance(local.get("cls"), builtins.type):
       |            owner = local["cls"].__name__
       |            parameters = parameters[1:]
       |        arguments = ", ".join(shown(local[parameter]) for parameter in parameters if parameter in local)
       |        sys.stdout.flush()
       |        sys.stderr.flush()
       |        if name == "__init__" and owner:
       |            console.call("", owner + "(" + arguments + ")")
       |        else:
       |            console.call(owner, name + "(" + arguments + ")")
       |    class StepLimitReached(Exception):
       |        pass
       |    # Its error names it alone, not the wrapper it is defined in.
       |    StepLimitReached.__qualname__ = "StepLimitReached"
       |    def parts(value, depth, seen):
       |        # What a reader can unfold: elements, entries, an object's data attributes; not a value inside itself.
       |        if depth >= ${ProgramStep.maxItemDepth} or builtins.id(value) in seen:
       |            return []
       |        try:
       |            if builtins.isinstance(value, (builtins.list, builtins.tuple)):
       |                pairs = [("[" + builtins.str(index) + "]", item) for index, item in builtins.enumerate(value[:${ProgramStep.maxItems}])]
       |            elif builtins.isinstance(value, builtins.dict):
       |                pairs = [(shown(key), item) for key, item in builtins.list(value.items())[:${ProgramStep.maxItems}]]
       |            elif builtins.hasattr(value, "__dict__") and not builtins.isinstance(value, (builtins.type, types.ModuleType)) and not builtins.callable(value):
       |                pairs = [(key, item) for key, item in builtins.list(builtins.vars(value).items())
       |                         if not key.startswith("__") and not builtins.callable(item)][:${ProgramStep.maxItems}]
       |            else:
       |                return []
       |        except Exception:
       |            return []
       |        inside = seen | {builtins.id(value)}
       |        return [described(key, item, False, depth + 1, inside) for key, item in pairs]
       |    def described(name, value, parameter, depth, seen):
       |        entry = {"name": name, "value": shown(value)[:${ProgramStep.maxValueLength}]}
       |        if parameter:
       |            entry["parameter"] = True
       |        items = parts(value, depth, seen)
       |        if items:
       |            entry["items"] = items
       |        return entry
       |    def variables(local, module, parameters):
       |        # At module level the program's data, not its definitions, the turtle functions or modules.
       |        return [described(name, value, name in parameters, 0, builtins.frozenset()) for name, value in builtins.list(local.items())
       |                if not name.startswith("__") and not (module and (builtins.callable(value) or builtins.isinstance(value, types.ModuleType)))]
       |    def parameters_of(code):
       |        # Positional and keyword-only parameters, then *args and **kwargs (CO_VARARGS, CO_VARKEYWORDS).
       |        count = code.co_argcount + code.co_kwonlyargcount + (1 if code.co_flags & 0x4 else 0) + (1 if code.co_flags & 0x8 else 0)
       |        return builtins.frozenset(code.co_varnames[:count])
       |    def frames_of(frame):
       |        frames = []
       |        current = frame
       |        while current is not None:
       |            if current.f_code.co_filename == $file:
       |                module = current.f_code.co_name == "<module>"
       |                entry = {"line": current.f_lineno, "variables": variables(current.f_locals, module,
       |                         builtins.frozenset() if module else parameters_of(current.f_code))}
       |                if not module:
       |                    entry["function"] = current.f_code.co_name
       |                frames.append(entry)
       |            current = current.f_back
       |        frames.reverse()
       |        return frames
       |    step_count = [0]
       |    last_line = [None]
       |    def step_function(frame, event, arg):
       |        if frame.f_code.co_filename != $file:
       |            return None
       |        if event == "line":
       |            if step_count[0] >= $maxSteps:
       |                raise StepLimitReached("The program was stopped after $maxSteps steps.")
       |            step_count[0] += 1
       |            last_line[0] = frame.f_lineno
       |            sys.stdout.flush()
       |            sys.stderr.flush()
       |            console.step(json.dumps({"line": frame.f_lineno, "frames": frames_of(frame)}))
       |        return step_function
       |    def final_step(failed):
       |        # The state the run ended in, at the line of the last step: the calls the error left, else the module's.
       |        sys.settrace(None)
       |        if last_line[0] is None:
       |            return
       |        inner = None
       |        while failed is not None:
       |            if failed.tb_frame.f_code.co_filename == $file:
       |                inner = failed.tb_frame
       |            failed = failed.tb_next
       |        frames = frames_of(inner) if inner is not None else [{"line": last_line[0], "variables": variables(namespace, True, builtins.frozenset())}]
       |        sys.stdout.flush()
       |        sys.stderr.flush()
       |        console.step(json.dumps({"line": last_line[0], "frames": frames, "ended": True}))
       |$record
       |    turtle = types.ModuleType("turtle")
       |    def logged_call(name):
       |        def call(*args, **kwargs):
       |            if $traced:
       |                # Streams are line-buffered: text printed before the call enters the log first.
       |                sys.stdout.flush()
       |                sys.stderr.flush()
       |                record(name, args)
       |            else:
       |                values = [builtins.repr(value) for value in args]
       |                values.extend(key + "=" + builtins.repr(value) for key, value in kwargs.items())
       |                builtins.print(name + "(" + ", ".join(values) + ")")
       |        return call
       |    turtle.__all__ = $names
       |    for name in turtle.__all__:
       |        setattr(turtle, name, logged_call(name))
       |    previous = sys.modules.get("turtle")
       |    had_previous = "turtle" in sys.modules
       |    namespace = globals()
       |    namespace["__name__"] = "__main__"
       |    namespace.setdefault("println", builtins.print)
       |    for name in turtle.__all__:
       |        namespace.setdefault(name, getattr(turtle, name))
       |    sys.modules["turtle"] = turtle
       |    try:
       |        if $traced:
       |            sys.setprofile(trace_function)
       |        if $stepped:
       |            sys.settrace(step_function)
       |        try:
       |            exec(compile($literal, $file, "exec"), namespace, namespace)
       |        except BaseException:
       |            if $stepped:
       |                final_step(sys.exc_info()[2])
       |            raise
       |        if $stepped:
       |            final_step(None)
       |    finally:
       |        if $stepped:
       |            sys.settrace(None)
       |        if $traced:
       |            sys.setprofile(None)
       |        if had_previous:
       |            sys.modules["turtle"] = previous
       |        else:
       |            sys.modules.pop("turtle", None)
       |__edusquirrel_run_program()
       |""".stripMargin
  }

  /** What the error of a [[wrap]]ped run, a traceback as Python prints it, says about the program: with `frames`, the
    * frames of the program's code ([[programFile]]) with the lines Python prints below them, then the error, one per
    * line. The interpreter's and the wrapper's frames and the traceback headers are dropped; chained errors keep the
    * line Python puts between them. `None` when `traceback` holds no traceback.
    */
  def programError(traceback: String, frames: Boolean): Option[String] = {
    val header = "Traceback (most recent call last):"
    val lines = traceback.linesIterator.toVector
    Option.when(lines.exists(_.contains(header))) {
      val kept = lines.foldLeft((TracebackPart.Before: TracebackPart, Vector.empty[String])) { case ((part, kept), line) =>
        // Tracebacks of exception groups indent their lines behind `|` margins.
        val margin = line.takeWhile(c => c == ' ' || c == '|').length
        val content = line.drop(margin)
        part match {
          case _ if line.contains(header) => (TracebackPart.Frame(shown = false, margin = Int.MaxValue), kept)
          case TracebackPart.Before => (part, kept)
          case _: TracebackPart.Frame if content.startsWith("File \"") =>
            val shown = frames && content.startsWith(s"File \"$programFile\"")
            (TracebackPart.Frame(shown, margin), if shown then kept :+ line else kept)
          case TracebackPart.Frame(shown, frameMargin) if margin > frameMargin || content.startsWith("[Previous line repeated") =>
            (part, if shown then kept :+ line else kept)
          case _ => (TracebackPart.Error, kept :+ line)
        }
      }._2
      kept.dropWhile(_.isBlank).reverse.dropWhile(_.isBlank).reverse.mkString("\n")
    }
  }

  /** Where a line of a traceback is ([[programError]]): before it; in a frame, shown or not, which the lines indented
    * beyond its `margin` belong to; or in the error.
    */
  private enum TracebackPart {
    case Before
    case Frame(shown: Boolean, margin: Int)
    case Error
  }
}
