package it.evadid.vm.diagnostics

import upickle.default.ReadWriter
import upickle.implicits.key

/** A rule of style or risk a program's code breaks ([[DiagnosticKind.CodeSmell]]): it runs, but reads worse or may
  * behave unexpectedly in tests. The feedback demo's static checks report them, each place on its own.
  */
enum CodeSmell derives ReadWriter {
  /** There is no code, or no statement to run. */
  @key("empty-program") case EmptyProgram
  /** A line longer than recommended. */
  @key("long-line") case LongLine
  /** Spaces or tabs at the end of a line. */
  @key("trailing-whitespace") case TrailingWhitespace
  /** More consecutive blank lines than recommended. */
  @key("blank-lines") case BlankLines
  /** More `print` calls than debugging needs. */
  @key("print-calls") case PrintCalls
  /** A call of `input()`, which automatic tests cannot answer. */
  @key("input-call") case InputCall
  /** A `while True` loop, which may not end. */
  @key("endless-loop") case EndlessLoop
  /** A call of `time.sleep`, which slows tests down. */
  @key("sleep-call") case SleepCall
  /** A use of `random`, which makes tests non-deterministic. */
  @key("random-use") case RandomUse
  /** An imported name nothing uses. */
  @key("unused-import") case UnusedImport
  /** A function whose body never returns a value. */
  @key("missing-return") case MissingReturn
  /** Control structures nested deeper than recommended. */
  @key("deep-nesting") case DeepNesting
  /** A variable defined but never used. */
  @key("unused-variable") case UnusedVariable
  /** Statements after a `return` in the same block, which never run. */
  @key("unreachable-code") case UnreachableCode
}
