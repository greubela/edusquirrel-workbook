package it.evadid.vm.simulation.python

import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog

/** Runs a Python file with console-only turtle methods, restoring the interpreter's module afterward. */
object PythonConsoleProgram {
  /** The JavaScript module through which [[PythonTurtleCalls.Traced]] calls reach the run's log: its
    * `call(receiver, call)` records `receiver -> call`, or only `call` without a receiver.
    */
  val traceModule = "_edusquirrel_console"

  /** The receiver named in traced turtle calls. */
  val turtleReceiver = "Turtle"

  /** The file name the program runs as: a traceback names it in the frames of the program's code. */
  val programFile = "<workbook>"

  /** `source` with a stub `turtle` module whose calls print themselves ([[PythonTurtleCalls.Logged]]) or enter the
    * run's log through [[traceModule]] ([[PythonTurtleCalls.Traced]]). Traced runs also log each call of a function
    * the program defines, with its arguments: `square(100)`, a method as `Box -> size(2)` (without `self`), a
    * constructor as `Box(1)`. Special methods other than constructors, generators, coroutines, lambdas and
    * comprehensions are not logged.
    */
  def wrap(source: String, calls: PythonTurtleCalls): String = {
    require(calls != PythonTurtleCalls.Native, "Native turtle calls run the source as written")
    val traced = if calls == PythonTurtleCalls.Traced then "True" else "False"
    val names = ujson.Arr.from(SnapTurtleCatalog.AllowedPythonNames.toSeq.sorted).render()
    val literal = ujson.Str(source).render()
    val receiver = ujson.Str(turtleReceiver).render()
    val file = ujson.Str(programFile).render()
    s"""def __edusquirrel_run_program():
       |    import sys
       |    import types
       |    import builtins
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
       |    turtle = types.ModuleType("turtle")
       |    def logged_call(name):
       |        def call(*args, **kwargs):
       |            values = [builtins.repr(value) for value in args]
       |            values.extend(key + "=" + builtins.repr(value) for key, value in kwargs.items())
       |            text = name + "(" + ", ".join(values) + ")"
       |            if $traced:
       |                # Streams are line-buffered: text printed before the call enters the log first.
       |                sys.stdout.flush()
       |                sys.stderr.flush()
       |                console.call($receiver, text)
       |            else:
       |                builtins.print(text)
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
       |        exec(compile($literal, $file, "exec"), namespace, namespace)
       |    finally:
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
