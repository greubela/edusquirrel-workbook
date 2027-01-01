package it.evadid.vm.execution

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.layer.{SourceIdentity, StructurePath}
import it.evadid.vm.conversion.{CallDefinitions, ExecutionModule, ExecutionRecording, MainEntry, ProgrammingStateConverter, ReadState, UnitTestModule}
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateSnapStructured, ProgrammingStateTextBased}
import it.evadid.vm.state.snap.SnapBlockMarks
import it.evadid.vm.execution.python.PythonRuntime

import java.time.Instant
import scala.util.control.NonFatal

/** A program prepared to run from `entry`, for every engine: the one place that decides what runs. A startup run starts
  * at the main method the entry names, by default the program's first one when the program does not call it
  * ([[MainEntry.called]]), which the run then calls. A call runs the program's definitions without its startup code
  * ([[CallDefinitions]]), then its function. Each form is a `Left` with the reason where it is unavailable.
  *
  *   - [[expression]]: the shared tree the static interpreter runs ([[ProgrammingStateConverter.withEntry]]).
  *   - [[python]]: the Python a console run in Pyodide executes: Python as written, its files in the order the program
  *     runs them ([[writtenPython]], calling its main method after the last file when the program does not,
  *     [[MainEntry.calledAfter]]), other programs as one file of the Python their tree prints, each part Python cannot
  *     run raising where a run reaches it. Its calls are the program's own, which the console traces.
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
  def startNotes(at: Instant): Vector[ProgramLogEvent] = (RunnableProgram.mainsOf(state), entry) match {
    case (mains, ProgramEntry.Startup(Some(ran))) if mains.size > 1 => Vector(ProgramLogEvent(at, ProgramLogEntry.Warning(
      s"Several main methods were found (in ${mains.map(_.owner.label).mkString(", ")}); only ${StructurePath(ran.definitions.dropRight(1)).label}.main was run.\n")))
    case _ => Vector.empty
  }

  /** Python as written that a call runs: its definitions, in the program's lines ([[CallDefinitions.written]]). */
  private lazy val writtenDefinitions: Option[ProgrammingStateTextBased] = entry match {
    case _: ProgramEntry.Call => RunnableProgram.pythonModules(state).flatMap(CallDefinitions.written)
    case _: ProgramEntry.Startup => None
  }

  /** The program a run from [[entry]] reads: [[state]], or what a call keeps of its text. */
  private lazy val source: ProgrammingState = writtenDefinitions.getOrElse(state)

  private lazy val writtenPython: Option[Vector[ProgramFile]] = RunnableProgram.writtenPython(source)

  /** The program read once ([[ProgrammingStateConverter.reading]]): [[expression]], [[sites]] and the tree tests run
    * derive from this one reading, as the sites name the nodes of the tree it read ([[ReadState]]).
    */
  private lazy val reading: Either[String, ReadState] = ProgrammingStateConverter.reading(source).toEither.left.map(RunnableProgram.reason)

  lazy val expression: Either[String, ProgrammingStateBeExpression] = reading.flatMap { read =>
    entry match {
      case _: ProgramEntry.Call => Right(if writtenDefinitions.isDefined then read.program else CallDefinitions.program(read.program))
      case _: ProgramEntry.Startup => main.fold(Right(read.program))(path => ProgrammingStateConverter.withEntry(read, path).toEither.left.map(RunnableProgram.reason))
    }
  }

  /** [[expression]] as Python is printed from it. */
  private lazy val printedExpression: Either[String, ProgrammingStateBeExpression] = entry match {
    case _: ProgramEntry.Call => expression.map(CallDefinitions.printed)
    case _: ProgramEntry.Startup => expression
  }

  /** The code a run from [[entry]] reaches ([[BeProgram.Reach]]): from the start, the startup and the functions it
    * calls; from a call, its function and the functions that calls, none where the program does not define it.
    */
  lazy val reach: Either[String, BeProgram.Reach] = expression.map { program =>
    entry match {
      case _: ProgramEntry.Startup => BeProgram.Reach.fromStart(program.expression)
      case ProgramEntry.Call(function, arguments) =>
        function.definitionIn(program.expression, arguments.size).fold(BeProgram.Reach(startup = false, Set.empty))(
          BeProgram.Reach.fromCall(program.expression, _))
    }
  }

  /** The place in the learner's code of each call of [[expression]] that has one ([[ProgramLogEntry.Module]]'s site):
    * the line a call starts on in a module of a Java or Python text (the source origins of the [[reading]] its tree
    * comes from), the number of its block in a marked Snap project ([[SnapBlockMarks]]); none for a tree.
    */
  lazy val sites: Map[SourceIdentity[BeExpression], ProgramLine] = state match {
    case _: ProgrammingStateTextBased => reading.toOption.flatMap(_.reading)
      .fold(Map.empty)(_.sourceOrigins.view.mapValues(location => ProgramLine(location.module.name, location.span.startLine)).toMap)
    case _: ProgrammingStateSnapStructured => expression.fold(_ => Map.empty, program =>
      SnapBlockMarks.numbered(program.expression).view.mapValues(ProgramLine(ProgramLine.snapProject, _)).toMap)
    case _ => Map.empty
  }

  lazy val python: Either[String, Vector[ProgramFile]] = writtenPython match {
    // Python as written does not start where it cannot be read; any other program runs up to such a part (D7).
    case Some(_) if unreadable => Left("Python that cannot be read does not run.")
    case Some(files) => main.fold(Right(files)) { path =>
      RunnableProgram.mainsOf(state).find(_.path == path).map(RunnableProgram.calling(files, _))
        .toRight(s"The program has no main method ${path.label}.")
    }
    case None => printedExpression.flatMap(program => ProgrammingStateConverter.runnableModule(program).toEither.left.map(RunnableProgram.reason))
      .map(text => Vector(ProgramFile(PythonRuntime.programFile, text)))
  }

  /** The call a run of [[python]] ends with, if it starts at one: its function by the name that Python calls it. */
  lazy val pythonCall: Either[String, Option[ProgramEntry.Call]] = entry match {
    case _: ProgramEntry.Startup => Right(None)
    case ProgramEntry.Call(function, arguments) => expression.flatMap(program =>
      CallDefinitions.called(function, arguments.size, program.expression, written = writtenPython.isDefined)
        .map(name => Some(new ProgramEntry.Call(FunctionReference(name), arguments))).toRight(s"The program does not define ${function.name}."))
  }

  /** Whether reading keeps a part of a module of the program's text unreadable ([[ProgrammingStateConverter.unsupported]]). */
  private def unreadable: Boolean = state match {
    case text: ProgrammingStateTextBased => text.singleModules.exists(module => ProgrammingStateConverter.unsupported(module.state).exists(_.kind == DiagnosticKind.Unreadable))
    case _ => false
  }

  /** What a console run in Pyodide executes: [[python]] as execution Python, whose module calls go to the recording
    * stubs ([[ProgrammingStateConverter.executionModule]]).
    */
  lazy val execution: Either[String, ExecutionModule] = python.flatMap { files =>
    if writtenPython.isDefined then ProgrammingStateConverter.executionModule(files).toEither.left.map(RunnableProgram.reason)
    else printedExpression.flatMap(program => ProgrammingStateConverter.executionModule(program).toEither.left.map(RunnableProgram.reason))
  }

  /** The program's shared tree as read, without starting it at a main method: tests run the whole program. */
  private lazy val read: Either[String, BeExpression] = reading.map(_.program.expression)

  /** The module a unit test runs against ([[RunnableProgram]]): Python as written ([[writtenPython]]), unless `shared`;
    * Java and programs of several languages in the shared layout, the shared semantics of every language; Snap and
    * trees printed as they are, within the subset tests run.
    */
  def testModule(shared: Boolean): Either[String, RunnableProgram.TestModule] = started(shared).map { module =>
    val mains = RunnableProgram.mainsOf(state).flatMap { entry =>
      val started = if writtenPython.isDefined && !shared then writtenPython.map(files => RunnableProgram.TestModule(RunnableProgram.calling(files, entry)))
        else if RunnableProgram.mainsOf(state).headOption.contains(entry) then Some(module)
        else RunnableProgram.of(state, ProgramEntry.Startup(Some(entry.path))).started(shared).toOption
      started.map(found => entry.name -> RunnableProgram.TestMain(entry.path, found.files, found.shared.map(_.startup)))
    }
    module.copy(mains = mains.toMap)
  }

  /** The module of a test's run from this program's start, at its [[chosen]] main method if any. */
  private def started(shared: Boolean): Either[String, RunnableProgram.TestModule] = {
    val tree = chosen.fold(read)(_ => expression.map(_.expression))
    try (state, writtenPython) match {
      case (_, _) if shared => tree.flatMap(RunnableProgram.sharedModule)
      case (_, Some(files)) => Right(RunnableProgram.TestModule(files))
      case (_: ProgrammingStateTextBased, None) => tree.flatMap(RunnableProgram.sharedModule)
      case _ => tree.flatMap(RunnableProgram.printed)
    } catch {
      case NonFatal(_) => Left(RunnableProgram.notConvertible)
    }
  }
}

object RunnableProgram {
  /** The main methods of a Java or Python state ([[ProgrammingStateConverter.mainEntries]]), at which its runs can
    * start; none for other states and for text that does not parse.
    */
  def mainsOf(state: ProgrammingState): Vector[MainEntry] = ProgrammingState.readable(state) match {
    case value: ProgrammingStateTextBased => ProgrammingStateConverter.mainEntries(value).toOption.getOrElse(Vector.empty)
    case _ => Vector.empty
  }

  /** Whether runs of `state` start at main methods: Java and Python do ([[mainsOf]]); a run of such a program without one
    * executes only its code outside functions and classes.
    */
  def startsAtMain(state: ProgrammingState): Boolean = ProgrammingState.readable(state).isInstanceOf[ProgrammingStateTextBased]

  /** Whether `state` runs as the text the student wrote ([[writtenPython]]); every other program runs as the Python its
    * tree prints. The one place that decides it.
    */
  def runsAsWritten(state: ProgrammingState): Boolean = pythonModules(state).isDefined

  /** The files `state` runs as written: Python, the language Pyodide runs, of one or several modules, all of them
    * Python, each a file named as its module ([[ProgramFile]]), in the order the program runs them
    * ([[ProgrammingStateConverter.runOrder]]: modules of definitions only first), all in one namespace, as the shared
    * tree joins them. A program of several languages runs as the Python its tree prints. A pseudo answer counts as its
    * conversion ([[ProgrammingState.readable]]).
    */
  def writtenPython(state: ProgrammingState): Option[Vector[ProgramFile]] =
    pythonModules(state).map(ProgrammingStateConverter.runOrder(_).map(module => ProgramFile(module.id.name, module.text, module.id.importedAs)))

  /** The names of the files of `state` as written ([[writtenPython]]), whose lines are the student's: the frames of a
    * traceback that are shown ([[it.evadid.vm.execution.python.PythonConsoleProgram.programError]]); none for a
    * program that runs as the Python its tree prints.
    */
  def writtenFiles(state: ProgrammingState): Set[String] = pythonModules(state).fold(Set.empty)(_.modules.map(_.id.name).toSet)

  /** `state` as a program of Python modules only. */
  private def pythonModules(state: ProgrammingState): Option[ProgrammingStateTextBased] = ProgrammingState.readable(state) match {
    case text: ProgrammingStateTextBased if text.modules.forall(_.format.kind.language == Python) => Some(text)
    case _ => None
  }

  /** `files` run from main method `entry`: its call after the last file when the program does not call it
    * ([[MainEntry.calledAfter]]), as all files share one namespace.
    */
  private def calling(files: Vector[ProgramFile], entry: MainEntry): Vector[ProgramFile] =
    files.lastOption.fold(files)(last => files.init :+ last.copy(text = entry.calledAfter(last.text)))

  /** `state` (a pseudo answer's conversion) prepared to run from `entry`. The prepared program's [[RunnableProgram.entry]]
    * is the entry resolved: a startup run names the main method it runs, the program's first by default
    * ([[mainsOf]]), none only for a program without one. The one place that resolves an entry.
    */
  def of(state: ProgrammingState, entry: ProgramEntry = ProgramEntry.start): RunnableProgram = {
    val readable = ProgrammingState.readable(state)
    val first = mainsOf(readable).headOption
    // A run from the first main runs the program as it starts itself: its first main is called only when the program
    // does not call it.
    val started = first.filterNot(_.called).map(_.path)
    val (resolved, main, chosen) = entry match {
      case ProgramEntry.Startup(Some(requested)) if !first.exists(_.path == requested) => (entry, Some(requested), Some(requested))
      case ProgramEntry.Startup(_) => (ProgramEntry.Startup(first.map(_.path)), started, None)
      case call: ProgramEntry.Call => (call, None, None)
    }
    RunnableProgram(readable, resolved, main, chosen)
  }

  /** The Python a unit test runs against ([[RunnableProgram.testModule]]): its `files`, and for the shared module its
    * startup function and the Python names of its functions, which a test calls; `mains`: the program run from each of
    * its main methods by name ([[MainEntry.name]]), which `run_program(main=…)` starts.
    */
  final case class TestModule(files: Vector[ProgramFile], shared: Option[SharedModule] = None, mains: Map[String, TestMain] = Map.empty,
      prelude: String = RunnableProgram.writtenPrelude) {
    /** Whether the module is Python as written, whose lines are the student's. */
    def asWritten: Boolean = prelude == RunnableProgram.writtenPrelude

    /** The files whose frames a traceback shows: the student's, of Python as written ([[RunnableProgram.writtenFiles]]). */
    def writtenFiles: Set[String] = if asWritten then files.map(_.name).toSet else Set.empty
  }

  /** The program run from main method `path`: its `files`, and for the shared module the startup function that runs it. */
  final case class TestMain(path: StructurePath, files: Vector[ProgramFile], startup: Option[String])

  final case class SharedModule(startup: String, functions: Set[String])

  private val notConvertible = "This program cannot be converted for unit-test execution."

  private def reason(error: Throwable): String = Option(error.getMessage).filter(_.nonEmpty).getOrElse(error.getClass.getSimpleName)

  /** The prelude of a test module of Python as written, which calls the stubs as `turtle` and globals. */
  lazy val writtenPrelude: String = ExecutionRecording.prelude(globals = true)

  /** The prelude of a converted program's test module: its calls go to the stubs already. */
  private lazy val convertedPrelude = ExecutionRecording.prelude(globals = false)

  /** A converted program's Python, one file. */
  private def printedFile(text: String): Vector[ProgramFile] = Vector(ProgramFile(PythonRuntime.programFile, text))

  private def printed(expression: BeExpression): Either[String, TestModule] =
    UnitTestModule.printed(expression).map(text => TestModule(printedFile(text), prelude = convertedPrelude))

  private def sharedModule(expression: BeExpression): Either[String, TestModule] = UnitTestModule.shared(expression)
    .map((source, startup, functions) => TestModule(printedFile(source), Some(SharedModule(startup, functions)), prelude = convertedPrelude))
}
