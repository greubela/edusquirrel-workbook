package it.evadid.vm.simulation.python

/** How Pyodide treats turtle calls: the browser has no turtle window, so console runs replace the module. */
enum PythonTurtleCalls derives upickle.default.ReadWriter {
  /** The program's own `turtle` import, e.g. for tests that provide one. */
  @upickle.implicits.key("Native")
  case Native
  /** Each call prints itself, e.g. `forward(100)`, for programs whose drawing is reported as text. */
  @upickle.implicits.key("Logged")
  case Logged
  /** Calls draw nothing but enter the run's log as [[ProgramLogKind.Call]] entries, e.g. `Turtle -> forward(100)`;
    * drawings come from BeExpression.
    */
  @upickle.implicits.key("Traced")
  case Traced
}
