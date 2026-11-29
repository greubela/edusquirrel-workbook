package it.evadid.vm.simulation.python

import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog

/** Runs a Python file with console-only turtle methods, restoring the interpreter's module afterward. */
object PythonConsoleProgram {
  /** The JavaScript module through which [[PythonTurtleCalls.Traced]] calls reach the run's log: its
    * `call(receiver, call)` records `receiver -> call`.
    */
  val traceModule = "_edusquirrel_console"

  /** The receiver named in traced turtle calls. */
  val turtleReceiver = "Turtle"

  /** `source` with a stub `turtle` module whose calls print themselves ([[PythonTurtleCalls.Logged]]) or enter the
    * run's log through [[traceModule]] ([[PythonTurtleCalls.Traced]]).
    */
  def wrap(source: String, calls: PythonTurtleCalls): String = {
    require(calls != PythonTurtleCalls.Native, "Native turtle calls run the source as written")
    val traced = if calls == PythonTurtleCalls.Traced then "True" else "False"
    val names = ujson.Arr.from(SnapTurtleCatalog.AllowedPythonNames.toSeq.sorted).render()
    val literal = ujson.Str(source).render()
    val receiver = ujson.Str(turtleReceiver).render()
    s"""def __edusquirrel_run_program():
       |    import sys
       |    import types
       |    import builtins
       |    if $traced:
       |        import $traceModule as console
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
       |        exec(compile($literal, "<workbook>", "exec"), namespace, namespace)
       |    finally:
       |        if had_previous:
       |            sys.modules["turtle"] = previous
       |        else:
       |            sys.modules.pop("turtle", None)
       |__edusquirrel_run_program()
       |""".stripMargin
  }
}
