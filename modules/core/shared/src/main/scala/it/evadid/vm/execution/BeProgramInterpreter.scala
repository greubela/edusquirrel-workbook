package it.evadid.vm.execution

import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeDefineFunction, BeFunctionWithBody, BeDefineVariable, BeFunctionKind, BeFunctionSignature,
  BeIntrinsic, BeReference
}
import it.evadid.vm.conversion.intrinsics.{SharedOperations, TextIntrinsics}
import it.evadid.vm.execution.behaviour.{Behaviour, CollectionOperands, CollectionResult, Operands, ProgramError, RandomNumbers, RuntimeValue, StoredCollection, WorldOperands, WorldStep}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeFunctionCall, BeMemberAccess, BeObjectCreation, BeObjectExpression, BeUseValue}
import it.evadid.vm.conversion.snapcode.SnapControlFlow
import it.evadid.vm.naming.{BeEntityName, ErrorKind}
import it.evadid.vm.modules.{BeModule, BeModules, ErrorFunctionality, ModuleCommand, RobotFunctionality, SystemCommand}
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
      finished.returned.collect { case RuntimeValue.Num(number) => number }, finished.outcome, finished.executedCalls, finished.origins.toList)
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
      defs: Map[BeReference, BeFunctionWithBody],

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

      /** The error the program raised: nothing runs until a handler catches it, its calls end. */
      raised: Option[RuntimeValue.Error] = None,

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

    def running: Boolean = status == ExecutionOutcome.Completed && returned.isEmpty && raised.isEmpty

    /** How the run ended: an error nothing caught failed it. */
    def outcome: ExecutionOutcome = raised.fold(status)(error => ExecutionOutcome.Failed(error.message))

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
        case (_, definition: BeFunctionWithBody) => definition.signature.reference -> definition
      }.toMap)
    }
  }

  /** Where a class keeps its static `attribute`: `Owner.attribute`, which no program variable can name. */
  private def staticKey(attribute: BeAttributeSignature): String =
    s"${attribute.owner.name.universalInterpretation()}.${attribute.name.universalInterpretation()}"

  private def guarded(state: State)(body: => State): State = answering(state)((zero, body))._2

  /** What `body` answers, with the state after it: an error it raises ends the program's calls until a handler catches it,
    * any other failure ends the run.
    */
  private def answering(state: State)(body: => (RuntimeValue, State)): (RuntimeValue, State) =
    try body catch {
      case raised: ProgramError => (zero, state.copy(raised = Some(raised.error)))
      case NonFatal(error) => (zero, state.copy(status = ExecutionOutcome.Failed(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))))
    }

  /** One execution: its limits and cancellation check are fixed while each step returns a new [[State]]. */
  private final class Run(limits: ExecutionLimits, isCancelled: () => Boolean, inputs: ModuleInputs) {
    /** `state` after the program's definitions. A variable whose value the interpreter cannot compute fails where a run
      * reads it ([[State.uncomputed]]); any other definition it cannot read defines nothing here.
      */
    def define(expression: BeExpression, state: State): State = expression match {
      case BeStartProgram(Some(definitions)) => definitions.body.foldLeft(state) {
        case (current, owner: BeDefineClass) => owner.staticAttributes.foldLeft(current)((current, attribute) =>
          defining(Some(staticKey(attribute.signature)), current)(initialized(attribute, _)))
        case (current, variable: BeDefineVariable) => defining(Some(SnapControlFlow.variableName(variable)), current)(interpret(variable, _))
        case (current, assign: BeAssignVariable) => defining(Some(SnapControlFlow.variableName(assign.target)), current)(interpret(assign, _))
        case (current, definition) => defining(None, current)(interpret(definition, _))
      }
      case other => interpret(other, state)
    }

    /** `state` after `definition`, or where it fails as before it, without a value of its `variable`. */
    private def defining(variable: Option[String], state: State)(definition: State => State): State = {
      val defined = guarded(state)(definition(state))
      defined.outcome match {
        case ExecutionOutcome.Failed(reason) => variable.fold(state)(name => state.copy(env = state.env - name, uncomputed = state.uncomputed.updated(name, reason)))
        case _ => defined
      }
    }

    /** `state` with the static `attribute` at its initializer's value, if it has one. */
    private def initialized(attribute: BeDefineAttribute, state: State): State = {
      val key = staticKey(attribute.signature)
      attribute.initValue.fold(state.bind(key, state.env.getOrElse(key, zero)))(computed(_, state)((value, after) => after.bind(key, value)))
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

    /** `expression` computed, then what `use` does with its value, unless the run stopped on the way. */
    private def computed(expression: BeExpression, state: State)(use: (RuntimeValue, State) => State): State = {
      val (resolved, evaluated) = resolveCalls(expression, state)
      if !evaluated.running then evaluated else guarded(evaluated)(use(eval(resolved, evaluated), evaluated))
    }

    private def interpretNode(expression: BeExpression, state: State): State =
      expression match {
        case BeStartProgram(Some(seq)) => interpret(seq, state)
        case BeStartProgram(None) => state
        case seq: BeSequence => seq.body.foldLeft(state)((current, child) => interpret(child, current))
        // A class's static attributes start with their initializers, in order, when startup reaches the class.
        case owner: BeDefineClass => owner.staticAttributes.foldLeft(state)((current, attribute) => initialized(attribute, current))
        case BeAssignMember(_: BeClassReference, attribute, assigned) => computed(assigned, state)((value, after) => after.bind(staticKey(attribute), value))
        // The object is not used, but making it may stop the run.
        case creation: BeObjectCreation => computed(creation, state)((_, after) => after)
        case _: BeObjectExpression => unsupportedObjectExecution()
        case _: BeDefineFunction => state
        // A declared variable exists before it is assigned (Java fields and Python `x: float` start at 0); an initializer sets it.
        case variable: BeDefineVariable =>
          val name = SnapControlFlow.variableName(variable)
          variable.initValue.fold(state.bind(name, state.env.getOrElse(name, zero)))(computed(_, state)((value, after) => after.bind(name, value)))
        case assign: BeAssignVariable => computed(assign.value, state)((value, after) => after.bind(SnapControlFlow.variableName(assign.target), value))
        case BeReturn(result) => result.fold(state.copy(returned = Some(zero)))(computed(_, state)((value, after) => after.copy(returned = Some(value))))
        case repeat: BeRepeatNr =>
          // Like Python's range and Snap's repeat, a fractional count rounds down and a negative one repeats nothing.
          computed(repeat.amount, state)((amount, after) => repeatBody(repeat.body, math.max(0, math.floor(amount.number).toInt), after))
        case loop: BeFor => computed(loop.start, state)((first, started) => computed(loop.end, started) { (last, bounded) =>
          val start = first.number.round.toInt.toLong
          val end = last.number.round.toInt.toLong
          val step = loop.direction match {
            case BeFor.Direction.Up => 1L
            case BeFor.Direction.Down => -1L
            case BeFor.Direction.Either => if start <= end then 1L else -1L
          }
          forBody(loop, start, end, step, bounded)
        })
        case loop: BeForEach => computed(loop.collection, state) {
          case (RuntimeValue.Ref(reference), after) => forEachBody(loop, reference, after.collections(reference).size, 0, after)
          case _ => ProgramError.raise(ErrorKind.General, "Only a list, set or dictionary can be iterated.")
        }
        case branch: BeIfElse => computed(branch.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("True"), None)), state)(
          (condition, after) => interpret(if condition.truthy then branch.thenBody else branch.elseBody, after))
        case BeThrow(thrown) => computed(thrown, state) {
          case (error: RuntimeValue.Error, after) => after.copy(raised = Some(error))
          case _ => ProgramError.raise(ErrorKind.General, "Only an error can be thrown.")
        }
        case attempt: BeTry => attempted(attempt, interpret(attempt.body, state))
        case loop: BeWhile => whileBody(loop, 0, state)
        case call: BeFunctionCall => interpretCall(call, state)
        case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
        case _ => state
      }

    /** `attempt` after its body: the first handler of the error the body raised runs, its variable ends with it. */
    private def attempted(attempt: BeTry, after: State): State = (for {
      error <- after.raised
      handler <- attempt.handlers.find(handler => ErrorKind.named(handler.caught.name).exists(error.kind.is))
    } yield {
      val caught = after.copy(raised = None)
      handler.variable.map(SnapControlFlow.variableName).fold(interpret(handler.body, caught)) { name =>
        val handled = interpret(handler.body, caught.copy(env = caught.env.updated(name, error)))
        handled.copy(env = handled.env - name)
      }
    }).getOrElse(after)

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
        if stored.size != size then
          state.copy(raised = Some(RuntimeValue.Error(ErrorKind.General, "The collection changed its size while a loop iterated it.")))
        else if position >= size then state
        else {
          val item = stored.at(position)
          forEachBody(loop, reference, size, position + 1, interpret(loop.body, state.bind(SnapControlFlow.variableName(loop.variable), item)))
        }
      }

    /** Whether a condition holds for `expression`, computed; where the run stopped on the way, it does not. */
    private def truth(expression: BeExpression, state: State): (Boolean, State) = {
      val (resolved, evaluated) = resolveCalls(expression, state)
      val (value, after) = if evaluated.running then answering(evaluated)((eval(resolved, evaluated), evaluated)) else (zero, evaluated)
      (value.truthy, after)
    }

    @tailrec private def whileBody(loop: BeWhile, iterations: Int, state: State): State =
      if !state.running then state
      else {
        val (condition, evaluated) = truth(loop.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("False"), None)), state)
        if !evaluated.running || !condition then evaluated
        else if iterations >= limits.maxLoopIterations then evaluated.copy(status = ExecutionOutcome.LimitExceeded)
        else whileBody(loop, iterations + 1, interpret(loop.body, evaluated))
      }

    private def interpretCall(call: BeFunctionCall, before: State): State = behaviour(call) match {
      case Some(Behaviour.OnCollections(result)) => collectionOperation(call, result, before)._2
      case Some(Behaviour.InWorld(step)) => worldOperation(call, step, before)._2
      // The value is not used, but computing it may stop the run.
      case Some(_) => computed(call, before)((_, after) => after)
      case None if isObjectOperation(call) => unsupportedObjectExecution()
      case None =>
        val (resolved, evaluated) = resolveArguments(call, before)
        val state = evaluated.observeCall(resolved.signature)
        userDefinition(resolved, state) match {
          case _ if !state.running => state
          case Some(definition) => called(definition, resolved, state)._2
          case None => throw IllegalArgumentException(s"Unsupported function: ${resolved.signature.universalName}")
        }
    }

    /** Runs a collection's construction or method: its receiver and arguments first, then the operation on the store. */
    private def collectionOperation(call: BeFunctionCall, result: CollectionOperands => CollectionResult, state: State): (RuntimeValue, State) = {
      val (receiver, afterReceiver) = resolveReceiver(call, state)
      val (resolved, argumentsEvaluated) = resolveArguments(call, afterReceiver)
      val evaluated = argumentsEvaluated.observeCall(call.signature)
      if !evaluated.running then (zero, evaluated)
      else answering(evaluated) {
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
            case _ => ProgramError.raise(ErrorKind.General, "Only a list, set or dictionary can change.")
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

    /** Runs an operation on the run's next random number: its arguments first, then the draw. */
    private def drawnNumber(call: BeFunctionCall, result: (Operands, Double) => RuntimeValue, before: State): (RuntimeValue, State) = {
      val (resolved, argumentsEvaluated) = resolveArguments(call, before)
      val state = argumentsEvaluated.observeCall(call.signature)
      if !state.running then (zero, state)
      else answering(state) {
        val (drawn, remaining) = state.random.next
        (result(operands(resolved, state), drawn), state.copy(random = remaining))
      }
    }

    /** Runs an operation on the world outside the program: its arguments first, then its step; the command it issues is
      * recorded with `call`, as the program holds it, before the error the step ends in.
      */
    private def worldOperation(call: BeFunctionCall, step: WorldOperands => WorldStep, before: State): (RuntimeValue, State) = {
      val (resolved, argumentsEvaluated) = resolveArguments(call, before)
      val state = argumentsEvaluated.observeCall(call.signature)
      if !state.running then (RuntimeValue.Nothing, state)
      else answering(state) {
        val done = step(WorldOperands(operands(resolved, state), state.recorded, inputs, state.linesRead, state.robot))
        val after = done.command.fold(state)(record(_, call, state)).copy(linesRead = state.linesRead + done.linesRead, robot = done.robot.orElse(state.robot))
        (done.answers, if after.running then after.copy(raised = done.failure) else after)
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

    /** Runs the program's function `definition` as `call`, whose arguments hold no more calls. */
    private def called(definition: BeFunctionWithBody, call: BeFunctionCall, state: State): (RuntimeValue, State) =
      answering(state)(invoke(definition, call.arguments.map(eval(_, state)), state))

    /** Runs one of the program's own functions on argument values; returns what it returned. */
    private def invoke(definition: BeFunctionWithBody, arguments: List[RuntimeValue], state: State): (RuntimeValue, State) =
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
      if !state.running then (expression, state)
      else expression match {
        case call: BeFunctionCall if call.arguments.size == 2 && decidedBy(call).nonEmpty =>
          val decisive = decidedBy(call)
          val (left, afterLeft) = truth(call.arguments.head, state.observeCall(call.signature))
          val (holds, after) = if decisive.contains(left) then (left, afterLeft) else truth(call.arguments(1), afterLeft)
          (literal(RuntimeValue.truth(holds), BeDataType.Boolean), after)
        // The text of a part up to its end is computed once, though the end names it again.
        case call: BeFunctionCall if TextIntrinsics.isToEnd(call) =>
          val (resolved, evaluated) = resolveAll(call.arguments.take(2).toList, state.observeCall(call.signature))
          (if evaluated.running then TextIntrinsics.toEnd(resolved.head, resolved(1)) else call, evaluated)
        case call: BeFunctionCall =>
          def answered(result: (RuntimeValue, State)) = (literal(result._1, call.staticInformationExpression.staticType), result._2)

          behaviour(call) match {
            case Some(Behaviour.OnCollections(result)) => answered(collectionOperation(call, result, state))
            case Some(Behaviour.InWorld(step)) => answered(worldOperation(call, step, state))
            case Some(Behaviour.Drawn(result)) => answered(drawnNumber(call, result, state))
            case _ =>
              val (receiver, receiverEvaluated) = resolveReceiver(call, state)
              val (resolved, argumentsEvaluated) = resolveArguments(call.copy(receiver = receiver), receiverEvaluated)
              val evaluated = argumentsEvaluated.observeCall(call.signature)
              userDefinition(resolved, evaluated) match {
                case Some(definition) if evaluated.running => answered(called(definition, resolved, evaluated))
                case Some(_) => (call, evaluated)
                case None => (resolved, evaluated)
              }
          }
        case BeObjectCreation(call) =>
          val (resolved, evaluated) = resolveArguments(call, state)
          (BeObjectCreation(resolved), evaluated.observeCall(call.signature))
        case sequence: BeSequence =>
          val (body, evaluated) = resolveAll(sequence.body.toList, state)
          (sequence.copy(body = body), evaluated)
        case other => (other, state)
      }

    private def resolveReceiver(call: BeFunctionCall, state: State): (Option[BeExpression], State) =
      call.receiver.fold((Option.empty[BeExpression], state)) { value =>
        val (resolved, evaluated) = resolveCalls(value, state)
        (Some(resolved), evaluated)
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
  private def userDefinition(call: BeFunctionCall, state: State): Option[BeFunctionWithBody] = call.signature.kind match {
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
    case RuntimeValue.Error(kind, message) => ErrorFunctionality.create(kind, literal(RuntimeValue.Text(message)))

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
      case BeObjectCreation(call) => behaviour(call) match {
        case Some(Behaviour.Computed(made)) => made(operands(call, state))
        case _ => unsupportedObjectExecution()
      }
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
          case Some(Behaviour.Computed(result)) => result(call.receiver.fold(evaluated)(receiver =>
            evaluated.on(eval(receiver, state), receiver.staticInformationExpression.staticType)))
          case Some(Behaviour.ShortCircuit(decidedBy)) => RuntimeValue.truth(evaluated.values.exists(_.truthy == decidedBy) == decidedBy)
          case Some(Behaviour.NotSimulated(reason)) => throw IllegalArgumentException(reason)
          case _ if isObjectOperation(call) => unsupportedObjectExecution()
          case _ => zero
        }
      case _ => zero

  /** The text the literal `raw` is: quoted text may stand with spaces around it; bare text keeps its spaces. */
  private def textOf(raw: String): String =
    StringLiteral.content(if raw.trim.headOption.exists(quote => quote == '"' || quote == '\'') then raw.trim else raw)

  private def isTruthy(value: String): Boolean = {
    val trimmed = value.trim
    trimmed.equalsIgnoreCase("true") || trimmed == "1"
  }
}
