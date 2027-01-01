package it.evadid.vm.execution

import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable, BeFunctionKind, BeFunctionSignature,
  BeIntrinsic, BeReference
}
import it.evadid.vm.conversion.intrinsics.{SharedOperations, TextIntrinsics}
import it.evadid.vm.execution.behaviour.{Behaviour, CollectionOperands, CollectionResult, Operands, RandomNumbers, RuntimeValue, StoredCollection, WorldOperands, WorldStep}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeFunctionCall, BeMemberAccess, BeObjectExpression, BeUseValue}
import it.evadid.vm.conversion.snapcode.SnapControlFlow
import it.evadid.vm.modules.{BeModule, BeModules, ModuleCommand, RobotFunctionality, SystemCommand}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.turtle.TurtleCommandSites
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, NumericLiteral, StringLiteral}
import it.evadid.vm.types.BeDataType.{AnyType, DictType, ListType, SetType}

import scala.annotation.tailrec
import scala.util.control.NonFatal
import scala.util.Try
import upickle.implicits.key

/**
  * Commands of one execution in order, plus the lists a called function received, as they are afterwards. As for
  * drawings, check `status` before treating the commands as complete; a failure keeps the commands recorded until then.
  * `returnValue` is the numeric result of a called function (booleans are 1 and 0). `listCommands` are the reads,
  * changes and counts on the first list it received, in order. `origins` are the calls of the run expression that
  * issued the recorded commands, one per command of `recorded`: the nodes themselves, to be told apart by identity
  * (e.g. with [[it.evadid.vm.conversion.layer.SourceIdentity]]); a call in a loop or function issues several.
  */
final case class ProgramExecution(
    recorded: List[ModuleCommand],
    argumentLists: Vector[Vector[Double]],
    listCommands: List[ListCommand],
    returnValue: Option[Double],
    status: ExecutionOutcome,
    executedCalls: Map[BeReference.OfFunction, Int] = Map.empty,
    origins: List[BeExpression] = Nil) {
  def stdout: String = moduleCommands(BeModules.System).collect { case SystemCommand.PrintToOut(text) => text }.mkString

  def stderr: String = moduleCommands(BeModules.System).collect { case SystemCommand.PrintToErr(text) => text }.mkString

  def completed: Boolean = status == ExecutionOutcome.Completed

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
  /** How the reason of a run stopped at unfinished or unsupported source starts, before that source's first line. */
  val stoppedAt = "This part of the program cannot run: "

  /** Runs `expression` from `entry`, prepared for it ([[RunnableProgram.expression]]): a startup run executes it as it
    * is, the main method it starts at already part of it; a call runs its definitions, which are all it holds, first.
    */
  def run(expression: BeExpression, entry: ProgramEntry = ProgramEntry.start,
      limits: ExecutionLimits = ExecutionLimits(), isCancelled: () => Boolean = () => false,
      inputs: ModuleInputs = ModuleInputs.none, randomSeed: Option[Int] = None): ProgramExecution = {
    val initial = State.initial(expression).copy(robot = inputs.world(RobotFunctionality.moduleName), random = RandomNumbers.seeded(randomSeed))
    val run = Run(limits, isCancelled, inputs)
    val finished = guarded(initial) {
      entry match {
        case _: ProgramEntry.Startup => run.interpret(expression, initial)
        case ProgramEntry.Call(function, arguments) => run.callEntry(function, arguments, expression, run.define(expression, initial))
      }
    }
    val argumentLists = finished.arguments.map(ref => finished.collections(ref) match {
      case StoredCollection.ListItems(items) => items.map {
        case RuntimeValue.Num(number) => number
        case _ => Double.NaN
      }
      case _ => Vector.empty
    })
    ProgramExecution(finished.recorded.toList, argumentLists, finished.listCommands.toList,
      finished.returned.collect { case RuntimeValue.Num(number) => number }, finished.status, finished.executedCalls, finished.origins.toList)
  }

  /** Replaces calls of operations that compute ([[Behaviour.Computed]]) whose inputs are all literals by their value, as
    * the interpreter computes it; other calls, e.g. to user functions, keep their folded arguments. `3 + 5` becomes `8`,
    * `add(3 + 5, 3)` becomes `add(8, 3)` and `2 < 3` becomes `True`.
    */
  def foldConstants(expression: BeExpression): BeExpression = expression match {
    case call: BeFunctionCall =>
      val folded = call.copy(parameterValueMap = call.parameterValueMap.map((parameter, value) => parameter -> foldConstants(value)))
      val computable = SharedOperations.of(folded).map(_.behaviour).exists {
        case _: Behaviour.Computed | _: Behaviour.ShortCircuit => true
        case _ => false
      }
      val literalInputs = folded.arguments.nonEmpty && folded.arguments.forall {
        case BeUseValue(BeDataValueLiteral(_), _) => true
        case _ => false
      }
      if !computable || !literalInputs then folded
      else Try(eval(folded, State.initial(folded))).toOption.map {
        case RuntimeValue.Num(number) if folded.signature.output.exists(_.variableType == BeDataType.Boolean) =>
          BeUseValue(BeDataValueLiteral(if number != 0 then "True" else "False"), None)
        case RuntimeValue.Num(number) if number.isNaN || number.isInfinite => folded
        case value: RuntimeValue.Num => BeUseValue(BeDataValueLiteral(value.text), None)
        case value: RuntimeValue.Text => literal(value)
        case _ => folded
      }.getOrElse(folded)
    case other => other
  }

  private final case class State(
      env: Map[String, RuntimeValue],
      defs: Map[BeReference, BeDefineFunction],

      /** Module variables a call's run could not compute, with the reason ([[Run.define]]). */
      uncomputed: Map[String, String] = Map.empty,

      /** Calls of module functions in program order, and how many of each module, by its command's ordinal. */
      recorded: Vector[ModuleCommand] = Vector.empty,
      recordedOfModule: Map[Int, Int] = Map.empty,

      /** How many lines of the input the program has read. */
      linesRead: Int = 0,
      steps: Int = 0,
      callDepth: Int = 0,
      status: ExecutionOutcome = ExecutionOutcome.Completed,

      /** Set by `return`: the rest of the function does not run, and its call produces this value. */
      returned: Option[RuntimeValue] = None,

      /** Module variables: names assigned or declared outside every function call. */
      globals: Set[String] = Set.empty,

      /** The content of every collection created so far, by [[RuntimeValue.Ref]]. */
      collections: Vector[StoredCollection] = Vector.empty,

      /** The lists a called function received, by [[RuntimeValue.Ref]], and the operations on the first one. */
      arguments: Vector[Int] = Vector.empty,
      listCommands: Vector[ListCommand] = Vector.empty,
      executedCalls: Map[BeReference.OfFunction, Int] = Map.empty,

      /** The call of the run expression that issued each command of [[recorded]], in order. */
      origins: Vector[BeExpression] = Vector.empty,

      /** The robot's world after the robot commands recorded so far, if the run was given one. */
      robot: Option[RobotWorld] = None,

      /** The random numbers the rest of the run draws. */
      random: RandomNumbers = RandomNumbers.seeded(None)) {
    def observeCall(function: BeFunctionSignature): State = {
      val reference = function.reference
      if !running then this else copy(executedCalls = executedCalls.updated(reference, executedCalls.getOrElse(reference, 0) + 1))
    }

    def running: Boolean = status == ExecutionOutcome.Completed && returned.isEmpty

    /** The value of `name`, zero for a variable without one; reading an [[uncomputed]] one fails. */
    def read(name: String): RuntimeValue =
      env.getOrElse(name, uncomputed.get(name).fold(zero)(reason => throw IllegalArgumentException(reason)))

    /** Binds `name`; at module level (outside calls) it becomes a module variable. */
    def bind(name: String, value: RuntimeValue): State =
      copy(env = env.updated(name, value), globals = if callDepth == 0 then globals + name else globals)
  }

  private object State {
    def initial(expression: BeExpression): State = {
      State(Map.empty, TurtleCommandSites.nodes(expression).collect {
        case (_, definition: BeDefineFunction) => definition.signature.reference -> definition
      }.toMap)
    }
  }

  /** Where a class keeps its static `attribute`: `Owner.attribute`, which no program variable can name. */
  private def staticKey(attribute: BeAttributeSignature): String =
    s"${attribute.owner.name.universalInterpretation()}.${attribute.name.universalInterpretation()}"

  private def guarded(state: State)(body: => State): State =
    try body catch {
      case NonFatal(error) => state.copy(status = ExecutionOutcome.Failed(Option(error.getMessage).getOrElse(error.getClass.getSimpleName)))
    }

  /** One execution: its limits and cancellation check are fixed while each step returns a new [[State]]. */
  private final class Run(limits: ExecutionLimits, isCancelled: () => Boolean, inputs: ModuleInputs) {
    /** `state` after the program's definitions. A variable whose value the interpreter cannot compute fails where a run
      * reads it ([[State.uncomputed]]); any other definition it cannot read defines nothing here.
      */
    def define(expression: BeExpression, state: State): State = expression match {
      case BeStartProgram(Some(definitions)) => definitions.body.foldLeft(state) {
        case (current, owner: BeDefineClass) => owner.staticAttributes.foldLeft(current)((current, attribute) =>
          computed(Some(staticKey(attribute.signature)), current)(initialized(attribute, _)))
        case (current, variable: BeDefineVariable) => computed(Some(SnapControlFlow.variableName(variable)), current)(interpret(variable, _))
        case (current, assign: BeAssignVariable) => computed(Some(SnapControlFlow.variableName(assign.target)), current)(interpret(assign, _))
        case (current, definition) => computed(None, current)(interpret(definition, _))
      }
      case other => interpret(other, state)
    }

    /** `state` after `definition`, or where it fails as before it, without a value of its `variable`. */
    private def computed(variable: Option[String], state: State)(definition: State => State): State = {
      val defined = guarded(state)(definition(state))
      defined.status match {
        case ExecutionOutcome.Failed(reason) => variable.fold(state)(name => state.copy(env = state.env - name, uncomputed = state.uncomputed.updated(name, reason)))
        case _ => defined
      }
    }

    /** `state` with the static `attribute` at its initializer's value, if it has one. */
    private def initialized(attribute: BeDefineAttribute, state: State): State = {
      val key = staticKey(attribute.signature)
      attribute.initValue.fold(state.bind(key, state.env.getOrElse(key, zero))) { value =>
        val (resolved, evaluated) = resolveCalls(value, state)
        evaluated.bind(key, eval(resolved, evaluated))
      }
    }

    /** Calls `program`'s function `function` in `initial`, the state its definitions leave, if they did not end the run. */
    def callEntry(function: FunctionReference, arguments: Seq[ProgramValue], program: BeExpression, initial: State): State =
      if !initial.running then initial else call(function, arguments, program, initial)

    private def call(function: FunctionReference, arguments: Seq[ProgramValue], program: BeExpression, initial: State): State = {
      val name = function.name
      val definition = function.definitionIn(program, arguments.size)
        .getOrElse(throw IllegalArgumentException(s"The program does not define $name."))
      if definition.signature.inputs.size != arguments.size then
        throw IllegalArgumentException(s"$name expects ${definition.signature.inputs.size} values, the test passes ${arguments.size}.")
      // Each list argument is a new list of the run, which the call can change.
      val (values, prepared) = arguments.foldLeft((Vector.empty[RuntimeValue], initial)) {
        case ((done, state), ProgramValue.Number(value)) => (done :+ RuntimeValue.Num(value), state)
        case ((done, state), ProgramValue.Integer(value)) => (done :+ RuntimeValue.Num(value.toDouble), state)
        case ((done, state), ProgramValue.Bool(value)) => (done :+ RuntimeValue.Num(if value then 1 else 0), state)
        case ((done, state), ProgramValue.NumberList(items)) =>
          (done :+ RuntimeValue.Ref(state.collections.size), state.copy(
            collections = state.collections :+ StoredCollection.ListItems(items.toVector.map(item => RuntimeValue.Num(item.toDouble))),
            arguments = state.arguments :+ state.collections.size))
      }
      val (returned, after) = invoke(definition, values.toList, prepared.observeCall(definition.signature))
      after.copy(returned = Some(returned))
    }

    def interpret(expression: BeExpression, state: State): State =
      if !state.running then state
      else if isCancelled() then state.copy(status = ExecutionOutcome.Cancelled)
      else if state.steps >= limits.maxSteps then state.copy(status = ExecutionOutcome.LimitExceeded)
      else guarded(state)(interpretNode(expression, state.copy(steps = state.steps + 1)))

    private def interpretNode(expression: BeExpression, state: State): State =
      expression match {
        case BeStartProgram(Some(seq)) => interpret(seq, state)
        case BeStartProgram(None) => state
        case seq: BeSequence => seq.body.foldLeft(state)((current, child) => interpret(child, current))
        // A class's static attributes start with their initializers, in order, when startup reaches the class.
        case owner: BeDefineClass => owner.staticAttributes.foldLeft(state)((current, attribute) => initialized(attribute, current))
        case BeAssignMember(_: BeClassReference, attribute, value) =>
          val (resolved, evaluated) = resolveCalls(value, state)
          evaluated.bind(staticKey(attribute), eval(resolved, evaluated))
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
              state.bind(name, state.env.getOrElse(name, zero))
          }
        case assign: BeAssignVariable =>
          val (value, evaluated) = resolveCalls(assign.value, state)
          evaluated.bind(SnapControlFlow.variableName(assign.target), eval(value, evaluated))
        case BeReturn(value) =>
          val (resolved, evaluated) = value.fold((Option.empty[BeExpression], state))(value =>
            resolveCalls(value, state) match {
              case (resolved, evaluated) => (Some(resolved), evaluated)
            })
          evaluated.copy(returned = Some(resolved.map(eval(_, evaluated)).getOrElse(zero)))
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
          val (collection, evaluated) = resolveCalls(loop.collection, state)
          eval(collection, evaluated) match {
            case RuntimeValue.Ref(reference) => forEachBody(loop, reference, evaluated.collections(reference).size, 0, evaluated)
            case _ => throw IllegalArgumentException("Only a list, set or dictionary can be iterated.")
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
        val bound = state.bind(SnapControlFlow.variableName(loop.variable), RuntimeValue.Num(index.toDouble))
        forBody(loop, index + step, end, step, interpret(loop.body, bound))
      }

    /** Each item of the collection at `reference` by position: a list's or set's items, a dictionary's keys. Java and
      * Python (for sets and dictionaries) fail when the collection changes its size while a loop iterates it; so does this.
      */
    @tailrec private def forEachBody(loop: BeForEach, reference: Int, size: Int, position: Int, state: State): State =
      if !state.running then state
      else {
        val stored = state.collections(reference)
        // The run stops here, keeping what the passes before recorded.
        if stored.size != size then state.copy(status = ExecutionOutcome.Failed("The collection changed its size while a loop iterated it."))
        else if position >= size then state
        else {
          val item = stored.at(position)
          forEachBody(loop, reference, size, position + 1, interpret(loop.body, state.bind(SnapControlFlow.variableName(loop.variable), item)))
        }
      }

    @tailrec private def whileBody(loop: BeWhile, iterations: Int, state: State): State =
      if !state.running then state
      else {
        val (condition, evaluated) = resolveCalls(loop.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("False"), None)), state)
        if !evaluated.running || !evalBool(condition, evaluated) then evaluated
        else if iterations >= limits.maxLoopIterations then evaluated.copy(status = ExecutionOutcome.LimitExceeded)
        else whileBody(loop, iterations + 1, interpret(loop.body, evaluated))
      }

    private def interpretCall(call: BeFunctionCall, before: State): State = behaviour(call) match {
      case Some(Behaviour.OnCollections(result)) => collectionOperation(call, result, before)._2
      case Some(Behaviour.InWorld(step)) => worldOperation(call, step, before)._2
      // The value is not used, but computing it may stop the run.
      case Some(_) =>
        val (resolved, evaluated) = resolveCalls(call, before)
        if evaluated.running then eval(resolved, evaluated)
        evaluated
      case None if isObjectOperation(call) => unsupportedObjectExecution()
      case None =>
        val (resolved, evaluated) = resolveArguments(call, before)
        val state = evaluated.observeCall(resolved.signature)
        userDefinition(resolved, state) match {
          case Some(definition) => invoke(definition, resolved.arguments.map(eval(_, state)), state)._2
          case None => throw IllegalArgumentException(s"Unsupported function: ${resolved.signature.universalName}")
        }
    }

    /** Runs a collection's construction or method: its receiver and arguments first, then the operation on the store. */
    private def collectionOperation(call: BeFunctionCall, result: CollectionOperands => CollectionResult, state: State): (RuntimeValue, State) = {
      val (receiver, afterReceiver) = call.receiver.fold((Option.empty[BeExpression], state)) { value =>
        val (resolved, evaluated) = resolveCalls(value, state)
        (Some(resolved), evaluated)
      }
      val (resolved, argumentsEvaluated) = resolveArguments(call, afterReceiver)
      val evaluated = argumentsEvaluated.observeCall(call.signature)
      if !evaluated.running then (zero, evaluated)
      else {
        val called = receiver.map(eval(_, evaluated))
        val arguments = operands(resolved, evaluated)

        def room = RuntimeValue.maxItems - evaluated.collections.map(_.size).sum

        def limited = (zero, evaluated.copy(status = ExecutionOutcome.LimitExceeded))

        def created(contents: Vector[StoredCollection]) =
          if contents.map(_.size.toLong).sum > room then limited
          else (RuntimeValue.Ref(evaluated.collections.size + contents.size - 1), evaluated.copy(collections = evaluated.collections ++ contents))

        val outcome = result(CollectionOperands(called, arguments, evaluated.collections, () => room)) match {
          case CollectionResult.Answers(value) => (value, evaluated)
          case CollectionResult.Creates(content) => created(Vector(content))
          case CollectionResult.CreatesRows(rows) =>
            val first = evaluated.collections.size
            created(rows :+ StoredCollection.ListItems(rows.indices.map(row => RuntimeValue.Ref(first + row)).toVector))
          case CollectionResult.TooLarge => limited
          case CollectionResult.Changes(content, answers) => called match {
            case Some(RuntimeValue.Ref(reference)) =>
              val growth = content.size - evaluated.collections(reference).size
              if growth > 0 && growth > room then limited
              else (answers, evaluated.copy(collections = evaluated.collections.updated(reference, content)))
            case _ => throw IllegalArgumentException("Only a list, set or dictionary can change.")
          }
        }
        observe(call.signature.intrinsic, called, arguments, evaluated, outcome)
      }
    }

    /** Records a read, change or count of the first list a called function received, which stood as in `before`. */
    private def observe(intrinsic: Option[BeIntrinsic], receiver: Option[RuntimeValue], arguments: Operands, before: State,
        outcome: (RuntimeValue, State)): (RuntimeValue, State) = (receiver, outcome) match {
      case (Some(RuntimeValue.Ref(ref)), (value, after)) if after.arguments.headOption.contains(ref) =>
        val size = before.collections(ref).size

        def position = Operands.fromEnd(arguments.number(0), size).toInt

        val command = intrinsic.collect {
          case BeIntrinsic.ListGet => ListCommand.Get(position, value.number.toInt)
          case BeIntrinsic.ListSet => ListCommand.Set(position, arguments.number(1).toInt)
          case BeIntrinsic.ListLength => ListCommand.Length(size)
        }
        if command.nonEmpty && after.listCommands.size >= limits.maxDataCommands then (value, after.copy(status = ExecutionOutcome.LimitExceeded))
        else (value, after.copy(listCommands = after.listCommands ++ command))
      case _ => outcome
    }

    /** Runs an operation on the world outside the program: its arguments first, then its step; the command it issues is
      * recorded with `call`, as the program holds it, before a failure stops the run.
      */
    private def worldOperation(call: BeFunctionCall, step: WorldOperands => WorldStep, before: State): (RuntimeValue, State) = {
      val (resolved, argumentsEvaluated) = resolveArguments(call, before)
      val state = argumentsEvaluated.observeCall(call.signature)
      if !state.running then (RuntimeValue.Nothing, state)
      else {
        val done = step(WorldOperands(operands(resolved, state), state.recorded, inputs, state.linesRead, state.robot))
        val after = done.command.fold(state)(record(_, call, state)).copy(linesRead = state.linesRead + done.linesRead, robot = done.robot.orElse(state.robot))
        (done.answers, done.failure.filter(_ => after.running).fold(after)(reason => after.copy(status = ExecutionOutcome.Failed(reason))))
      }
    }

    /** `state` with `command` recorded with `origin`, the call as the program holds it; a run that has recorded as many
      * commands of its module as its limits allow stops instead. The console takes any number.
      */
    private def record(command: ModuleCommand, origin: BeFunctionCall, state: State): State = {
      val earlier = state.recordedOfModule.getOrElse(command.ordinal, 0)
      if !command.isInstanceOf[ModuleCommand.System] && earlier >= limits.maxCommands then state.copy(status = ExecutionOutcome.LimitExceeded)
      else state.copy(recorded = state.recorded :+ command, recordedOfModule = state.recordedOfModule.updated(command.ordinal, earlier + 1),
        origins = state.origins :+ origin)
    }

    /** Runs one of the program's own functions on argument values; returns what it returned. */
    private def invoke(definition: BeDefineFunction, arguments: List[RuntimeValue], state: State): (RuntimeValue, State) =
      if state.callDepth >= limits.maxCallDepth then (zero, state.copy(status = ExecutionOutcome.LimitExceeded))
      else {
        val bound = definition.signature.inputs.zip(arguments).map((parameter, value) => SnapControlFlow.variableName(parameter) -> value).toMap
        val child = state.copy(env = state.env ++ bound, callDepth = state.callDepth + 1)
        val after = interpret(definition.body, child)
        // A function updates module variables; its parameters and own locals end with the call, so a recursive
        // call cannot change its caller's locals (such as loop counters).
        val updated = after.env.filter((name, _) => state.globals.contains(name) && !bound.contains(name))
        (after.returned.getOrElse(zero), after.copy(env = state.env ++ updated, callDepth = state.callDepth, returned = None))
      }

    /** Runs the calls inside an expression, innermost and left to right, and replaces each by its value; drawing and
      * data operations they perform happen before the expression's own statement. `and`/`or` stop once decided.
      */
    private def resolveCalls(expression: BeExpression, state: State): (BeExpression, State) =
      if state.status != ExecutionOutcome.Completed then (expression, state)
      else expression match {
        case call: BeFunctionCall if call.arguments.size == 2 && decidedBy(call).nonEmpty =>
          val decisive = decidedBy(call)
          val (left, afterLeft) = resolveCalls(call.arguments.head, state.observeCall(call.signature))
          val leftTrue = evalBool(left, afterLeft)
          if decisive.contains(leftTrue) then (literal(RuntimeValue.truth(leftTrue), BeDataType.Boolean), afterLeft)
          else {
            val (right, afterRight) = resolveCalls(call.arguments(1), afterLeft)
            (literal(RuntimeValue.truth(evalBool(right, afterRight)), BeDataType.Boolean), afterRight)
          }
        // The text of a part up to its end is computed once, though the end names it again.
        case call: BeFunctionCall if TextIntrinsics.isToEnd(call) =>
          val (resolved, evaluated) = resolveAll(call.arguments.take(2).toList, state.observeCall(call.signature))
          (TextIntrinsics.toEnd(resolved.head, resolved(1)), evaluated)
        case call: BeFunctionCall =>
          def answered(result: (RuntimeValue, State)) = (literal(result._1, call.staticInformationExpression.staticType), result._2)

          behaviour(call) match {
            case Some(Behaviour.OnCollections(result)) => answered(collectionOperation(call, result, state))
            case Some(Behaviour.InWorld(step)) => answered(worldOperation(call, step, state))
            case Some(Behaviour.Drawn(result)) =>
              val (resolved, argumentsEvaluated) = resolveArguments(call, state)
              val evaluated = argumentsEvaluated.observeCall(call.signature)
              val (drawn, remaining) = evaluated.random.next
              answered((result(operands(resolved, evaluated), drawn), evaluated.copy(random = remaining)))
            case _ =>
              val (resolved, argumentsEvaluated) = resolveArguments(call, state)
              val evaluated = argumentsEvaluated.observeCall(call.signature)
              userDefinition(resolved, evaluated) match {
                case Some(definition) => answered(invoke(definition, resolved.arguments.map(eval(_, evaluated)), evaluated))
                case None => (resolved, evaluated)
              }
          }
        case sequence: BeSequence =>
          val (body, evaluated) = resolveAll(sequence.body.toList, state)
          (sequence.copy(body = body), evaluated)
        case other => (other, state)
      }

    private def resolveArguments(call: BeFunctionCall, state: State): (BeFunctionCall, State) = {
      val parameters = call.signature.inputs.filter(call.parameterValueMap.contains)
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
    throw IllegalArgumentException(s"$stoppedAt${placeholder.originalSource.trim.linesIterator.nextOption().getOrElse("")}")

  private def behaviour(call: BeFunctionCall): Option[Behaviour] = SharedOperations.of(call).map(_.behaviour)

  /** The truth of its first operand that decides `call`, if it is an `and` or `or`. */
  private def decidedBy(call: BeFunctionCall): Option[Boolean] = call.operatorSymbol.flatMap(_ => behaviour(call)).collect {
    case Behaviour.ShortCircuit(decidedBy) => decidedBy
  }

  /** What a variable holds before its first value and a call without a result answers. */
  private val zero: RuntimeValue = RuntimeValue.Num(0.0)

  /** The program's own function `call` calls; objects' methods and constructors do not run here. */
  private def userDefinition(call: BeFunctionCall, state: State): Option[BeDefineFunction] = call.signature.kind match {
    case BeFunctionKind.Function(_) | BeFunctionKind.StaticMethod(_, _) => state.defs.get(call.signature.reference)
    case _ => None
  }

  /** `value` standing in an expression for what computed it; a number keeps whether it is floating-point or boolean. */
  private def literal(value: RuntimeValue, dataType: BeDataType = BeDataType.AnyType): BeExpression = value match
    case RuntimeValue.Nothing => BeUseValue(BeDataValueUnit(), None)
    case RuntimeValue.Num(number) if dataType == BeDataType.Boolean => BeUseValue(BeDataValueLiteral(if number != 0 then "true" else "false"), None)
    case RuntimeValue.Num(number) if dataType == BeDataType.Numeric && number.isFinite =>
      BeUseValue(BeDataValueLiteral(NumericLiteral.decimalText(number)), None)
    case RuntimeValue.Num(number) if number == math.rint(number) && number.abs <= Int.MaxValue => BeUseValue(BeDataValueLiteral(value.text), None)
    case RuntimeValue.Num(number) => BeUseValue(BeDataValueLiteral(number.toString), None)
    case RuntimeValue.Text(text) => BeUseValue(BeDataValueLiteral(StringLiteral.quote(text)), None)
    case RuntimeValue.Ref(index) => BeUseValue(BeDataValueLiteral(collectionMarker + index), None)

  /** How a computed collection stands in its consumer's expression; no source literal starts with this. */
  private val collectionMarker = "\u0000list:"

  /** A value of `dataType` as `print` shows it; collections show their items like Python (in insertion order), text
    * items quoted. Floating-point numbers (`Numeric`: Python's `float`, Java's `double`) show whole values with a
    * decimal point (`2.0`) as both languages do, in Python's notation (up to 10^16); others show them as integers.
    * Booleans show as Python's `True` and `False`, as the program runs as Python.
    */
  private def display(value: RuntimeValue, dataType: BeDataType, state: State): String = value match
    case RuntimeValue.Num(number) if dataType == BeDataType.Boolean => if number != 0 then "True" else "False"
    case RuntimeValue.Num(number) if dataType == BeDataType.Numeric && number == math.rint(number) && number.abs < 1e16 =>
      (if number == 0 && 1 / number < 0 then "-" else "") + value.text + ".0"
    case RuntimeValue.Ref(index) => (state.collections(index), dataType) match {
      case (StoredCollection.ListItems(items), ListType(item)) => items.map(shown(_, item, state)).mkString("[", ", ", "]")
      case (StoredCollection.ListItems(items), _) => items.map(shown(_, AnyType, state)).mkString("[", ", ", "]")
      case (StoredCollection.SetItems(items), _) if items.isEmpty => "set()"
      case (StoredCollection.SetItems(items), SetType(item)) => items.map(shown(_, item, state)).mkString("{", ", ", "}")
      case (StoredCollection.SetItems(items), _) => items.map(shown(_, AnyType, state)).mkString("{", ", ", "}")
      case (StoredCollection.DictEntries(entries), types) =>
        val (keyType, valueType) = types match
          case DictType(key, value) => (key, value)
          case _ => (AnyType, AnyType)
        entries.map((key, value) => s"${shown(key, keyType, state)}: ${shown(value, valueType, state)}").mkString("{", ", ", "}")
    }
    case other => other.text

  /** An item of `dataType` as a collection shows it. */
  private def shown(item: RuntimeValue, dataType: BeDataType, state: State): String = item.asItem(display(_, dataType, state))

  /** A method call on an object other than the turtle; the simulator runs only functions and turtle commands. */
  private def isObjectOperation(call: BeFunctionCall): Boolean =
    !call.signature.owner.isEmpty && !call.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod] &&
      !TurtleOperations.isTurtleMethod(call.signature)

  private def unsupportedObjectExecution(): Nothing =
    throw UnsupportedOperationException("The program simulator does not support object operations.")

  // Expressions (calls are already resolved to values)

  /** The arguments of `call`, evaluated. */
  private def operands(call: BeFunctionCall, state: State): Operands =
    Operands(call.arguments.map(eval(_, state)), call.arguments.map(_.staticInformationExpression.staticType), display(_, _, state))

  private def eval(expression: BeExpression, state: State): RuntimeValue =
    expression match
      case BeMemberAccess(_: BeClassReference, attribute) => state.read(staticKey(attribute))
      case _: BeObjectExpression => unsupportedObjectExecution()
      case BeUseValue(BeDataValueUnit(), _) => RuntimeValue.Nothing
      case BeUseValue(BeDataValueLiteral(value), _) if value.startsWith(collectionMarker) => RuntimeValue.Ref(value.stripPrefix(collectionMarker).toInt)
      case BeUseValue(BeDataValueLiteral(value), _) =>
        value.trim.toDoubleOption.map(RuntimeValue.Num(_))
          .getOrElse(if isTruthy(value) || value.trim.equalsIgnoreCase("false") then RuntimeValue.truth(isTruthy(value)) else RuntimeValue.Text(textOf(value)))
      case BeUseValue(BeUseValueReference(variable), _) => state.read(SnapControlFlow.variableName(variable))
      case seq: BeSequence => seq.body.lastOption.map(eval(_, state)).getOrElse(zero)
      case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
      case call: BeFunctionCall =>
        val evaluated = operands(call, state)
        // An operator's operation follows from the values, as a value's static type may not be known.
        val operation = call.operatorSymbol.fold(SharedOperations.of(call))(
          SharedOperations.operator(_, ofText = evaluated.values.exists(_.isInstanceOf[RuntimeValue.Text])))
        operation.map(_.behaviour) match {
          case Some(Behaviour.Computed(result)) => result(evaluated)
          case Some(Behaviour.ShortCircuit(decidedBy)) => RuntimeValue.truth(evaluated.values.exists(_.truthy == decidedBy) == decidedBy)
          case Some(Behaviour.NotSimulated(reason)) => throw IllegalArgumentException(reason)
          case _ if isObjectOperation(call) => unsupportedObjectExecution()
          case _ => zero
        }
      case _ => zero

  /** The text the literal `raw` is: quoted text may stand with spaces around it; bare text keeps its spaces. */
  private def textOf(raw: String): String =
    StringLiteral.content(if raw.trim.headOption.exists(quote => quote == '"' || quote == '\'') then raw.trim else raw)

  private def evalNumber(expression: BeExpression, state: State): Double = eval(expression, state).number

  private def evalBool(expression: BeExpression, state: State): Boolean = eval(expression, state).truthy

  private def isTruthy(value: String): Boolean = {
    val trimmed = value.trim
    trimmed.equalsIgnoreCase("true") || trimmed == "1"
  }
}
