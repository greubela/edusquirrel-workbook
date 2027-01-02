package it.evadid.vm.execution

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeFunctionWithBody, BeFunctionKind}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingState
import upickle.default.{ReadWriter, readwriter}
import upickle.implicits.key

/** Where a run of a program starts, whatever engine runs it: the static interpreter, Pyodide, or a unit test's
  * `run_program()` and `run_function(name, arguments)`, which the test harness reports as entries.
  */
enum ProgramEntry derives ReadWriter {
  /** The program from its start: at its main method `main`, by default its first ([[RunnableProgram.of]]). */
  @key("Startup")
  case Startup(main: Option[StructurePath] = None)
  /** A call of the program's function `function` with `arguments`, after the program's definitions; the startup code
    * does not run ([[RunnableProgram]]).
    */
  @key("Call")
  case Call(function: FunctionReference, arguments: Seq[ProgramValue] = Nil)

  /** The entry as a reader sees it: a call as written, e.g. `polygon(7, 40)`, a chosen main method by its name; the
    * program's own start has none.
    */
  def written: Option[String] = this match {
    case Startup(main) => main.map(_.label)
    case Call(function, arguments) => Some(arguments.map(_.written).mkString(s"${function.name}(", ", ", ")"))
  }
}

object ProgramEntry {
  /** The program's own start. */
  val start: ProgramEntry = Startup()

  /** A call of the function named `function`. */
  def call(function: String, arguments: ProgramValue*): Call = Call(FunctionReference(function), arguments)
}

/** A function of a program by the name the program gives it. Of overloads, a call runs the one taking as many
  * parameters as it passes values. The program's functions are those of its module and the static methods of its
  * classes; neither a method of objects, which a call from outside has none of, nor a function inside another.
  */
final case class FunctionReference(name: String) {
  require(name != null && name.nonEmpty && name.length <= 256 && name == name.trim, "Invalid function name.")

  /** The name as the shared BeExpression compares names ([[BeEntityName.universalInterpretation]]). */
  def universalName: String = BeEntityName.fromCodeString(name).universalInterpretation()

  /** The function of `program` a call passing `arity` values runs: of overloads the one taking as many parameters, of
    * those the last, which replaces the ones before it; else the first of this name, which the call then passes the
    * wrong number of values.
    */
  def definitionIn(program: BeExpression, arity: Int): Option[BeFunctionWithBody] = {
    val named = FunctionReference.functions(program).filter(_.signature.universalName == universalName)
    named.findLast(_.signature.inputs.size == arity).orElse(named.headOption)
  }
}

object FunctionReference {
  /** The functions a call can start at, in source order. */
  private def functions(program: BeExpression): Seq[BeFunctionWithBody] = program match {
    case start: BeStartProgram => start.startSequence.toList.flatMap(functions)
    case sequence: BeSequence => sequence.body.flatMap(functions)
    case owner: BeDefineClass => owner.methods.collect { case method: BeFunctionWithBody if method.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod] => method }
    case function: BeFunctionWithBody => List(function)
    case _ => Nil
  }

  /** Saved as its name. */
  given ReadWriter[FunctionReference] = readwriter[String].bimap(_.name, FunctionReference(_))
}

/** A value a run passes to the function it calls ([[ProgramEntry.Call]]). Each engine supports what it can represent
  * and refuses the rest with a reason: the interpreter takes numbers (booleans as 1 and 0) and number lists.
  */
enum ProgramValue derives ReadWriter {
  @key("Bool")
  case Bool(value: Boolean)
  /** A whole number of at most 256 bits. */
  @key("Integer")
  case Integer(value: BigInt)
  /** A finite number. */
  @key("Number")
  case Number(value: Double)
  /** A list of whole numbers the call receives as a new list, which it may change (a sudoku is the list of its 81
    * cells, row by row).
    */
  @key("NumberList")
  case NumberList(values: Seq[Int])

  /** The value as a call writes it ([[ProgramEntry.written]]). */
  def written: String = this match {
    case Bool(value) => value.toString
    case Integer(value) => value.toString
    case Number(value) => value.toString
    case NumberList(values) => values.mkString("[", ", ", "]")
  }
}

object ProgramValue {
  /** Whether `value` is one a run can pass: an integer of at most 256 bits, a finite number. */
  def valid(value: ProgramValue): Boolean = value match {
    case Integer(number) => number != null && number.abs.bitLength <= 256
    case Number(number) => number.isFinite
    case NumberList(values) => values != null
    case Bool(_) => true
    case null => false
  }
}

/** What a run of a program asks for, whatever engine runs it: where it starts, within which limits, which
  * states of the program's variables it records (`recording`, [[ProgramRecording]]), whether it traces the calls of the program's own functions (`recordCalls`, for the console, which shows
  * them; such a run stops after `limits.maxCalls` of them; the static interpreter traces none, so its runs ignore it)
  * and what the reads of predefined modules answer (`inputs`, an Arduino pin's values in a unit test). `engine` says how
  * it runs ([[ProgramEngine]]), and `observe` that the run must give what only the interpreter observes
  * ([[RunObservations]], for data and usage graders), which Pyodide cannot; `stop` how it ends besides completing,
  * which decides where Pyodide runs it ([[ProgramStop]]). With a `randomSeed` the random numbers are the same in each run
  * of an engine, so that a program run again reaches the same state; the interpreter's are also without one, so that a preview keeps still. All that ask for the same run share it
  * ([[it.evadid.workbook.abstractions.annotation.AnnotationRequest.Run]]).
  */
final case class ProgramRunRequest(entry: ProgramEntry = ProgramEntry.start, limits: ExecutionLimits = ExecutionLimits(),
    recording: ProgramRecording = ProgramRecording.Log, recordCalls: Boolean = false, engine: ProgramEngine = ProgramEngine.Static,
    observe: Boolean = false, inputs: ModuleInputs = ModuleInputs.none, stop: ProgramStop = ProgramStop.Manual,
    randomSeed: Option[Int] = None) derives ReadWriter {
  /** This request as a run of `state` records it: its entry resolved ([[RunnableProgram.of]]), so that equal runs have
    * equal requests.
    */
  def resolved(state: ProgrammingState): ProgramRunRequest = RunnableProgram.of(state, entry).request(this)
}

object ProgramRunRequest {
  /** The run a grader judges from `entry` by what it draws or calls, and a sample solution's that it compares with: in
    * Pyodide where it can ([[ProgramEngine.PyodideOrStatic]]), bounded by its limits on
    * the shared worker ([[ProgramStop.Limits]], [[ExecutionLimits.shared]]). Graders that read observations run on the
    * interpreter anyway and ask for their own runs.
    */
  def graded(entry: ProgramEntry = ProgramEntry.start, lines: Seq[String] = Nil): ProgramRunRequest =
    ProgramRunRequest(entry, ExecutionLimits.shared, engine = ProgramEngine.PyodideOrStatic, inputs = ModuleInputs(lines = lines.toVector),
      stop = ProgramStop.Limits)
}
