package it.evadid.vm.execution

import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineClass, BeDefineFunction, BeDefineVariable, BeFunctionKind, BeFunctionSignature,
  BeIntrinsic, BeReference
}
import it.evadid.vm.conversion.FunctionNames
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperations, TurtleQuery}
import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.execution.turtle.TurtlePathBuilder
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeFunctionCall, BeMemberAccess, BeObjectExpression, BeUseValue}
import it.evadid.vm.conversion.snapcode.{SnapControlFlow, SnapExpressionSupport}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{ArduinoCommand, ArduinoFunctionality, BeModule, BeModules, RobotCommand, RobotFunctionality, DictFunctionality, ListFunctionality, ModuleCommand, SetFunctionality, SystemCommand, SystemFunctionality}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.turtle.TurtleCommandSites
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, NumericLiteral, StringLiteral}
import it.evadid.vm.types.BeDataType.{AnyType, DictType, ListType, SetType}

import scala.annotation.tailrec
import scala.util.control.NonFatal
import it.evadid.vm.conversion.intrinsics.TextIntrinsics
import java.util.regex.Pattern
import scala.util.Try
import upickle.default.ReadWriter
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
  /** A position in a list or text of `size`: a negative one counts from the end, as in Python. */
  private def fromEnd(position: Double, size: Int): Double = if position < 0 then position + size else position

  /** How the reason of a run stopped at unfinished or unsupported source starts, before that source's first line. */
  val stoppedAt = "This part of the program cannot run: "

  /** Runs `expression` from `entry`, prepared for it ([[RunnableProgram.expression]]): a startup run executes it as it
    * is, the main method it starts at already part of it; a call runs its definitions, which are all it holds, first.
    */
  def run(expression: BeExpression, entry: ProgramEntry = ProgramEntry.start,
      limits: ExecutionLimits = ExecutionLimits(), isCancelled: () => Boolean = () => false,
      inputs: ModuleInputs = ModuleInputs.none): ProgramExecution = {
    val initial = State.initial(expression).copy(robot = inputs.world(RobotFunctionality.moduleName))
    val run = Run(limits, isCancelled, inputs)
    val finished = guarded(initial) {
      entry match {
        case _: ProgramEntry.Startup => run.interpret(expression, initial)
        case ProgramEntry.Call(function, arguments) => run.callEntry(function, arguments, run.define(expression, initial))
      }
    }
    val argumentLists = finished.arguments.map(ref => finished.collections(ref) match {
      case Stored.ListItems(items) => items.map {
        case Value.Num(number) => number
        case _ => Double.NaN
      }
      case _ => Vector.empty
    })
    ProgramExecution(finished.recorded.toList, argumentLists, finished.listCommands.toList,
      finished.returned.collect { case Value.Num(number) => number }, finished.status, finished.executedCalls, finished.origins.toList)
  }

  private val booleanOperators = Set("<", ">", "==", "<=", ">=", "!=", "and", "or", "not")

  /** Replaces operator and built-in calls whose inputs are all literals by their value, as the interpreter
    * computes it; other calls, e.g. to user functions, keep their folded arguments. `3 + 5` becomes `8`,
    * `add(3 + 5, 3)` becomes `add(8, 3)` and `2 < 3` becomes `True`.
    */
  def foldConstants(expression: BeExpression): BeExpression = expression match {
    case call: BeFunctionCall =>
      val folded = call.copy(parameterValueMap = call.parameterValueMap.map((parameter, value) => parameter -> foldConstants(value)))
      val computable = folded.isOperator || folded.signature.intrinsic.exists(intrinsic =>
        numericIntrinsics(intrinsic) || intrinsic == BeIntrinsic.ToText || intrinsic == BeIntrinsic.ToBoolean)
      val literalInputs = folded.arguments.nonEmpty && folded.arguments.forall {
        case BeUseValue(BeDataValueLiteral(_), _) => true
        case _ => false
      }
      if !computable || !literalInputs then folded
      else Try(eval(folded, State.initial(folded))).toOption.map {
        case Value.Num(number) if folded.operatorSymbol.exists(booleanOperators) =>
          BeUseValue(BeDataValueLiteral(if number != 0 then "True" else "False"), None)
        case Value.Num(number) if number.isNaN || number.isInfinite => folded
        case Value.Num(number) => BeUseValue(BeDataValueLiteral(text(Value.Num(number))), None)
        case value: Value.Text => literal(value)
        case _ => folded
      }.getOrElse(folded)
    case other => other
  }

  /** The values programs compute with: numbers (booleans are 1 and 0), text and collections (lists, sets and
    * dictionaries). A collection value refers to an entry of [[State.collections]], so variables and parameters that
    * hold the same collection see its changes.
    */
  private enum Value {
    case Num(value: Double)
    case Text(value: String)
    case Ref(index: Int)
    case Nothing
  }

  /** A collection's content. Sets and dictionaries keep insertion order; their items and keys are numbers or text. */
  private enum Stored {
    case ListItems(items: Vector[Value])
    case SetItems(items: Vector[Value])
    case DictEntries(entries: Vector[(Value, Value)])

    def size: Int = this match {
      case ListItems(items) => items.size
      case SetItems(items) => items.size
      case DictEntries(entries) => entries.size
    }
  }

  /** The most items (and entries) all collections of one run may hold together. */
  private val maxListItems = 1_000_000

  private def isCollectionOperation(definition: BeFunctionSignature): Boolean =
    ListFunctionality.isListOperation(definition) || SetFunctionality.isSetOperation(definition) || DictFunctionality.isDictOperation(definition) || definition.intrinsic.contains(BeIntrinsic.TextSplit)

  private final case class State(
      env: Map[String, Value],
      defs: Map[BeReference, BeDefineFunction],

      /** Calls of module functions in program order; the counts bound each kind separately. */
      recorded: Vector[ModuleCommand] = Vector.empty,
      turtleCount: Int = 0,

      /** How many lines of the input the program has read. */
      linesRead: Int = 0,
      steps: Int = 0,
      callDepth: Int = 0,
      status: ExecutionOutcome = ExecutionOutcome.Completed,

      /** Set by `return`: the rest of the function does not run, and its call produces this value. */
      returned: Option[Value] = None,

      /** Module variables: names assigned or declared outside every function call. */
      globals: Set[String] = Set.empty,

      /** The content of every collection created so far, by [[Value.Ref]]. */
      collections: Vector[Stored] = Vector.empty,

      /** The lists a called function received, by [[Value.Ref]], and the operations on the first one. */
      arguments: Vector[Int] = Vector.empty,
      listCommands: Vector[ListCommand] = Vector.empty,
      executedCalls: Map[BeReference.OfFunction, Int] = Map.empty,

      /** The call of the run expression that issued each command of [[recorded]], in order. */
      origins: Vector[BeExpression] = Vector.empty,

      /** The robot's world after the robot commands recorded so far, if the run was given one. */
      robot: Option[RobotWorld] = None) {
    def observeCall(function: BeFunctionSignature): State = {
      val reference = function.reference
      if !running then this else copy(executedCalls = executedCalls.updated(reference, executedCalls.getOrElse(reference, 0) + 1))
    }

    def running: Boolean = status == ExecutionOutcome.Completed && returned.isEmpty

    /** Binds `name`; at module level (outside calls) it becomes a module variable. */
    def bind(name: String, value: Value): State =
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
    /** `state` after the program's definitions. One that cannot be read defines nothing here: only a use of it fails. */
    def define(expression: BeExpression, state: State): State = expression match {
      case BeStartProgram(Some(definitions)) => definitions.body.foldLeft(state) {
        case (current, _: BeSourcePlaceholder) => current
        case (current, definition) => interpret(definition, current)
      }
      case other => interpret(other, state)
    }

    /** Calls the program's function `function` in `initial`, the state its definitions leave; a definition that failed
      * ends the run.
      */
    def callEntry(function: FunctionReference, arguments: Seq[ProgramValue], initial: State): State =
      if !initial.running then initial else call(function, arguments, initial)

    private def call(function: FunctionReference, arguments: Seq[ProgramValue], initial: State): State = {
      val name = function.name
      val definition = function.definitionIn(initial.defs.values, arguments.size)
        .getOrElse(throw IllegalArgumentException(s"The program does not define $name."))
      if definition.signature.inputs.size != arguments.size then
        throw IllegalArgumentException(s"$name expects ${definition.signature.inputs.size} values, the test passes ${arguments.size}.")
      // Each list argument is a new list of the run, which the call can change.
      val (values, prepared) = arguments.foldLeft((Vector.empty[Value], initial)) {
        case ((done, state), ProgramValue.Number(value)) => (done :+ Value.Num(value), state)
        case ((done, state), ProgramValue.Integer(value)) => (done :+ Value.Num(value.toDouble), state)
        case ((done, state), ProgramValue.Bool(value)) => (done :+ Value.Num(if value then 1 else 0), state)
        case ((done, state), ProgramValue.NumberList(items)) =>
          (done :+ Value.Ref(state.collections.size), state.copy(
            collections = state.collections :+ Stored.ListItems(items.toVector.map(item => Value.Num(item.toDouble))),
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
        case owner: BeDefineClass => owner.staticAttributes.foldLeft(state) { (current, attribute) =>
          val key = staticKey(attribute.signature)
          attribute.initValue.fold(current.bind(key, current.env.getOrElse(key, Value.Num(0.0)))) { value =>
            val (resolved, evaluated) = resolveCalls(value, current)
            evaluated.bind(key, eval(resolved, evaluated))
          }
        }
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
              state.bind(name, state.env.getOrElse(name, Value.Num(0.0)))
          }
        case assign: BeAssignVariable =>
          val (value, evaluated) = resolveCalls(assign.value, state)
          evaluated.bind(SnapControlFlow.variableName(assign.target), eval(value, evaluated))
        case BeReturn(value) =>
          val (resolved, evaluated) = value.fold((Option.empty[BeExpression], state))(value =>
            resolveCalls(value, state) match {
              case (resolved, evaluated) => (Some(resolved), evaluated)
            })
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
          val (collection, evaluated) = resolveCalls(loop.collection, state)
          eval(collection, evaluated) match {
            case Value.Ref(reference) => forEachBody(loop, reference, evaluated.collections(reference).size, 0, evaluated)
            case Value.Text(text) => characterBody(loop, characters(text), evaluated)
            case _ => throw IllegalArgumentException("Only a list, set, dictionary or text can be iterated.")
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
          val item = stored match {
            case Stored.ListItems(items) => items(position)
            case Stored.SetItems(items) => items(position)
            case Stored.DictEntries(entries) => entries(position)._1
          }
          forEachBody(loop, reference, size, position + 1, interpret(loop.body, state.bind(SnapControlFlow.variableName(loop.variable), item)))
        }
      }

    /** Each of a text's characters in turn; a text does not change, so nothing is checked between passes. */
    @tailrec private def characterBody(loop: BeForEach, remaining: List[String], state: State): State = remaining match {
      case character :: rest if state.running =>
        characterBody(loop, rest, interpret(loop.body, state.bind(SnapControlFlow.variableName(loop.variable), Value.Text(character))))
      case _ => state
    }

    @tailrec private def whileBody(loop: BeWhile, iterations: Int, state: State): State =
      if !state.running then state
      else {
        val (condition, evaluated) = resolveCalls(loop.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("False"), None)), state)
        if !evaluated.running || !evalBool(condition, evaluated) then evaluated
        else if iterations >= limits.maxLoopIterations then evaluated.copy(status = ExecutionOutcome.LimitExceeded)
        else whileBody(loop, iterations + 1, interpret(loop.body, evaluated))
      }

    private def interpretCall(unresolved: BeFunctionCall, before: State): State =
      if isCollectionOperation(unresolved.signature) then collectionOperation(unresolved, before)._2
      else functionCall(unresolved, before)

    /** Runs a collection's construction or method: its receiver and arguments first, then the operation on the store. */
    private def collectionOperation(call: BeFunctionCall, state: State): (Value, State) = {
      val (receiver, afterReceiver) = call.receiver.fold((Option.empty[BeExpression], state)) { value =>
        val (resolved, evaluated) = resolveCalls(value, state)
        (Some(resolved), evaluated)
      }
      val (resolved, argumentsEvaluated) = resolveArguments(call, afterReceiver)
      val evaluated = argumentsEvaluated.observeCall(call.signature)
      val arguments = resolved.arguments.map(eval(_, evaluated))
      if !evaluated.running then (Value.Num(0.0), evaluated)
      else {
        def reference: Int = receiver.map(eval(_, evaluated)) match {
          case Some(Value.Ref(index)) => index
          case _ => throw IllegalArgumentException("Only a list, set or dictionary has items.")
        }

        def items = evaluated.collections(reference) match {
          case Stored.ListItems(items) => items
          case _ => throw IllegalArgumentException("Only a list has positions.")
        }

        def members = evaluated.collections(reference) match {
          case Stored.SetItems(items) => items
          case _ => throw IllegalArgumentException("Only a set has members.")
        }

        def entries = evaluated.collections(reference) match {
          case Stored.DictEntries(entries) => entries
          case _ => throw IllegalArgumentException("Only a dictionary has keys.")
        }

        def position(value: Value): Int = {
          val index = fromEnd(number(value), items.size)
          if index != math.rint(index) || index < 0 || index >= items.size then
            throw IndexOutOfBoundsException(s"The list has no item at position ${text(value)}; it holds ${items.size} items.")
          index.toInt
        }

        // Like Python, which hashes them, sets and dictionaries compare their items and keys by value.
        def key(value: Value): Value = value match {
          case _: Value.Ref => throw IllegalArgumentException("Only numbers and text can be set items or dictionary keys.")
          case other => other
        }

        def value(of: Value): Option[Value] = entries.find(_._1 == key(of)).map(_._2)

        /** The items of a list or set, or the keys of a dictionary, that a new collection is made of. */
        def itemsOf(value: Value): Vector[Value] = value match {
          case Value.Ref(index) => evaluated.collections(index) match {
            case Stored.ListItems(items) => items
            case Stored.SetItems(items) => items
            case Stored.DictEntries(entries) => entries.map(_._1)
          }
          case _ => throw IllegalArgumentException("Only a list, set or dictionary has items.")
        }

        def put(entries: Vector[(Value, Value)], at: Value, value: Value) = entries.indexWhere(_._1 == key(at)) match {
          case -1 => entries :+ (at -> value)
          case index => entries.updated(index, at -> value)
        }

        def total = evaluated.collections.map(_.size).sum

        def limited = (Value.Num(0.0), evaluated.copy(status = ExecutionOutcome.LimitExceeded))

        def created(content: Stored): (Value, State) =
          if total + content.size > maxListItems then limited
          else (Value.Ref(evaluated.collections.size), evaluated.copy(collections = evaluated.collections :+ content))

        def changed(content: Stored): (Value, State) = (Value.Num(0.0), evaluated.copy(collections = evaluated.collections.updated(reference, content)))

        def grown(content: Stored): (Value, State) = if total >= maxListItems then limited else changed(content)

        val outcome = call.signature.intrinsic.get match {
          case BeIntrinsic.TextSplit =>
            val separator = text(arguments(1))
            require(separator.nonEmpty, "The separator must not be empty.")
            val limit = (maxListItems.toLong - total + 1).min(Int.MaxValue).max(1).toInt
            created(Stored.ListItems(text(arguments.head).split(Pattern.quote(separator), limit).toVector.map(Value.Text(_))))
          case BeIntrinsic.ListIndexOf => (Value.Num(items.indexOf(arguments.head).toDouble), evaluated)
          case BeIntrinsic.ListRemoveAt =>
            val index = position(arguments.head)
            (items(index), evaluated.copy(collections = evaluated.collections.updated(reference, Stored.ListItems(items.patch(index, Nil, 1)))))
          case BeIntrinsic.ListInsert =>
            // Before the start is the start, as in Python.
            val index = math.max(0, fromEnd(number(arguments.head), items.size))
            require(index == math.rint(index) && index <= items.size, "The insertion position is outside the list.")
            grown(Stored.ListItems(items.patch(index.toInt, Vector(arguments(1)), 0)))
          case BeIntrinsic.ListSlice =>
            val (start, end) = (number(arguments.head), number(arguments(1)))
            require(Seq(start, end).forall(bound => bound == math.rint(bound)) && 0 <= start && start <= end && end <= items.size,
              "The part's bounds are outside the list.")
            created(Stored.ListItems(items.slice(start.toInt, end.toInt)))
          case BeIntrinsic.ListOf => created(Stored.ListItems(arguments.toVector))
          case BeIntrinsic.ListFilled =>
            val length = number(arguments.head)
            if length != math.rint(length) || length < 0 then throw IllegalArgumentException(s"A list cannot have ${text(arguments.head)} items.")
            if length > maxListItems then limited
            else created(Stored.ListItems(Vector.fill(length.toInt)(arguments(1))))
          case BeIntrinsic.ListTable =>
            val sizes = arguments.take(2).map(number)
            if sizes.exists(size => size != math.rint(size) || size < 0) then
              throw IllegalArgumentException(s"A table cannot have ${text(arguments.head)} rows and ${text(arguments(1))} columns.")
            val Seq(rows, columns) = sizes: @unchecked
            if total + rows * (columns + 1) > maxListItems then limited
            else {
              val first = evaluated.collections.size
              val contents = Vector.fill(rows.toInt)(Stored.ListItems(Vector.fill(columns.toInt)(arguments(2)))) :+
                Stored.ListItems(Vector.tabulate(rows.toInt)(row => Value.Ref(first + row)))
              (Value.Ref(first + rows.toInt), evaluated.copy(collections = evaluated.collections ++ contents))
            }
          case BeIntrinsic.ListGet => (items(position(arguments.head)), evaluated)
          case BeIntrinsic.ListSet => changed(Stored.ListItems(items.updated(position(arguments.head), arguments(1))))
          case BeIntrinsic.ListAppend => grown(Stored.ListItems(items :+ arguments.head))
          case BeIntrinsic.ListLength => (Value.Num(items.size.toDouble), evaluated)
          case BeIntrinsic.ListContains => (truth(items.contains(arguments.head)), evaluated)
          case BeIntrinsic.ListFrom => created(Stored.ListItems(itemsOf(arguments.head)))
          case BeIntrinsic.SetFrom => created(Stored.SetItems(itemsOf(arguments.head).map(key).distinct))
          case BeIntrinsic.DictFrom => arguments.head match {
            case Value.Ref(index) => evaluated.collections(index) match {
              case copied: Stored.DictEntries => created(copied)
              case _ => throw IllegalArgumentException("Only a dictionary has entries.")
            }
            case _ => throw IllegalArgumentException("Only a dictionary has entries.")
          }
          case BeIntrinsic.SetOf => created(Stored.SetItems(arguments.map(key).distinct.toVector))
          case BeIntrinsic.SetAdd => if members.contains(key(arguments.head)) then (Value.Num(0.0), evaluated) else grown(Stored.SetItems(members :+ arguments.head))
          case BeIntrinsic.SetRemove => changed(Stored.SetItems(members.filterNot(_ == key(arguments.head))))
          case BeIntrinsic.SetContains => (truth(members.contains(key(arguments.head))), evaluated)
          case BeIntrinsic.SetSize => (Value.Num(members.size.toDouble), evaluated)
          // Set algebra keeps the receiver's order, joined items after its own.
          case BeIntrinsic.SetUnion => created(Stored.SetItems((members ++ itemsOf(arguments.head).map(key)).distinct))
          case BeIntrinsic.SetIntersection => created(Stored.SetItems(members.filter(itemsOf(arguments.head).contains)))
          case BeIntrinsic.SetDifference => created(Stored.SetItems(members.filterNot(itemsOf(arguments.head).contains)))
          case BeIntrinsic.SetAddAll =>
            val joined = (members ++ itemsOf(arguments.head).map(key)).distinct
            if total + joined.size - members.size > maxListItems then limited else changed(Stored.SetItems(joined))
          case BeIntrinsic.SetRetainAll => changed(Stored.SetItems(members.filter(itemsOf(arguments.head).contains)))
          case BeIntrinsic.SetRemoveAll => changed(Stored.SetItems(members.filterNot(itemsOf(arguments.head).contains)))
          case BeIntrinsic.SetContainsAll => (truth(itemsOf(arguments.head).forall(members.contains)), evaluated)
          case BeIntrinsic.DictOf => created(Stored.DictEntries(arguments.grouped(2).foldLeft(Vector.empty[(Value, Value)]) { (done, pair) =>
            put(done, pair.head, pair(1))
          }))
          case BeIntrinsic.DictGet => (value(arguments.head).getOrElse(
            throw java.util.NoSuchElementException(s"The dictionary has no key ${shown(arguments.head, AnyType, evaluated)}.")), evaluated)
          case BeIntrinsic.DictGetOrDefault => (value(arguments.head).getOrElse(arguments(1)), evaluated)
          case BeIntrinsic.DictPut =>
            if value(arguments.head).nonEmpty then changed(Stored.DictEntries(put(entries, arguments.head, arguments(1))))
            else grown(Stored.DictEntries(put(entries, arguments.head, arguments(1))))
          case BeIntrinsic.DictContainsKey => (truth(value(arguments.head).nonEmpty), evaluated)
          case BeIntrinsic.DictRemove => changed(Stored.DictEntries(entries.filterNot(_._1 == key(arguments.head))))
          case BeIntrinsic.DictSize => (Value.Num(entries.size.toDouble), evaluated)
          case BeIntrinsic.DictKeys => created(Stored.ListItems(entries.map(_._1)))
          case BeIntrinsic.DictValues => created(Stored.ListItems(entries.map(_._2)))
          case other => throw IllegalArgumentException(s"$other is not a collection operation")
        }
        observe(call.signature.intrinsic.get, receiver.map(eval(_, evaluated)), arguments, items.size, outcome)
      }
    }

    /** Records a read, change or count of the first list a called function received. */
    private def observe(intrinsic: BeIntrinsic, receiver: Option[Value], arguments: List[Value], size: => Int,
        outcome: (Value, State)): (Value, State) = (receiver, outcome) match {
      case (Some(Value.Ref(ref)), (value, after)) if after.arguments.headOption.contains(ref) =>
        def whole(item: Value) = number(item).toInt

        def position(item: Value) = fromEnd(number(item), size).toInt

        val command = intrinsic match {
          case BeIntrinsic.ListGet => Some(ListCommand.Get(position(arguments.head), whole(value)))
          case BeIntrinsic.ListSet => Some(ListCommand.Set(position(arguments.head), whole(arguments(1))))
          case BeIntrinsic.ListLength => Some(ListCommand.Length(size))
          case _ => None
        }
        if command.nonEmpty && after.listCommands.size >= limits.maxDataCommands then (value, after.copy(status = ExecutionOutcome.LimitExceeded))
        else (value, after.copy(listCommands = after.listCommands ++ command))
      case _ => outcome
    }

    private def functionCall(unresolved: BeFunctionCall, before: State): State = {
      if isObjectOperation(unresolved) && !BeModules.System.owns(unresolved.signature) then
        unsupportedObjectExecution()
      else if unresolved.isOperator then resolveCalls(unresolved, before)._2
      else {
        val (call, evaluated) = resolveArguments(unresolved, before)
        val state = evaluated.observeCall(call.signature)
        if BeModules.System.owns(call.signature) then recordPrint(call, unresolved, state)
        else if BeModules.Arduino.owns(call.signature) then arduinoCall(call, unresolved, state)._2
        else if BeModules.Robot.owns(call.signature) then robotCall(call, unresolved, state)._2
        else if call.signature.intrinsic.contains(BeIntrinsic.ReadLine) then readLine(call, unresolved, state)._2
        else userDefinition(call, state) match {
          case Some(definition) => invoke(definition, call.arguments.map(eval(_, state)), state)._2
          case None if TurtleOperations.queryOf(call.signature).nonEmpty => state
          case None if TurtleOperations.isTurtleMethod(call.signature) => turtleCommand(call, unresolved, state)
          case None => throw IllegalArgumentException(s"Unsupported function: ${call.signature.universalName}")
        }
      }
    }

    /** Records the turtle command `call` (its arguments resolved) issues, with `origin`, the call as the program holds it. */
    private def turtleCommand(call: BeFunctionCall, origin: BeFunctionCall, state: State): State = {
      val python = FunctionNames.called(call)
      val name = TurtleOperations.named(python).fold(python)(_.python)
      val command = TurtleCommand.fromCall(BeEntityName.fromCodeString(name),
        call.arguments.flatMap(numericArg(_, state)), call.arguments.flatMap(stringArg))
      if !command.args.forall(_.isFinite) then state.copy(status = ExecutionOutcome.Failed("A drawing command needs finite numbers."))
      else if state.turtleCount >= limits.maxCommands then state.copy(status = ExecutionOutcome.LimitExceeded)
      else state.copy(recorded = state.recorded :+ ModuleCommand.Turtle(command), turtleCount = state.turtleCount + 1,
        origins = state.origins :+ origin)
    }

    /** `state` with `command` of a library module recorded with `origin`, the call as the program holds it; a run that has
      * recorded as many commands of that module (`ofModule`) as its limits allow stops instead.
      */
    private def recordModule(command: ModuleCommand, ofModule: ModuleCommand => Boolean, origin: BeFunctionCall, state: State): State =
      if state.recorded.count(ofModule) >= limits.maxCommands then state.copy(status = ExecutionOutcome.LimitExceeded)
      else state.copy(recorded = state.recorded :+ command, origins = state.origins :+ origin)

    /** Runs the Arduino operation `call` (its arguments resolved) calls: a command and a read are recorded with `origin`,
      * the call as the program holds it, a read answering its pin's next input ([[ModuleInputs.answer]]); `millis`
      * answers the delays so far, a constant its value.
      */
    private def arduinoCall(call: BeFunctionCall, origin: BeFunctionCall, state: State): (Value, State) = {
      import ArduinoFunctionality.Kind
      val operation = ArduinoFunctionality.operation(call.signature).get
      val arguments = call.arguments.map(evalNumber(_, state))
      val earlier = state.recorded.collect { case ModuleCommand.Arduino(command) => command }

      def recorded(command: ArduinoCommand) = recordModule(ModuleCommand.Arduino(command), _.isInstanceOf[ModuleCommand.Arduino], origin, state)

      operation.kind match {
        case Kind.Constant(value) => (Value.Num(value.toDouble), state)
        case Kind.Clock => (Value.Num(earlier.filter(_.operation == "delay").flatMap(_.arguments.headOption).sum), state)
        case Kind.Command => (Value.Nothing, recorded(ArduinoCommand(operation.name, arguments)))
        case Kind.Read =>
          val input = ArduinoFunctionality.input(arguments.head)
          val read = earlier.count(command => command.operation == operation.name && command.arguments.headOption.map(ArduinoFunctionality.input).contains(input))
          val value = inputs.answer(ArduinoFunctionality.moduleName, input, read)
          (Value.Num(value), recorded(ArduinoCommand(operation.name, arguments, Some(value))))
      }
    }

    /** Runs the robot operation `call` calls on the run's world ([[RobotWorld]], whose rules decide): an action that the
      * world refuses stops the run with the world's reason; an action and a query are recorded with `origin`, the call
      * as the program holds it, a query with its answer.
      */
    private def robotCall(call: BeFunctionCall, origin: BeFunctionCall, state: State): (Value, State) = {
      import RobotFunctionality.Kind
      val operation = RobotFunctionality.operation(call.signature).get

      def recorded(command: RobotCommand, world: RobotWorld) = recordModule(ModuleCommand.Robot(command), _.isInstanceOf[ModuleCommand.Robot], origin,
        state.copy(robot = Some(world)))

      state.robot match {
        case None => (Value.Nothing, state.copy(status = ExecutionOutcome.Failed(RobotWorld.noWorld)))
        case Some(world) => operation.kind match {
          case Kind.Does(action) => world.apply(action) match {
            case Left(reason) => (Value.Nothing, state.copy(status = ExecutionOutcome.Failed(reason)))
            case Right(next) => (Value.Nothing, recorded(RobotCommand(operation.canonical), next))
          }
          case Kind.Asks(query) =>
            val answer = world.answer(query)
            (truth(answer), recorded(RobotCommand(operation.canonical, Some(answer)), world))
        }
      }
    }

    /** Reads the next line of the input after writing the prompt of `call` (its argument resolved), recorded with
      * `origin`, the call as the program holds it; past the last line the run fails, as Python's `input` does.
      */
    private def readLine(call: BeFunctionCall, origin: BeFunctionCall, state: State): (Value, State) = {
      val prompt = call.arguments.map(shownText(_, state)).mkString
      val prompted = if prompt.isEmpty then state
      else state.copy(recorded = state.recorded :+ ModuleCommand.System(SystemCommand.PrintToOut(prompt)), origins = state.origins :+ origin)
      inputs.line(state.linesRead) match {
        case Some(line) => (Value.Text(line), prompted.copy(linesRead = state.linesRead + 1))
        case None => (Value.Nothing, prompted.copy(status = ExecutionOutcome.Failed(ModuleInputs.endOfInput)))
      }
    }

    /** Where the turtle is after the drawing commands recorded so far, as a query reports it. */
    private def turtleCoordinate(query: TurtleQuery, state: State): Double = {
      val turtle = TurtlePathBuilder(Point(0.0, 0.0), state.recorded.toList.collect { case ModuleCommand.Turtle(command) => command })
      query match {
        case TurtleQuery.X => turtle.getX()
        case TurtleQuery.Y => turtle.getY()
      }
    }

    /** Runs one of the program's own functions on argument values; returns what it returned. */
    private def invoke(definition: BeDefineFunction, arguments: List[Value], state: State): (Value, State) =
      if state.callDepth >= limits.maxCallDepth then (Value.Num(0.0), state.copy(status = ExecutionOutcome.LimitExceeded))
      else {
        val bound = definition.signature.inputs.zip(arguments).map((parameter, value) => SnapControlFlow.variableName(parameter) -> value).toMap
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
      if state.status != ExecutionOutcome.Completed then (expression, state)
      else expression match {
        case call: BeFunctionCall if call.arguments.size == 2 && call.operatorSymbol.exists(Set("and", "or")) =>
          val isAnd = call.operatorSymbol.contains("and")
          val (left, afterLeft) = resolveCalls(call.arguments.head, state.observeCall(call.signature))
          val leftTrue = evalBool(left, afterLeft)
          if leftTrue != isAnd then (literal(truth(leftTrue), BeDataType.Boolean), afterLeft)
          else {
            val (right, afterRight) = resolveCalls(call.arguments(1), afterLeft)
            (literal(truth(evalBool(right, afterRight)), BeDataType.Boolean), afterRight)
          }
        case call: BeFunctionCall if BeModules.Arduino.owns(call.signature) =>
          val (resolved, evaluated) = resolveArguments(call, state)
          val (value, after) = arduinoCall(resolved, call, evaluated.observeCall(call.signature))
          (literal(value, BeDataType.Int), after)
        case call: BeFunctionCall if BeModules.Robot.owns(call.signature) =>
          val (resolved, evaluated) = resolveArguments(call, state)
          val (value, after) = robotCall(resolved, call, evaluated.observeCall(call.signature))
          (literal(value, BeDataType.Boolean), after)
        case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.ReadLine) =>
          val (resolved, evaluated) = resolveArguments(call, state)
          val (value, after) = readLine(resolved, call, evaluated.observeCall(call.signature))
          (literal(value, BeDataType.String), after)
        case call: BeFunctionCall if TurtleOperations.queryOf(call.signature).nonEmpty =>
          (literal(Value.Num(turtleCoordinate(TurtleOperations.queryOf(call.signature).get, state)), BeDataType.Numeric),
            state.observeCall(call.signature))
        case call: BeFunctionCall if isCollectionOperation(call.signature) =>
          val (value, after) = collectionOperation(call, state)
          (literal(value, call.staticInformationExpression.staticType), after)
        // The text of a part up to its end is computed once, though the end names it again.
        case call: BeFunctionCall if TextIntrinsics.isToEnd(call) =>
          val (resolved, evaluated) = resolveAll(call.arguments.take(2).toList, state.observeCall(call.signature))
          (TextIntrinsics.toEnd(resolved.head, resolved(1)), evaluated)
        case call: BeFunctionCall =>
          val (resolved, argumentsEvaluated) = resolveArguments(call, state)
          val evaluated = argumentsEvaluated.observeCall(call.signature)
          userDefinition(resolved, evaluated) match {
            case Some(definition) =>
              val (value, after) = invoke(definition, resolved.arguments.map(eval(_, evaluated)), evaluated)
              (literal(value, resolved.staticInformationExpression.staticType), after)
            case None => (resolved, evaluated)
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

  /** A text's characters, its code points as Python counts them (a loop over the text, `isalpha`). */
  private def characters(text: String): List[String] =
    Iterator.iterate(0)(i => i + Character.charCount(text.codePointAt(i))).takeWhile(_ < text.length)
      .map(i => String(Character.toChars(text.codePointAt(i)))).toList

  /** Unfinished or unsupported source stops the run rather than being skipped. */
  private def cannotRun(placeholder: BeSourcePlaceholder): Nothing =
    throw IllegalArgumentException(s"$stoppedAt${placeholder.originalSource.trim.linesIterator.nextOption().getOrElse("")}")

  /** Records a print: its arguments' text, separated by spaces and, unless it prints inline, ending the line; `origin`
    * is the call as the program holds it.
    */
  private def recordPrint(call: BeFunctionCall, origin: BeFunctionCall, state: State): State = {
    val intrinsic = call.signature.intrinsic.get
    val message = call.arguments.map(shownText(_, state)).mkString(" ") + (if SystemFunctionality.inline(intrinsic) then "" else "\n")
    val command = if SystemFunctionality.toErrorStream(intrinsic) then SystemCommand.PrintToErr(message)
    else SystemCommand.PrintToOut(message)
    state.copy(recorded = state.recorded :+ ModuleCommand.System(command), origins = state.origins :+ origin)
  }

  /** The program's own function `call` calls; objects' methods and constructors do not run here. */
  private def userDefinition(call: BeFunctionCall, state: State): Option[BeDefineFunction] = call.signature.kind match {
    case BeFunctionKind.Function(_) | BeFunctionKind.StaticMethod(_, _) => state.defs.get(call.signature.reference)
    case _ => None
  }

  /** `value` standing in an expression for what computed it; a number keeps whether it is floating-point or boolean. */
  private def literal(value: Value, dataType: BeDataType = BeDataType.AnyType): BeExpression = value match
    case Value.Nothing => BeUseValue(BeDataValueUnit(), None)
    case Value.Num(number) if dataType == BeDataType.Boolean => BeUseValue(BeDataValueLiteral(if number != 0 then "true" else "false"), None)
    case Value.Num(number) if dataType == BeDataType.Numeric && number.isFinite =>
      BeUseValue(BeDataValueLiteral(NumericLiteral.decimalText(number)), None)
    case Value.Num(number) if number == math.rint(number) && number.abs <= Int.MaxValue => BeUseValue(BeDataValueLiteral(text(value)), None)
    case Value.Num(number) => BeUseValue(BeDataValueLiteral(number.toString), None)
    case Value.Text(text) => BeUseValue(BeDataValueLiteral(StringLiteral.quote(text)), None)
    case Value.Ref(index) => BeUseValue(BeDataValueLiteral(collectionMarker + index), None)

  /** How a computed collection stands in its consumer's expression; no source literal starts with this. */
  private val collectionMarker = "\u0000list:"

  /** What `expression` computes, as `print` and `str` show it by its static type. */
  private def shownText(expression: BeExpression, state: State): String =
    display(eval(expression, state), expression.staticInformationExpression.staticType, state)

  /** A value of `dataType` as `print` shows it; collections show their items like Python (in insertion order), text
    * items quoted. Floating-point numbers (`Numeric`: Python's `float`, Java's `double`) show whole values with a
    * decimal point (`2.0`) as both languages do, in Python's notation (up to 10^16); others show them as integers.
    * Booleans show as Python's `True` and `False`, as the program runs as Python.
    */
  private def display(value: Value, dataType: BeDataType, state: State): String = value match
    case Value.Num(number) if dataType == BeDataType.Boolean => if number != 0 then "True" else "False"
    case Value.Num(number) if dataType == BeDataType.Numeric && number == math.rint(number) && number.abs < 1e16 =>
      (if number == 0 && 1 / number < 0 then "-" else "") + text(value) + ".0"
    case Value.Ref(index) => (state.collections(index), dataType) match {
      case (Stored.ListItems(items), ListType(item)) => items.map(shown(_, item, state)).mkString("[", ", ", "]")
      case (Stored.ListItems(items), _) => items.map(shown(_, AnyType, state)).mkString("[", ", ", "]")
      case (Stored.SetItems(items), _) if items.isEmpty => "set()"
      case (Stored.SetItems(items), SetType(item)) => items.map(shown(_, item, state)).mkString("{", ", ", "}")
      case (Stored.SetItems(items), _) => items.map(shown(_, AnyType, state)).mkString("{", ", ", "}")
      case (Stored.DictEntries(entries), types) =>
        val (keyType, valueType) = types match
          case DictType(key, value) => (key, value)
          case _ => (AnyType, AnyType)
        entries.map((key, value) => s"${shown(key, keyType, state)}: ${shown(value, valueType, state)}").mkString("{", ", ", "}")
    }
    case other => text(other)

  /** An item of `dataType` as a collection shows it: text quoted. */
  private def shown(item: Value, dataType: BeDataType, state: State): String = item match
    case Value.Text(text) => "'" + text + "'"
    case other => display(other, dataType, state)

  /** A method call on an object other than the turtle; the simulator runs only functions and turtle commands. */
  private def isObjectOperation(call: BeFunctionCall): Boolean =
    !call.signature.owner.isEmpty && !call.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod] &&
      !TurtleOperations.isTurtleMethod(call.signature)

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
      case call: BeFunctionCall if call.isOperator || call.signature.intrinsic.exists(numericResults) => Some(evalNumber(call, state))
      case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
      case _ => None

  private def stringArg(expression: BeExpression): Option[String] =
    expression match
      case BeUseValue(BeDataValueLiteral(value), _) if numericLiteral(value).isEmpty =>
        // Quoted text may stand with spaces around it; bare text keeps its spaces.
        Some(StringLiteral.content(if value.trim.headOption.exists(quote => quote == '"' || quote == '\'') then value.trim else value))
      case _ => None

  private def numericLiteral(value: String): Option[Double] =
    if value.exists(ch => ch.isDigit || ch == '.' || ch == '-') then value.trim.toDoubleOption else None

  private def eval(expression: BeExpression, state: State): Value =
    expression match
      case BeMemberAccess(_: BeClassReference, attribute) => state.env.getOrElse(staticKey(attribute), Value.Num(0.0))
      case _: BeObjectExpression => unsupportedObjectExecution()
      case call: BeFunctionCall if isObjectOperation(call) => unsupportedObjectExecution()
      case BeUseValue(BeDataValueUnit(), _) => Value.Nothing
      case BeUseValue(BeDataValueLiteral(value), _) if value.startsWith(collectionMarker) => Value.Ref(value.stripPrefix(collectionMarker).toInt)
      case BeUseValue(BeDataValueLiteral(value), _) =>
        value.trim.toDoubleOption.map(Value.Num(_))
          .orElse(stringArg(expression).filterNot(_ => isTruthy(value) || value.trim.equalsIgnoreCase("false")).map(Value.Text(_)))
          .getOrElse(Value.Num(if isTruthy(value) then 1.0 else 0.0))
      case BeUseValue(BeUseValueReference(variable), _) => state.env.getOrElse(SnapControlFlow.variableName(variable), Value.Num(0.0))
      case seq: BeSequence => seq.body.lastOption.map(eval(_, state)).getOrElse(Value.Num(0.0))
      case call: BeFunctionCall if call.isOperator => evalOperator(call, state)
      case placeholder: BeSourcePlaceholder => cannotRun(placeholder)
      case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.ToText) =>
        Value.Text(call.arguments.headOption.map(shownText(_, state)).getOrElse(""))
      case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.ToBoolean) =>
        truth(call.arguments.headOption.exists(evalBool(_, state)))
      case call: BeFunctionCall if TextIntrinsics.intrinsics.exists(call.signature.intrinsic.contains) =>
        val arguments = call.arguments.map(eval(_, state))
        lazy val receiver = text(arguments.head)
        call.signature.intrinsic.get match {
          case BeIntrinsic.TextLength => Value.Num(receiver.length.toDouble)
          case BeIntrinsic.TextLetter =>
            val index = fromEnd(number(arguments(1)), receiver.length)
            require(index == math.rint(index) && index >= 0 && index < receiver.length, "The text index is outside the text.")
            Value.Text(receiver.charAt(index.toInt).toString)
          case BeIntrinsic.TextSlice =>
            val (start, end) = (number(arguments(1)), number(arguments(2)))
            require(Seq(start, end).forall(bound => bound == math.rint(bound)) && 0 <= start && start <= end && end <= receiver.length,
              "The part's bounds are outside the text.")
            Value.Text(receiver.substring(start.toInt, end.toInt))
          case BeIntrinsic.TextUpper => Value.Text(receiver.toUpperCase)
          case BeIntrinsic.TextLower => Value.Text(receiver.toLowerCase)
          case BeIntrinsic.TextTrim => Value.Text(receiver.trim)
          case BeIntrinsic.TextContains => truth(receiver.contains(text(arguments(1))))
          case BeIntrinsic.TextCode =>
            require(receiver.codePointCount(0, receiver.length) == 1, "The text must be one character.")
            Value.Num(receiver.codePointAt(0).toDouble)
          case BeIntrinsic.TextFromCode =>
            val code = number(arguments.head)
            require(code == math.rint(code) && Character.isValidCodePoint(code.toInt), "The number is no character code.")
            Value.Text(String(Character.toChars(code.toInt)))
          case BeIntrinsic.TextIsLetters => truth(receiver.nonEmpty && characters(receiver).forall(c => Character.isLetter(c.codePointAt(0))))
          case other => throw IllegalArgumentException(s"Unresolved text operation: $other")
        }
      case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.Pi) => Value.Num(math.Pi)
      case call: BeFunctionCall if call.signature.intrinsic.exists(Set(BeIntrinsic.Random, BeIntrinsic.RandomInteger)) =>
        throw IllegalArgumentException("A random number cannot be computed in advance.")
      case call: BeFunctionCall if call.signature.intrinsic.exists(numericIntrinsics) =>
        val values = call.arguments.map(evalNumber(_, state))
        val value = values.headOption.getOrElse(0.0)
        Value.Num(call.signature.intrinsic.get match
          case BeIntrinsic.ToInteger => if value < 0 then math.ceil(value) else math.floor(value)
          case BeIntrinsic.Absolute => math.abs(value)
          case BeIntrinsic.Maximum => values.max
          case BeIntrinsic.Minimum => values.min
          case BeIntrinsic.SquareRoot => math.sqrt(value)
          case BeIntrinsic.RoundHalfUp => math.floor(value + 0.5)
          case _ => value)
      case _ => Value.Num(0.0)

  /** Text that spells a number counts as that number, as in Snap; other text cannot be computed with. */
  private def number(value: Value): Double = value match
    case Value.Num(number) => number
    case Value.Text(text) => text.trim.toDoubleOption.getOrElse(throw IllegalArgumentException(s"The text \"$text\" is not a number."))
    case Value.Ref(_) => throw IllegalArgumentException("A list, set or dictionary is not a number.")
    case Value.Nothing => throw IllegalArgumentException("None is not a number.")

  private def text(value: Value): String = value match
    case Value.Text(text) => text
    case Value.Num(number) => NumberText(number)
    case Value.Ref(_) => "collection"
    case Value.Nothing => "None"

  private def evalNumber(expression: BeExpression, state: State): Double = number(eval(expression, state))

  /** Built-ins whose numeric result the interpreter computes; `int` truncates towards zero. */
  private val numericIntrinsics: Set[BeIntrinsic] =
    Set(BeIntrinsic.ToInteger, BeIntrinsic.ToNumber, BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum, BeIntrinsic.SquareRoot, BeIntrinsic.RoundHalfUp)

  private val numericResults: Set[BeIntrinsic] = numericIntrinsics ++
    Set(BeIntrinsic.TextLength, BeIntrinsic.Pi, BeIntrinsic.Random, BeIntrinsic.RandomInteger)

  private def evalOperator(call: BeFunctionCall, state: State): Value = {
    val op = call.signature.universalName
    val values = call.arguments.map(eval(_, state))

    def isText = values.exists(_.isInstanceOf[Value.Text])

    op match
      case "*" if isText =>
        val (content, count) = if values.head.isInstanceOf[Value.Text] then (text(values.head), number(values(1))) else (text(values(1)), number(values.head))
        require(count == math.rint(count), "Text repetition needs a whole count.")
        require(content.length.toDouble * count.max(0) <= maxListItems, "The repeated text is too large.")
        Value.Text(content * count.toInt.max(0))
      case "<" if isText => truth(chained(values.map(text))(_ < _))
      case "<=" if isText => truth(chained(values.map(text))(_ <= _))
      case ">" if isText => truth(chained(values.map(text))(_ > _))
      case ">=" if isText => truth(chained(values.map(text))(_ >= _))
      case "+" if isText => Value.Text(values.zip(call.arguments).map((value, argument) => display(value, argument.staticInformationExpression.staticType, state)).mkString)
      case "is" => truth(values.head == values(1))
      case "is not" => truth(values.head != values(1))
      case "==" if isText || values.contains(Value.Nothing) => truth(chained(values)(_ == _))
      case "!=" if isText || values.contains(Value.Nothing) => truth(values.size >= 2 && values.head != values(1))
      case "and" => truth(values.forall(truthy))
      case "or" => truth(values.exists(truthy))
      case "not" => truth(!values.headOption.exists(truthy))
      case "&" | "|" | "^" | "<<" | ">>" | "~" => Value.Num(bitwise(op, values.map(number)).toDouble)
      case _ => Value.Num(arithmetic(op, values.map(number)))
  }

  /** Whole numbers the runtime's `Double`s hold exactly. */
  private val exactWhole = 1L << 53

  /** The bitwise operators on whole numbers, as Python computes them on its unbounded integers: `&`, `|`, `^` and `~` on
    * two's complement, `>>` shifting with the sign (floor division by a power of two), `<<` multiplying by one. Other
    * numbers, negative shift counts and results beyond what the runtime holds exactly stop the run. Java's `int` agrees
    * within its range and for shift counts below 32 (it wraps and masks counts: an overflow the shared numbers do not keep).
    */
  private def bitwise(op: String, args: List[Double]): Long = {
    val whole = args.map { value =>
      if value != math.rint(value) || value.abs > exactWhole then
        throw IllegalArgumentException(s"The operator $op computes with whole numbers, not ${text(Value.Num(value))}.")
      value.toLong
    }

    def shift(count: Long): Int = {
      if count < 0 then throw IllegalArgumentException(s"The operator $op cannot shift by a negative count ($count).")
      count.min(63).toInt
    }

    val result = (op, whole) match {
      case ("&", List(a, b)) => a & b
      case ("|", List(a, b)) => a | b
      case ("^", List(a, b)) => a ^ b
      case ("~", List(a)) => ~a
      case (">>", List(a, b)) => a >> shift(b)
      case ("<<", List(a, b)) =>
        val count = shift(b)
        if a != 0 && (count >= 54 || (a << count >> count) != a) then
          throw ArithmeticException(s"$a << $b is too large for the shared numbers.")
        a << count
      case _ => throw IllegalArgumentException(s"The operator $op takes ${if op == "~" then "one value" else "two values"}.")
    }
    if result.abs > exactWhole then throw ArithmeticException(s"The result of $op is too large for the shared numbers.")
    result
  }

  /** Booleans are the numbers 1 and 0. */
  private def indicator(condition: Boolean): Double = if condition then 1.0 else 0.0

  private def truth(condition: Boolean): Value = Value.Num(indicator(condition))

  private def truthy(value: Value): Boolean = value match
    case Value.Num(number) => number != 0
    case Value.Text(text) => text.nonEmpty
    case Value.Ref(_) => true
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
