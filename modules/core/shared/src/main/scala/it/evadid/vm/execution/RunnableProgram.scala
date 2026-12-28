package it.evadid.vm.execution

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.analysis.ReadingDiagnostics
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.conversion.layer.{SourceIdentity, StructurePath}
import it.evadid.vm.conversion.{ExecutionModule, ExecutionRecording, MainEntry, ProgrammingStateConverter, ReadState, UnitTestModule}
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateSnapStructured, ProgrammingStateTextBased}
import it.evadid.vm.state.snap.SnapBlockMarks

import java.time.Instant
import scala.util.control.NonFatal

/** A program prepared to run from `entry`, for every engine: the one place that decides what runs. A startup run starts
  * at the main method the entry names, by default the program's first one when the program does not call it
  * ([[MainEntry.called]]), which the run then calls. Each form is a `Left` with the reason where it is unavailable.
  *
  *   - [[expression]]: the shared tree the static interpreter runs ([[ProgrammingStateConverter.withEntry]]).
  *   - [[python]]: the Python a console run in Pyodide executes: Python as written (calling its main method after the
  *     module code when that does not, [[MainEntry.calledAfter]]), other programs as the Python their tree prints, each
  *     part Python cannot run raising where a run reaches it. Its calls are the program's own, which the console traces.
  *   - [[testModule]]: the Python a unit test runs against: Python as written, or with `shared` the module printed from
  *     the tree with its functions at module level and its startup as a function of its own
  *     ([[TestModule.startup]]), so that a test calls functions by the names they have there; and the same for each of
  *     its main methods ([[TestModule.mains]]), which a test starts by name.
  */
final case class RunnableProgram private(state: ProgrammingState, entry: ProgramEntry, main: Option[StructurePath],
    chosen: Option[StructurePath]) {
  /** The request `request` as a run of this program records it, with the resolved [[entry]]. */
  def request(request: ProgramRunRequest): ProgramRunRequest = request.copy(entry = entry)

  /** What a run's log starts with, logged `at`: with several main methods (Java classes holding a `main`), a warning
    * naming the one that ran.
    */
  def startNotes(at: Instant): Vector[ProgramLogEvent] = (ProgramAnalysis.mainsOf(state), entry) match {
    case (mains, ProgramEntry.Startup(Some(ran))) if mains.size > 1 => Vector(ProgramLogEvent(at, ProgramLogEntry.Warning(
      s"Several main methods were found (in ${mains.map(_.owner.label).mkString(", ")}); only ${StructurePath(ran.definitions.dropRight(1)).label}.main was run.\n")))
    case _ => Vector.empty
  }

  private def single: Option[ProgrammingStateTextBased.SingleModule] = RunnableProgram.single(state)

  private def writtenPython: Option[String] = RunnableProgram.writtenPython(state)

  /** The program read once ([[ProgrammingStateConverter.reading]]): [[expression]], [[sites]] and the tree tests run
    * derive from this one reading, as the sites name the nodes of the tree it read ([[ReadState]]).
    */
  private lazy val reading: Either[String, ReadState] = ProgrammingStateConverter.reading(state).toEither.left.map(RunnableProgram.reason)

  lazy val expression: Either[String, ProgrammingStateBeExpression] =
    reading.flatMap(read => main.fold(Right(read.program))(path => ProgrammingStateConverter.withEntry(read, path).toEither.left.map(RunnableProgram.reason)))

  /** The code a run from [[entry]] reaches ([[BeProgram.Reach]]): from the start, the startup and the functions it
    * calls; from a call, its function and the functions that calls, none where the program does not define it.
    */
  lazy val reach: Either[String, BeProgram.Reach] = expression.map { program =>
    entry match {
      case _: ProgramEntry.Startup => BeProgram.Reach.fromStart(program.expression)
      case ProgramEntry.Call(function, arguments) =>
        val definitions = program.expression.subtree.collect { case definition: BeDefineFunction => definition }
        function.definitionIn(definitions, arguments.size).fold(BeProgram.Reach(startup = false, Set.empty))(
          BeProgram.Reach.fromCall(program.expression, _))
    }
  }

  /** The place in the learner's code of each call of [[expression]] that has one ([[ProgramLogEntry.Module]]'s site):
    * the line a call starts on in a Java or Python text (the source origins of the [[reading]] its tree comes from), the
    * number of its block in a marked Snap project ([[SnapBlockMarks]]); none for a tree.
    */
  lazy val sites: Map[SourceIdentity[BeExpression], Int] = state match {
    case _: ProgrammingStateTextBased => reading.toOption.flatMap(_.reading)
      .fold(Map.empty)(_.sourceOrigins.view.mapValues(_.span.startLine).toMap)
    case _: ProgrammingStateSnapStructured => expression.fold(_ => Map.empty, program => SnapBlockMarks.numbered(program.expression))
    case _ => Map.empty
  }

  lazy val python: Either[String, String] = entry match {
    case _: ProgramEntry.Call => Left("A console run starts at the program's start, not at a call.")
    case _: ProgramEntry.Startup => (single, writtenPython) match {
      // Python as written does not start where it cannot be read; any other program runs up to such a part (D7).
      case (Some(only), Some(_)) if ReadingDiagnostics.of(only, Set.empty).exists(_.kind == DiagnosticKind.Unreadable) =>
        Left("Python that cannot be read does not run.")
      case (Some(only), Some(text)) => main.fold(Right(text)) { path =>
        ProgrammingStateConverter.mainEntries(only.state).toEither.left.map(RunnableProgram.reason).flatMap(mains =>
          mains.find(_.path == path).map(_.calledAfter(text)).toRight(s"The program has no main method ${path.label}."))
      }
      case _ => expression.flatMap(program => ProgrammingStateConverter.runnableModule(program).toEither.left.map(RunnableProgram.reason))
    }
  }

  /** What a console run in Pyodide executes: [[python]] as execution Python, whose module calls go to the recording
    * stubs ([[ProgrammingStateConverter.executionModule]]).
    */
  lazy val execution: Either[String, ExecutionModule] = python.flatMap { text =>
    if writtenPython.isDefined then ProgrammingStateConverter.executionModule(text).toEither.left.map(RunnableProgram.reason)
    else expression.flatMap(program => ProgrammingStateConverter.executionModule(program).toEither.left.map(RunnableProgram.reason))
  }

  /** The program's shared tree as read, without starting it at a main method: tests run the whole program. */
  private lazy val read: Either[String, BeExpression] = reading.map(_.program.expression)

  /** The module a unit test runs against ([[RunnableProgram]]): Python of one module as written, unless `shared`; Java
    * and programs of several modules in the shared layout, the shared semantics of every language; Snap and trees
    * printed as they are, within the subset tests run.
    */
  def testModule(shared: Boolean): Either[String, RunnableProgram.TestModule] = started(shared).map { module =>
    val mains = ProgramAnalysis.mainsOf(state).flatMap { entry =>
      val started = if writtenPython.isDefined && !shared then writtenPython.map(text => RunnableProgram.TestModule(entry.calledAfter(text)))
        else if ProgramAnalysis.mainsOf(state).headOption.contains(entry) then Some(module)
        else RunnableProgram.of(state, ProgramEntry.Startup(Some(entry.path))).started(shared).toOption
      started.map(found => entry.name -> RunnableProgram.TestMain(entry.path, found.source, found.shared.map(_.startup)))
    }
    module.copy(mains = mains.toMap)
  }

  /** The module of a test's run from this program's start, at its [[chosen]] main method if any. */
  private def started(shared: Boolean): Either[String, RunnableProgram.TestModule] = {
    val tree = chosen.fold(read)(_ => expression.map(_.expression))
    try (state, writtenPython) match {
      case (_, _) if shared => tree.flatMap(RunnableProgram.sharedModule)
      case (_, Some(text)) => Right(RunnableProgram.TestModule(text))
      case (_: ProgrammingStateTextBased, None) => tree.flatMap(RunnableProgram.sharedModule)
      case _ => tree.flatMap(RunnableProgram.printed)
    } catch {
      case NonFatal(_) => Left(RunnableProgram.notConvertible)
    }
  }
}

object RunnableProgram {
  /** Whether `state` runs as the text the student wrote ([[writtenPython]]); every other program runs as the Python its
    * tree prints. The one place that decides it.
    */
  def runsAsWritten(state: ProgrammingState): Boolean = writtenPython(state).isDefined

  /** The text `state` runs as written: Python of one module, the language Pyodide runs. A pseudo answer counts as its
    * conversion ([[ProgrammingState.readable]]).
    */
  def writtenPython(state: ProgrammingState): Option[String] = single(ProgrammingState.readable(state)).filter(_.associatedLanguage == Python).map(_.text)

  /** The program's one text, if it has exactly one. */
  private def single(state: ProgrammingState): Option[ProgrammingStateTextBased.SingleModule] = state match {
    case value: ProgrammingStateTextBased => value.singleModules match {
      case Vector(only) => Some(only)
      case _ => None
    }
    case _ => None
  }

  /** `state` (a pseudo answer's conversion) prepared to run from `entry`. The prepared program's [[RunnableProgram.entry]]
    * is the entry resolved: a startup run names the main method it runs, the program's first by default
    * ([[ProgramAnalysis.startMain]]), none only for a program without one. The one place that resolves an entry.
    */
  def of(state: ProgrammingState, entry: ProgramEntry = ProgramEntry.start): RunnableProgram = {
    val readable = ProgrammingState.readable(state)
    val first = ProgramAnalysis.mainsOf(readable).headOption
    // A run from the first main, and a call, run the program as it starts itself: its first main is called only when
    // the program does not call it.
    val started = first.filterNot(_.called).map(_.path)
    val (resolved, main, chosen) = entry match {
      case ProgramEntry.Startup(Some(requested)) if !first.exists(_.path == requested) => (entry, Some(requested), Some(requested))
      case ProgramEntry.Startup(_) => (ProgramEntry.Startup(first.map(_.path)), started, None)
      case call: ProgramEntry.Call => (call, started, None)
    }
    RunnableProgram(readable, resolved, main, chosen)
  }

  /** The Python a unit test runs against ([[RunnableProgram.testModule]]): `source`, and for the shared module its
    * startup function and the Python names of its functions, which a test calls; `mains`: the program run from each of
    * its main methods by name ([[MainEntry.name]]), which `run_program(main=…)` starts.
    */
  final case class TestModule(source: String, shared: Option[SharedModule] = None, mains: Map[String, TestMain] = Map.empty,
      prelude: String = RunnableProgram.writtenPrelude) {
    /** Whether the module is Python as written, whose lines are the student's. */
    def asWritten: Boolean = prelude == RunnableProgram.writtenPrelude
  }

  /** The program run from main method `path`: its `source`, and for the shared module the startup function that runs it. */
  final case class TestMain(path: StructurePath, source: String, startup: Option[String])

  final case class SharedModule(startup: String, functions: Set[String])

  private val notConvertible = "This program cannot be converted for unit-test execution."

  private def reason(error: Throwable): String = Option(error.getMessage).filter(_.nonEmpty).getOrElse(error.getClass.getSimpleName)

  /** The prelude of a test module of Python as written, which calls the stubs as `turtle` and globals. */
  lazy val writtenPrelude: String = ExecutionRecording.prelude(globals = true)

  /** The prelude of a converted program's test module: its calls go to the stubs already. */
  private lazy val convertedPrelude = ExecutionRecording.prelude(globals = false)

  private def printed(expression: BeExpression): Either[String, TestModule] =
    UnitTestModule.printed(expression).map(TestModule(_, prelude = convertedPrelude))

  private def sharedModule(expression: BeExpression): Either[String, TestModule] = UnitTestModule.shared(expression)
    .map((source, startup, functions) => TestModule(source, Some(SharedModule(startup, functions)), prelude = convertedPrelude))
}
