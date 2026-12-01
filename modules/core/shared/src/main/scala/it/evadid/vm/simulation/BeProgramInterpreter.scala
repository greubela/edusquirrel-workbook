package it.evadid.vm.simulation

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.core.util.io.Serializer
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeFunctionCall, BeMemberAccess, BeObjectExpression, BeUseValue}
import it.evadid.vm.conversion.snapexpression.{SnapControlFlow, SnapExpressionSupport}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{BeModule, BeModules, ListFunctionality, ModuleCommand, SystemCommand, TextFunctionality}
import it.evadid.vm.simulation.data.{ListCommand, ProgramArgument}
import it.evadid.vm.simulation.turtle.{TurtleCommandSites, TurtleExecutionLimits, TurtleExecutionStatus}
import it.evadid.vm.types.{BeDataValueLiteral, BeUseValueReference}
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog

import scala.annotation.tailrec
import scala.util.control.NonFatal

/** Where execution starts: the program's startup code, or one function called with numbers and new lists. */
enum ProgramEntry {
  case Startup
  case Call(function: String, arguments: Seq[ProgramArgument] = Nil)
}

/**
 * Commands of one execution in order, plus the lists a called function received, as they are afterwards. As for
 * drawings, check `status` before treating the commands as complete; a failure keeps the commands recorded until then.
 * `returnValue` is the numeric result of a called function (booleans are 1 and 0). `listCommands` are the reads,
 * changes and counts on the first list it received, in order.
 */
final case class ProgramExecution(
    recorded: List[ModuleCommand],
    argumentLists: Vector[Vector[Double]],
    listCommands: List[ListCommand],
    returnValue: Option[Double],
    status: TurtleExecutionStatus) {
  def stdout: String = moduleCommands(BeModules.System).collect { case SystemCommand.PrintToOut(text) => text }.mkString
  def stderr: String = moduleCommands(BeModules.System).collect { case SystemCommand.PrintToErr(text) => text }.mkString
  def completed: Boolean = status == TurtleExecutionStatus.Completed

  /** The calls of `module`'s functions in program order, typed as that module's commands. */
  def moduleCommands[C](module: BeModule[C]): List[C] = recorded.flatMap(module.command)

  /** Grading callers must not silently accept a partial execution. */
  def completedModuleCommands[C](module: BeModule[C]): List[C] = {
    require(completed, s"Program execution did not complete: $status.")
    moduleCommands(module)
  }
}

/**
 * The shared interpreter for the executable subset of `BeExpression`: numbers (booleans are 1 and 0)
 * and text, lists, control flow, functions with parameters and return values, built-ins and turtle
 * commands. Calls inside an expression run first, innermost and left to
 * right (`and`/`or` skip their right operand once the left one decides); functions update module
 * variables, while their parameters and locals end with the call.
 */
object BeProgramInterpreter {

  def run(expression: BeExpression, entry: ProgramEntry = ProgramEntry.Startup,
      limits: TurtleExecutionLimits = TurtleExecutionLimits(), isCancelled: () => Boolean = () => false): ProgramExecution = {
    val initial = State.initial(expression)
    val run = Run(limits, isCancelled)
    val finished = guarded(initial) {
      entry match {
        case ProgramEntry.Startup => run.interpret(expression, initial)
        case ProgramEntry.Call(name, arguments) => run.callEntry(name, arguments, initial)
      }
    }
    val argumentLists = finished.arguments.map(ref => finished.lists(ref).map {
      case Value.Num(number) => number
      case _ => Double.NaN
    })
    ProgramExecution(finished.recorded.toList, argumentLists, finished.listCommands.toList,
      finished.returned.collect { case Value.Num(number) => number }, finished.status)
  }

  private val booleanOperators = Set("<", ">", "==", "<=", ">=", "!=", "and", "or", "not")

  /** Replaces operator and built-in calls whose inputs are all literals by their value, as the interpreter
    * computes it; other calls, e.g. to user functions, keep their folded arguments. `3 + 5` becomes `8`,
    * `add(3 + 5, 3)` becomes `add(8, 3)` and `2 < 3` becomes `True`.
    */
  def foldConstants(expression: BeExpression): BeExpression = expression match {
    case call: BeFunctionCall =>
      val folded = call.copy(parameterValueMap = call.parameterValueMap.map((parameter, value) => parameter -> foldConstants(value)))
      val computable = folded.isOperator || folded.funcDef.intrinsic.exists(intrinsic =>
        numericIntrinsics(intrinsic) || intrinsic == BeIntrinsic.ToText || intrinsic == BeIntrinsic.ToBoolean)
      val literalInputs = folded.arguments.nonEmpty && folded.arguments.forall {
        case BeUseValue(BeDataValueLiteral(_), _) => true
        case _ => false
      }
      if !computable || !literalInputs then folded
      else scala.util.Try(eval(folded, State.initial(folded))).toOption.map {
        case Value.Num(number) if folded.isOperator && booleanOperators(SnapControlFlow.operatorSymbol(folded)) =>
          BeUseValue(BeDataValueLiteral(if number != 0 then "True" else "False"), None)
        case Value.Num(number) if number.isNaN || number.isInfinite => folded
        case Value.Num(number) => BeUseValue(BeDataValueLiteral(text(Value.Num(number))), None)
        case value: Value.Text => literal(value)
        case _ => folded
      }.getOrElse(folded)
    case other => other
  }

  /** The values programs compute with: numbers (booleans are 1 and 0), text, lists and no value (`None`, `null`). A
    * list value refers to an entry of [[State.lists]], so variables and parameters that hold the same list see its
    * changes.
    */
  private enum Value {
    case Num(value: Double)
    case Text(value: String)
    case ListRef(index: Int)
    case Nothing
  }

  /** The most items all lists of one run may hold together. */
  private val maxListItems = 1_000_000

  private final case class State(
      env: Map[String, Value],
      defs: Map[String, BeDefineFunction],
      /** Calls of module functions in program order; the counts bound each kind separately. */
      recorded: Vector[ModuleCommand] = Vector.empty,
      turtleCount: Int = 0,
      steps: Int = 0,
      callDepth: Int = 0,
      status: TurtleExecutionStatus = TurtleExecutionStatus.Completed,
      /** Set by `return`: the rest of the function does not run, and its call produces this value. */
      returned: Option[Value] = None,
      /** Module variables: names assigned or declared outside every function call. */
      globals: Set[String] = Set.empty,
      /** The items of every list created so far, by [[Value.ListRef]]. */
      lists: Vector[Vector[Value]] = Vector.empty,
      /** The lists a called function received, by [[Value.ListRef]], and the operations on the first one. */
      arguments: Vector[Int] = Vector.empty,
      listCommands: Vector[ListCommand] = Vector.empty) {
    def running: Boolean = status == TurtleExecutionStatus.Completed && returned.isEmpty
    /** Binds `name`; at module level (outside calls) it becomes a module variable. */
    def bind(name: String, value: Value): State =
      copy(env = env.updated(name, value), globals = if callDepth == 0 then globals + name else globals)
  }

  private object State {
    def initial(expression: BeExpression): State = {
      val defs = TurtleCommandSites.nodes(expression).collect {
        case (_, definition: BeDefineFunction) => definitionKey(definition) -> definition
      }.toMap
      State(Map.empty, defs)
    }
  }

  /** A function's key: its name, or `Owner.name` for a static method, which a module function's name cannot clash with. */
  private def definitionKey(definition: BeDefineFunction): String =
    if definition.functionTypeInfo.funcType == BeDefineFunction.StaticMethod then
      staticKey(definition.functionTypeInfo.isMethodInClass.get.name, SnapExpressionSupport.pythonNameOf(definition))
    else SnapExpressionSupport.pythonNameOf(definition)

  /** Where a class keeps its static attribute or method `member`: `Owner.member`, which no program variable can name. */
  private def staticKey(owner: BeEntityName, member: String): String = s"${owner.universalInterpretation()}.$member"

  private def staticKey(owner: BeEntityName, member: BeDefineVariable): String = staticKey(owner, SnapControlFlow.variableName(member))

  private def guarded(state: State)(body: => State): State =
    try body catch {
      case NonFatal(error) => state.copy(status = TurtleExecutionStatus.Failed(Option(error.getMessage).getOrElse(error.getClass.getSimpleName)))
    }

  /** One execution: its limits and cancellation check are fixed while each step returns a new [[State]]. */
  private final class Run(limits: TurtleExecutionLimits, isCancelled: () => Boolean) {
    /** Calls the program's function `name` directly; module variables are initialized by startup code, which this does not run. */
    def callEntry(name: String, arguments: Seq[ProgramArgument], initial: State): State = {
      val wanted = BeEntityName.fromCodeString(name).universalInterpretation()
      val definition = initial.defs.values.find(_.functionTypeInfo.displayName.universalInterpretation() == wanted)
        .getOrElse(throw IllegalArgumentException(s"The program does not define $name."))
      if definition.inputs.size != arguments.size then
        throw IllegalArgumentException(s"$name expects ${definition.inputs.size} values, the test passes ${arguments.size}.")
      // Each list argument is a new list of the run, which the call can change.
      val (values, prepared) = arguments.foldLeft((Vector.empty[Value], initial)) {
        case ((done, state), ProgramArgument.Number(value)) => (done :+ Value.Num(value), state)
        case ((done, state), ProgramArgument.NumberList(items)) =>
          (done :+ Value.ListRef(state.lists.size), state.copy(lists = state.lists :+ items.toVector.map(item => Value.Num(item.toDouble)),
            arguments = state.arguments :+ state.lists.size))
      }
      val (returned, after) = invoke(definition, values.toList, prepared)
      after.copy(returned = Some(returned))
    }

    def interpret(expression: BeExpression, state: State): State =
      if !state.running then state
      else if isCancelled() then state.copy(status = TurtleExecutionStatus.Cancelled)
      else if state.steps >= limits.maxSteps then state.copy(status = TurtleExecutionStatus.LimitExceeded)
      else guarded(state)(interpretNode(expression, state.copy(steps = state.steps + 1)))

    private def interpretNode(expression: BeExpression, state: State): State =
      expression match {
        case BeStartProgram(Some(seq)) => interpret(seq, state)
        case BeStartProgram(None) => state
        case seq: BeSequence => seq.body.foldLeft(state)((current, child) => interpret(child, current))
        // A class's static attributes start with their initializers, in order, when startup reaches the class.
        case owner: BeDefineClass => owner.staticAttributes.foldLeft(state) { (current, attribute) =>
          val key = staticKey(owner.name, attribute)
          attribute.initValue.fold(current.bind(key, current.env.getOrElse(key, Value.Num(0.0)))) { value =>
            val (resolved, evaluated) = resolveCalls(value, current)
            evaluated.bind(key, eval(resolved, evaluated))
          }
        }
        case BeAssignMember(BeClassReference(owner), member, value) =>
          val (resolved, evaluated) = resolveCalls(value, state)
          evaluated.bind(staticKey(owner, member), eval(resolved, evaluated))
        case _: BeObjectExpression => unsupportedObjectExecution()
        case _: BeDefineFunction => state
        // A declared variable exists before it is assigned (Java fields and Python `x: float` start at 0); an initializer sets it.
        case variable: BeDefineVariable =>
          variable.initValue match {
            case Some(value) =>
              val (resolved, evaluated) = resolveCalls(value, state)
              evaluated.bind(SnapControlFlow.variableName(variable), eval(resolved, evaluated))
            case None =>
              val name = SnapControlFlow.variableName(variable)
              state.bind(name, state.env.getOrElse(name, Value.Num(0.0)))
          }
        case assign: BeAssignVariable =>
          val (value, evaluated) = resolveCalls(assign.value, state)
          evaluated.bind(SnapControlFlow.variableName(assign.target), eval(value, evaluated))
        case BeReturn(value) =>
          val (resolved, evaluated) = value.fold((Option.empty[BeExpression], state))(value =>
            resolveCalls(value, state) match { case (resolved, evaluated) => (Some(resolved), evaluated) })
          evaluated.copy(returned = Some(resolved.map(eval(_, evaluated)).getOrElse(Value.Num(0.0))))
        case repeat: BeRepeatNr =>
          // Like Python's range and Snap's repeat, a fractional count rounds down and a negative one repeats nothing.
          val (amount, evaluated) = resolveCalls(repeat.amount, state)
          repeatBody(repeat.body, math.max(0, math.floor(evalNumber(amount, evaluated)).toInt), evaluated)
        case loop: BeFor =>
          val (first, afterStart) = resolveCalls(loop.start, state)
          val (last, bounded) = resolveCalls(loop.end, afterStart)
          val start = evalNumber(first, bounded).round.toInt.toLong
          val end = evalNumber(last, bounded).round.toInt.toLong
          val step = loop.direction match {
            case BeFor.Direction.Up => 1L
            case BeFor.Direction.Down => -1L
            case BeFor.Direction.Either => if start <= end then 1L else -1L
          }
          forBody(loop, start, end, step, bounded)
        case loop: BeForEach =>
          // The items as they are before the first pass, as Java, Python and Snap read the list once.
          val (list, evaluated) = resolveCalls(loop.list, state)
          eval(list, evaluated) match {
            case Value.ListRef(index) => forEachBody(loop, evaluated.lists(index).toList, evaluated)
            case _ => throw IllegalArgumentException("Only a list has items to loop over.")
          }
        case branch: BeIfElse =>
          val (condition, evaluated) = resolveCalls(branch.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("True"), None)), state)
          interpret(if evalBool(condition, evaluated) then branch.thenBody else branch.elseBody, evaluated)
        case loop: BeWhile => whileBody(loop, 0, state)
        case call: BeFunctionCall => interpretCall(call, state)
        case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
        case _ => state
      }

    @tailrec private def repeatBody(body: BeExpression, remaining: Int, state: State): State =
      if remaining <= 0 || !state.running then state
      else repeatBody(body, remaining - 1, interpret(body, state))

    @tailrec private def forBody(loop: BeFor, index: Long, end: Long, step: Long, state: State): State =
      if !state.running || (if step > 0 then index > end else index < end) then state
      else {
        val bound = state.bind(SnapControlFlow.variableName(loop.variable), Value.Num(index.toDouble))
        forBody(loop, index + step, end, step, interpret(loop.body, bound))
      }

    @tailrec private def forEachBody(loop: BeForEach, items: List[Value], state: State): State = items match {
      case item :: rest if state.running =>
        forEachBody(loop, rest, interpret(loop.body, state.bind(SnapControlFlow.variableName(loop.variable), item)))
      case _ => state
    }

    @tailrec private def whileBody(loop: BeWhile, iterations: Int, state: State): State =
      if !state.running then state
      else {
        val (condition, evaluated) = resolveCalls(loop.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("False"), None)), state)
        if !evaluated.running || !evalBool(condition, evaluated) then evaluated
        else if iterations >= limits.maxLoopIterations then evaluated.copy(status = TurtleExecutionStatus.LimitExceeded)
        else whileBody(loop, iterations + 1, interpret(loop.body, evaluated))
      }

    private def interpretCall(unresolved: BeFunctionCall, before: State): State =
      if ListFunctionality.isListOperation(unresolved.funcDef) then listOperation(unresolved, before)._2
      else functionCall(unresolved, before)

    /** Runs a list construction or method: its receiver and arguments first, then the operation on the list store. */
    private def listOperation(call: BeFunctionCall, state: State): (Value, State) = {
      val (receiver, afterReceiver) = call.target.receiver.fold((Option.empty[BeExpression], state)) { value =>
        val (resolved, evaluated) = resolveCalls(value, state)
        (Some(resolved), evaluated)
      }
      val (resolved, evaluated) = resolveArguments(call, afterReceiver)
      val arguments = resolved.arguments.map(eval(_, evaluated))
      if !evaluated.running then (Value.Num(0.0), evaluated)
      else {
        def list: Int = receiver.map(eval(_, evaluated)) match {
          case Some(Value.ListRef(index)) => index
          case _ => throw IllegalArgumentException("Only a list has items.")
        }
        def items = evaluated.lists(list)
        def position(value: Value): Int = {
          val index = number(value)
          if index != math.rint(index) || index < 0 || index >= items.size then
            throw IndexOutOfBoundsException(s"The list has no item at position ${text(value)}; it holds ${items.size} items.")
          index.toInt
        }
        def created(values: Vector[Value]): (Value, State) =
          if evaluated.lists.map(_.size).sum + values.size > maxListItems then (Value.Num(0.0), evaluated.copy(status = TurtleExecutionStatus.LimitExceeded))
          else (Value.ListRef(evaluated.lists.size), evaluated.copy(lists = evaluated.lists :+ values))
        def changed(values: Vector[Value]): (Value, State) = (Value.Num(0.0), evaluated.copy(lists = evaluated.lists.updated(list, values)))
        val outcome = call.funcDef.intrinsic.get match {
          case BeIntrinsic.ListOf => created(arguments.toVector)
          case BeIntrinsic.ListFilled =>
            val length = number(arguments.head)
            if length != math.rint(length) || length < 0 then throw IllegalArgumentException(s"A list cannot have ${text(arguments.head)} items.")
            if length > maxListItems then (Value.Num(0.0), evaluated.copy(status = TurtleExecutionStatus.LimitExceeded))
            else created(Vector.fill(length.toInt)(arguments(1)))
          case BeIntrinsic.ListGet => (items(position(arguments.head)), evaluated)
          case BeIntrinsic.ListSet => changed(items.updated(position(arguments.head), arguments(1)))
          case BeIntrinsic.ListAppend =>
            if evaluated.lists.map(_.size).sum >= maxListItems then (Value.Num(0.0), evaluated.copy(status = TurtleExecutionStatus.LimitExceeded))
            else changed(items :+ arguments.head)
          case BeIntrinsic.ListLength => (Value.Num(items.size.toDouble), evaluated)
          case BeIntrinsic.ListContains => (truth(items.contains(arguments.head)), evaluated)
          case BeIntrinsic.ListIndexOf => (Value.Num(items.indexOf(arguments.head).toDouble), evaluated)
          case BeIntrinsic.ListRemoveAt => changed(items.patch(position(arguments.head), Nil, 1))
          case BeIntrinsic.ListInsert =>
            val index = number(arguments.head)
            if index != math.rint(index) || index < 0 || index > items.size then
              throw IndexOutOfBoundsException(s"The list cannot take an item at position ${text(arguments.head)}; it holds ${items.size} items.")
            if evaluated.lists.map(_.size).sum >= maxListItems then (Value.Num(0.0), evaluated.copy(status = TurtleExecutionStatus.LimitExceeded))
            else changed(items.patch(index.toInt, Seq(arguments(1)), 0))
          case other => throw IllegalArgumentException(s"$other is not a list operation")
        }
        observe(call.funcDef.intrinsic.get, receiver.map(eval(_, evaluated)), arguments, items, outcome)
      }
    }

    /** Records a read, change or count of the first list a called function received. */
    private def observe(intrinsic: BeIntrinsic, receiver: Option[Value], arguments: List[Value], before: => Vector[Value],
        outcome: (Value, State)): (Value, State) = (receiver, outcome) match {
      case (Some(Value.ListRef(ref)), (value, after)) if after.arguments.headOption.contains(ref) =>
        def whole(item: Value) = number(item).toInt
        val command = intrinsic match {
          case BeIntrinsic.ListGet => Some(ListCommand.Get(whole(arguments.head), whole(value)))
          case BeIntrinsic.ListSet => Some(ListCommand.Set(whole(arguments.head), whole(arguments(1))))
          case BeIntrinsic.ListLength => Some(ListCommand.Length(before.size))
          case _ => None
        }
        if command.nonEmpty && after.listCommands.size >= limits.maxDataCommands then (value, after.copy(status = TurtleExecutionStatus.LimitExceeded))
        else (value, after.copy(listCommands = after.listCommands ++ command))
      case _ => outcome
    }

    private def functionCall(unresolved: BeFunctionCall, before: State): State = {
      if isObjectOperation(unresolved) && !BeModules.System.owns(unresolved.funcDef) then
        unsupportedObjectExecution()
      else if unresolved.isOperator then before
      else {
        val (call, state) = resolveArguments(unresolved, before)
        if BeModules.System.owns(call.funcDef) then recordPrint(call, state)
        else userDefinition(call, state) match {
          case Some(definition) => invoke(definition, call.arguments.map(eval(_, state)), state)._2
          case None if TurtleCommand.isTurtleMethod(call.funcDef) => turtleCommand(call, state)
          case None => throw IllegalArgumentException(s"Unsupported function: ${call.funcDef.functionTypeInfo.displayName.universalInterpretation()}")
        }
      }
    }

    private def turtleCommand(call: BeFunctionCall, state: State): State = {
      val python = SnapExpressionSupport.pythonName(call)
      val name = SnapTurtleCatalog.turtleCommandByPythonName.getOrElse(python, python)
      val command = TurtleCommand.fromCall(BeEntityName.fromCodeString(name),
        call.arguments.flatMap(numericArg(_, state)), call.arguments.flatMap(stringArg))
      if !command.args.forall(_.isFinite) then state.copy(status = TurtleExecutionStatus.Failed("A drawing command needs finite numbers."))
      else if state.turtleCount >= limits.maxCommands then state.copy(status = TurtleExecutionStatus.LimitExceeded)
      else state.copy(recorded = state.recorded :+ ModuleCommand.Turtle(command), turtleCount = state.turtleCount + 1)
    }

    /** Runs one of the program's own functions on argument values; returns what it returned. */
    private def invoke(definition: BeDefineFunction, arguments: List[Value], state: State): (Value, State) =
      if state.callDepth >= limits.maxCallDepth then (Value.Num(0.0), state.copy(status = TurtleExecutionStatus.LimitExceeded))
      else {
        val bound = definition.inputs.zip(arguments).map((parameter, value) => SnapControlFlow.variableName(parameter) -> value).toMap
        val child = state.copy(env = state.env ++ bound, callDepth = state.callDepth + 1)
        val after = interpret(definition.body, child)
        // A function updates module variables; its parameters and own locals end with the call, so a recursive
        // call cannot change its caller's locals (such as loop counters).
        val updated = after.env.filter((name, _) => state.globals.contains(name) && !bound.contains(name))
        (after.returned.getOrElse(Value.Num(0.0)), after.copy(env = state.env ++ updated, callDepth = state.callDepth, returned = None))
      }

    /** Runs the calls inside an expression, innermost and left to right, and replaces each by its value; drawing and
      * data operations they perform happen before the expression's own statement. `and`/`or` stop once decided.
      */
    private def resolveCalls(expression: BeExpression, state: State): (BeExpression, State) =
      if state.status != TurtleExecutionStatus.Completed then (expression, state)
      else expression match {
        case call: BeFunctionCall if call.isOperator && call.arguments.size == 2 &&
            Set("and", "or")(SnapControlFlow.operatorSymbol(call)) =>
          val isAnd = SnapControlFlow.operatorSymbol(call) == "and"
          val (left, afterLeft) = resolveCalls(call.arguments.head, state)
          val leftTrue = evalBool(left, afterLeft)
          if leftTrue != isAnd then (literal(truth(leftTrue)), afterLeft)
          else {
            val (right, afterRight) = resolveCalls(call.arguments(1), afterLeft)
            (literal(truth(evalBool(right, afterRight))), afterRight)
          }
        case call: BeFunctionCall if ListFunctionality.isListOperation(call.funcDef) =>
          val (value, after) = listOperation(call, state)
          (literal(value), after)
        case call: BeFunctionCall if TextFunctionality.isTextOperation(call.funcDef) =>
          val (receiver, afterReceiver) = resolveCalls(call.target.receiver.get, state)
          val (resolved, evaluated) = resolveArguments(call, afterReceiver)
          val content = eval(receiver, evaluated)
          if call.funcDef.intrinsic.contains(BeIntrinsic.TextSplit) then {
            // The pieces become a new list, as Python's split makes one.
            val pieces = text(content).split(java.util.regex.Pattern.quote(text(eval(resolved.arguments.head, evaluated))), -1)
              .toVector.map(Value.Text(_))
            (literal(Value.ListRef(evaluated.lists.size)), evaluated.copy(lists = evaluated.lists :+ pieces))
          } else (literal(textOperation(call.funcDef.intrinsic.get, content, resolved.arguments.map(eval(_, evaluated)))), evaluated)
        case call: BeFunctionCall =>
          val (resolved, evaluated) = resolveArguments(call, state)
          userDefinition(resolved, evaluated) match {
            case Some(definition) =>
              val (value, after) = invoke(definition, resolved.arguments.map(eval(_, evaluated)), evaluated)
              (literal(value), after)
            case None => (resolved, evaluated)
          }
        case sequence: BeSequence =>
          val (body, evaluated) = resolveAll(sequence.body.toList, state)
          (sequence.copy(body = body), evaluated)
        case other => (other, state)
      }

    private def resolveArguments(call: BeFunctionCall, state: State): (BeFunctionCall, State) = {
      val parameters = call.funcDef.inputs.filter(call.parameterValueMap.contains)
      val (values, evaluated) = resolveAll(parameters.map(call.parameterValueMap), state)
      (call.copy(parameterValueMap = call.parameterValueMap ++ parameters.zip(values)), evaluated)
    }

    private def resolveAll(expressions: List[BeExpression], state: State): (List[BeExpression], State) =
      expressions.foldLeft((List.empty[BeExpression], state)) { case ((done, current), expression) =>
        val (resolved, next) = resolveCalls(expression, current)
        (done :+ resolved, next)
      }
  }

  /** Unfinished or unsupported source stops the run rather than being skipped. */
  private def cannotRun(placeholder: BeSourcePlaceholder): Nothing =
    throw IllegalArgumentException(s"This part of the program cannot run: ${placeholder.originalSource.trim.linesIterator.nextOption().getOrElse("")}")

  /** Records a print: its arguments' text, separated by spaces and ending the line. */
  private def recordPrint(call: BeFunctionCall, state: State): State = {
    val message = call.arguments.map(argument => display(eval(argument, state), state)).mkString(" ") + "\n"
    val command = if call.funcDef.intrinsic.contains(BeIntrinsic.PrintErr) then SystemCommand.PrintToErr(message)
      else SystemCommand.PrintToOut(message)
    state.copy(recorded = state.recorded :+ ModuleCommand.System(command))
  }

  private def userDefinition(call: BeFunctionCall, state: State): Option[BeDefineFunction] = call.target match {
    case BeCallTarget.StaticMethod(definition) => state.defs.get(definitionKey(definition))
    case _ if call.isOperator || !call.target.isInstanceOf[BeCallTarget.Function] || TurtleCommand.isTurtleMethod(call.funcDef) => None
    case _ => state.defs.get(SnapExpressionSupport.pythonName(call))
  }

  private val stringLiterals = Serializer.stringLiteralIO(parseEverything = true)

  private def literal(value: Value): BeExpression = value match
    case Value.Num(number) => BeUseValue(BeDataValueLiteral(number.toString), None)
    case Value.Text(text) => BeUseValue(BeDataValueLiteral(stringLiterals.serialize(text)), None)
    case Value.ListRef(index) => BeUseValue(BeDataValueLiteral(listMarker + index), None)
    case Value.Nothing => BeUseValue(it.evadid.vm.types.BeDataValueUnit(), None)

  /** How a computed list stands in its consumer's expression; no source literal starts with this. */
  private val listMarker = "\u0000list:"

  /** A value as `print` shows it; lists show their items like Python, text items quoted. */
  private def display(value: Value, state: State): String = value match
    case Value.ListRef(index) => state.lists(index).map {
      case Value.Text(item) => "'" + item + "'"
      case item => display(item, state)
    }.mkString("[", ", ", "]")
    case other => text(other)

  /** A method call on an object other than the turtle; the simulator runs only functions and turtle commands. */
  private def isObjectOperation(call: BeFunctionCall): Boolean =
    !call.target.isInstanceOf[BeCallTarget.Function] && !call.target.isInstanceOf[BeCallTarget.StaticMethod] &&
      !TurtleCommand.isTurtleMethod(call.funcDef) && !TextFunctionality.isTextOperation(call.funcDef)

  /** A text method on `text`; letters count from 0, and trimming removes whitespace as Java's `trim` and Python's `strip` do. */
  private def textOperation(intrinsic: BeIntrinsic, receiver: Value, arguments: List[Value]): Value = {
    val content = text(receiver)
    intrinsic match {
      case BeIntrinsic.TextLength => Value.Num(content.length.toDouble)
      case BeIntrinsic.TextLetter =>
        val index = number(arguments.head)
        if index != math.rint(index) || index < 0 || index >= content.length then
          throw IndexOutOfBoundsException(s"The text has no letter at position ${text(arguments.head)}; it has ${content.length} letters.")
        Value.Text(content(index.toInt).toString)
      case BeIntrinsic.TextUpperCase => Value.Text(content.toUpperCase)
      case BeIntrinsic.TextLowerCase => Value.Text(content.toLowerCase)
      case BeIntrinsic.TextTrim => Value.Text(content.strip)
      case BeIntrinsic.TextContains => truth(content.contains(text(arguments.head)))
      case other => throw IllegalArgumentException(s"$other is not a text operation")
    }
  }

  private def unsupportedObjectExecution(): Nothing =
    throw UnsupportedOperationException("The program simulator does not support object operations.")

  // Expressions (calls are already resolved to values)

  private def numericArg(expression: BeExpression, state: State): Option[Double] =
    expression match
      case BeMemberAccess(BeClassReference(_), _) => Some(evalNumber(expression, state))
      case _: BeObjectExpression => unsupportedObjectExecution()
      case call: BeFunctionCall if isObjectOperation(call) => unsupportedObjectExecution()
      case BeUseValue(BeDataValueLiteral(value), _) => numericLiteral(value)
      case BeUseValue(BeUseValueReference(_), _) => Some(evalNumber(expression, state))
      case call: BeFunctionCall if call.isOperator || call.funcDef.intrinsic.exists(numericIntrinsics) => Some(evalNumber(call, state))
      case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
      case _ => None

  private def stringArg(expression: BeExpression): Option[String] =
    expression match
      case BeUseValue(BeDataValueLiteral(value), _) if numericLiteral(value).isEmpty =>
        Some(if value.trim.startsWith("\"") then scala.util.Try(ujson.read(value).str)
          .getOrElse(stringLiterals.deserialize(value))
        else stringLiterals.deserialize(value))
      case _ => None

  private def numericLiteral(value: String): Option[Double] =
    if value.exists(ch => ch.isDigit || ch == '.' || ch == '-') then value.trim.toDoubleOption else None

  private def eval(expression: BeExpression, state: State): Value =
    expression match
      case BeMemberAccess(BeClassReference(owner), member) => state.env.getOrElse(staticKey(owner, member), Value.Num(0.0))
      case _: BeObjectExpression => unsupportedObjectExecution()
      case call: BeFunctionCall if isObjectOperation(call) => unsupportedObjectExecution()
      case BeUseValue(it.evadid.vm.types.BeDataValueUnit(), _) => Value.Nothing
      case BeUseValue(BeDataValueLiteral(value), _) if value.startsWith(listMarker) => Value.ListRef(value.stripPrefix(listMarker).toInt)
      case BeUseValue(BeDataValueLiteral(value), _) =>
        value.trim.toDoubleOption.map(Value.Num(_))
          .orElse(stringArg(expression).filterNot(_ => isTruthy(value) || value.trim.equalsIgnoreCase("false")).map(Value.Text(_)))
          .getOrElse(Value.Num(if isTruthy(value) then 1.0 else 0.0))
      case BeUseValue(BeUseValueReference(variable), _) => state.env.getOrElse(SnapControlFlow.variableName(variable), Value.Num(0.0))
      case seq: BeSequence => seq.body.lastOption.map(eval(_, state)).getOrElse(Value.Num(0.0))
      case call: BeFunctionCall if call.isOperator => evalOperator(call, state)
      case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
      case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToText) =>
        Value.Text(call.arguments.headOption.map(argument => display(eval(argument, state), state)).getOrElse(""))
      case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToBoolean) =>
        truth(call.arguments.headOption.exists(evalBool(_, state)))
      case call: BeFunctionCall if call.funcDef.intrinsic.exists(Set(BeIntrinsic.Random, BeIntrinsic.RandomInteger)) =>
        throw IllegalArgumentException("A random number cannot be computed in advance.")
      case call: BeFunctionCall if call.funcDef.intrinsic.exists(numericIntrinsics) =>
        val values = call.arguments.map(evalNumber(_, state))
        val value = values.headOption.getOrElse(0.0)
        Value.Num(call.funcDef.intrinsic.get match
          case BeIntrinsic.ToInteger => if value < 0 then math.ceil(value) else math.floor(value)
          case BeIntrinsic.Absolute => math.abs(value)
          case BeIntrinsic.Maximum => values.max
          case BeIntrinsic.Minimum => values.min
          case BeIntrinsic.SquareRoot => math.sqrt(value)
          case BeIntrinsic.RoundHalfUp => math.floor(value + 0.5)
          case BeIntrinsic.Pi => math.Pi
          case _ => value)
      case _ => Value.Num(0.0)

  /** Text that spells a number counts as that number, as in Snap; other text cannot be computed with. */
  private def number(value: Value): Double = value match
    case Value.Num(number) => number
    case Value.Text(text) => text.trim.toDoubleOption.getOrElse(throw IllegalArgumentException(s"The text \"$text\" is not a number."))
    case Value.ListRef(_) => throw IllegalArgumentException("A list is not a number.")
    case Value.Nothing => throw IllegalArgumentException("None is not a number.")

  private def text(value: Value): String = value match
    case Value.Text(text) => text
    case Value.Num(number) => if number == math.rint(number) && !number.isInfinite then number.toLong.toString else number.toString
    case Value.ListRef(_) => "list"
    case Value.Nothing => "None"

  private def evalNumber(expression: BeExpression, state: State): Double = number(eval(expression, state))

  /** Built-ins whose numeric result the interpreter computes; `int` truncates towards zero. */
  private val numericIntrinsics: Set[BeIntrinsic] =
    Set(BeIntrinsic.ToInteger, BeIntrinsic.ToNumber, BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum, BeIntrinsic.SquareRoot,
      BeIntrinsic.RoundHalfUp, BeIntrinsic.Pi)

  private def evalOperator(call: BeFunctionCall, state: State): Value = {
    val op = SnapControlFlow.operatorSymbol(call)
    val values = call.arguments.map(eval(_, state))
    def isText = values.exists(_.isInstanceOf[Value.Text])
    op match
      // Identity: `None` is only itself, a list only the same list; numbers and texts by value.
      case "is" => truth(values.size >= 2 && values.head == values(1))
      case "is not" => truth(values.size >= 2 && values.head != values(1))
      case "==" | "!=" if values.contains(Value.Nothing) => truth((values.size >= 2 && values.head == values(1)) == (op == "=="))
      case "+" if isText => Value.Text(values.map(display(_, state)).mkString)
      case "==" if isText => truth(chained(values)(_ == _))
      case "!=" if isText => truth(values.size >= 2 && values.head != values(1))
      case "and" => truth(values.forall(truthy))
      case "or" => truth(values.exists(truthy))
      case "not" => truth(!values.headOption.exists(truthy))
      case _ => Value.Num(arithmetic(op, values.map(number)))
  }

  /** Booleans are the numbers 1 and 0. */
  private def indicator(condition: Boolean): Double = if condition then 1.0 else 0.0

  private def truth(condition: Boolean): Value = Value.Num(indicator(condition))

  private def truthy(value: Value): Boolean = value match
    case Value.Num(number) => number != 0
    case Value.Text(text) => text.nonEmpty
    case Value.ListRef(_) => true
    case Value.Nothing => false

  private def arithmetic(op: String, args: List[Double]): Double =
    op match
      case "+" => args.sum
      case "-" if args.size == 1 => -args.head
      case "-" => args.headOption.getOrElse(0.0) - args.drop(1).sum
      case "*" => args.product
      case "/" =>
        val denom = args.drop(1).headOption.getOrElse(1.0)
        if denom == 0 then throw ArithmeticException("Division by zero.") else args.headOption.getOrElse(0.0) / denom
      case "quotient" => args.head / args(1)
      case "fmod" =>
        if args(1) == 0 then throw ArithmeticException("Remainder by zero.") else args.head % args(1)
      case "%" =>
        val dividend = args.headOption.getOrElse(0.0)
        val divisor = args.drop(1).headOption.getOrElse(1.0)
        if divisor == 0 then throw ArithmeticException("Remainder by zero.")
        val rest = dividend % divisor
        if rest == 0.0 then math.copySign(0.0, divisor)
        else if (rest < 0) == (divisor < 0) then rest else rest + divisor
      case "//" =>
        val divisor = args.drop(1).headOption.getOrElse(1.0)
        if divisor == 0 then throw ArithmeticException("Division by zero.")
        val dividend = args.headOption.getOrElse(0.0)
        val rest = dividend % divisor
        val quotient = (dividend - rest) / divisor - (if rest != 0 && (rest < 0) != (divisor < 0) then 1 else 0)
        val floor = math.floor(quotient)
        if quotient == 0 then math.copySign(0.0, dividend / divisor) else if quotient - floor > 0.5 then floor + 1 else floor
      case "**" => math.pow(args.headOption.getOrElse(0.0), args.drop(1).headOption.getOrElse(1.0))
      case "<" => indicator(chained(args)(_ < _))
      case ">" => indicator(chained(args)(_ > _))
      case "==" => indicator(chained(args)(_ == _))
      case "<=" => indicator(chained(args)(_ <= _))
      case ">=" => indicator(chained(args)(_ >= _))
      case "!=" => indicator(args.size >= 2 && args.head != args(1))
      case _ => 0.0

  /** Whether `op` holds for every adjacent pair, as in `a < b < c`. */
  private def chained[A](args: List[A])(op: (A, A) => Boolean): Boolean =
    args.sliding(2).forall(pair => pair.size < 2 || op(pair.head, pair(1)))

  private def evalBool(expression: BeExpression, state: State): Boolean = truthy(eval(expression, state))

  private def isTruthy(value: String): Boolean = {
    val trimmed = value.trim
    trimmed.equalsIgnoreCase("true") || trimmed == "1"
  }
}
