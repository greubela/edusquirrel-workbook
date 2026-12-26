package it.evadid.vm.execution.python

import it.evadid.vm.execution.ProgramRunRecord

/** The variables of a step of a [[it.evadid.vm.execution.ProgramRunRecord.Stepped]] run as the debugger's tree table shows them (design:
  * `docs/lookandfeel/debugger-variables.md`): the module on top, then the
  * calls, each indented under its caller. By default the calls between the module and the call running the line are
  * hidden behind one row until the reader shows them; the module and the running call are open, the calls between
  * them closed with a summary of their variables. Variables with [[StepVariable.items]] unfold into rows of their own.
  * A variable is `changed` when it is new or holds another value than at the step before, in a call that ran there
  * too (same depth, same function).
  */
object StepScopes {

  /** What the reader chose: whether the calls between the module and the running call are shown, which calls they
    * opened or closed against their default (by depth, the module 0), and which variables they unfolded (by [[Row.Variable.path]]).
    */
  final case class View(callsShown: Boolean = false, toggledCalls: Set[Int] = Set.empty, unfolded: Set[Vector[String]] = Set.empty) {
    def toggleCalls: View = copy(callsShown = !callsShown)

    def toggleCall(depth: Int): View = copy(toggledCalls = if toggledCalls(depth) then toggledCalls - depth else toggledCalls + depth)

    def toggleVariable(path: Vector[String]): View = copy(unfolded = if unfolded(path) then unfolded - path else unfolded + path)
  }

  /** The deepest indentation of a call: deeper calls stay at it, so the table does not run off to the right. */
  val maxLevel = 3

  /** The longest value a call's title or summary repeats before it is cut with `…`. */
  val shortValueLength = 16

  enum Row {
    /** The call at `depth` of the step's frames (the module is the frame without function), indented to `level`. */
    case Call(depth: Int, level: Int, frame: StepFrame, open: Boolean, running: Boolean)

    /** The calls between the module and the running call, hidden (`shown` false) or shown below this row. */
    case Calls(level: Int, calls: Vector[StepFrame], shown: Boolean)

    /** A variable or an item of one at `level`; its `path` is its call's depth, its name and the names of the items
      * leading to it.
      */
    case Variable(path: Vector[String], level: Int, variable: StepVariable, changed: Boolean, unfolded: Boolean)

    /** An open call without variables. */
    case Empty(level: Int)
  }

  /** The rows of step `index` of `run` in `view`; none for a position without step. */
  def rows(run: ProgramRunRecord.Stepped, index: Int, view: View): Vector[Row] = run.steps.lift(index).fold(Vector.empty) { step =>
    val previous = run.steps.lift(index - 1).fold(Vector.empty[StepFrame])(_.frames)
    val frames = step.frames
    val module = frames.headOption.filter(_.function.isEmpty)
    val first = module.size
    val calls = frames.drop(first)
    val between = calls.dropRight(1)

    def changedIn(depth: Int): Option[Vector[StepVariable]] =
      previous.lift(depth).filter(_.function == frames(depth).function).map(_.variables)

    def call(depth: Int, level: Int): Vector[Row] = {
      val running = depth == frames.size - 1
      val open = (depth < first || running) != view.toggledCalls(depth)
      val frame = frames(depth)
      Row.Call(depth, level, frame, open, running) +: (if !open then Vector.empty
      else if frame.variables.isEmpty then Vector(Row.Empty(level + 1))
      else variables(Vector(depth.toString), level + 1, frame.variables, changedIn(depth), view))
    }

    val shownBetween = if between.isEmpty then Vector.empty
    else Row.Calls(1, between, view.callsShown) +: (if view.callsShown then between.indices.flatMap(index =>
      call(first + index, (index + 1).min(maxLevel))).toVector else Vector.empty)
    val runningLevel = if view.callsShown then calls.size.min(maxLevel) else calls.size.min(1)
    module.fold(Vector.empty[Row])(_ => call(0, 0)) ++ shownBetween ++
      calls.lastOption.fold(Vector.empty[Row])(_ => call(frames.size - 1, runningLevel))
  }

  private def variables(path: Vector[String], level: Int, found: Vector[StepVariable], before: Option[Vector[StepVariable]],
      view: View): Vector[Row] =
    found.flatMap { variable =>
      val at = path :+ variable.name
      val earlier = before.map(_.find(_.name == variable.name))
      val changed = earlier.exists(_.forall(_.value != variable.value))
      val unfolded = variable.items.nonEmpty && view.unfolded(at)
      Row.Variable(at, level, variable, changed, unfolded) +:
        (if unfolded then variables(at, level + 1, variable.items, earlier.map(_.fold(Vector.empty)(_.items)), view) else Vector.empty)
    }

  /** A call as its row names it: `square(50)`, its parameters' values shortened, without a method's `self` or `cls`. */
  def title(frame: StepFrame): Option[String] = frame.function.map { name =>
    val parameters = frame.variables.filter(_.parameter)
    val shownParameters = if parameters.headOption.exists(first => first.name == "self" || first.name == "cls") then parameters.tail else parameters
    s"$name(${shownParameters.map(parameter => short(parameter.value)).mkString(", ")})"
  }

  /** A closed call's variables in one line: `sizes=[25, 50, 75, 1…, size=50`. */
  def summary(frame: StepFrame): String = frame.variables.map(variable => s"${variable.name}=${short(variable.value)}").mkString(", ")

  /** Hidden calls in one line: their titles joined by ` › `, more than three as the first and the last around `…`. */
  def path(calls: Vector[StepFrame]): String = {
    val titles = calls.flatMap(title)
    (if titles.size > 3 then Vector(titles.head, "…", titles.last) else titles).mkString(" › ")
  }

  private def short(value: String): String = if value.length > shortValueLength then value.take(shortValueLength - 1) + "…" else value
}
