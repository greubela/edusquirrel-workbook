# Debugger variables by scope (design, agreed)

Status: design agreed with Andre on 19.12.2026 (sketches in the project thread "Debugger-Variablen nach Scope entwerfen").

The debugger ([`ProgramDebugger`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/debug/ProgramDebugger.scala))
shows a step's variables as one **hierarchical tree table** (name | value), built by
[`StepScopes`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/StepScopes.scala) in core:

1. **Module on top** ("Module (global)"), open, with the program's data.
2. **Calls between the module and the running call are hidden** behind one dashed row ("2 calls hidden: main() ›
   four_squares([25, 50, …])", more than three as first › … › last) until the reader shows them; shown, they stay shown
   while stepping until hidden again.
3. **The running call is open** below, marked with the executed line's colour.
4. Each call is a bar indented under its caller (at most three levels deep, so recursion does not run off to the
   right), titled with its parameters' values (`square(50)`, without `self`/`cls`) and its line. Shown calls between
   are closed and summarise their variables in the bar; each opens on its own.
5. Clicking a call's name marks the line it is at in the code (`CodeMirrorEditor.calledLine`).
6. Parameters carry a "Param" mark; a value new or changed since the step before (in the same call) is tinted with a dot.
7. Lists, tuples, dictionaries and objects unfold into their elements, entries and attributes. The tracer records them
   ([`StepVariable.items`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/ProgramSteps.scala),
   at most 50 per value and three levels deep, a value inside itself not again), so the debugger still never runs anything.

Rejected: a call stack with a table of the selected call only (one call at a time) and nested boxes (too narrow for
recursion).
