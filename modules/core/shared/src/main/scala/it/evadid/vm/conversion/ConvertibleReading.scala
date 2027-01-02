package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.conversion.dependencies.{KnownDependencies, LibraryFilesUsed}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, RawProgram, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.commits.{CodeComponentEditorState, ProgramCommits}
import it.evadid.vm.state.{
  ConvertibleToProgrammingState, ProgrammingState, ProgrammingStateTextBased, PseudoProgrammingState
}
import it.evadid.vm.state.ConvertibleToProgrammingState.{
  CodeEditorState, LegacyProgrammingState, RawText
}

/** A state converted from something that was none ([[ProgrammingStateConverter.convert]]), with the dependencies the
  * conversion yields besides those it was given: the libraries reading added (`added`, e.g. by a project's `Turtle.java`), the known libraries the program calls without depending on them (`missing`) and the definitions it calls
  * that no dependency provides (`unknown`).
  */
final case class ConvertedState(state: ProgrammingState, added: Set[BeDependency], missing: Set[BeDependency],
    unknown: Option[BeUnknownDependency]) {
  /** The libraries the state depends on. */
  def dependencies: Set[BeDependency] = state.availableDependencies
}

/** Converter 1 generalised: a [[ConvertibleToProgrammingState]] to a state, one step per kind of convertible, then the
  * conversion to the target language (converters 2 and 3, [[StateConversion.converting]]) and the dependencies the
  * result yields. Kept per convertible, language and dependencies.
  */
private[conversion] object ConvertibleReading {
  type Input = (ConvertibleToProgrammingState, ProgrammingLanguage, Set[BeDependency])

  private val rawInfo = PipelineStepInfo("convertible-raw-text", PipelineLayer.Raw)
  private val legacyInfo = PipelineStepInfo("convertible-gdp-deployed", PipelineLayer.Raw)
  private val editorInfo = PipelineStepInfo("convertible-editor-commit", PipelineLayer.Raw)
  private val dependenciesInfo = PipelineStepInfo("convertible-dependencies", PipelineLayer.BeExpression)

  private def failed(message: MessageText): PipelineResult.Failed = PipelineResult.Failed(rawInfo, Diagnostic.failure(DiagnosticKind.Notice, message))

  /** The kinds converter 1 reads as a program's only module; loose Java statements (`.jsh`) stay as written. */
  private val singlyRead: Set[SourceKind] = Set(SourceKind.JavaCompilationUnit, SourceKind.PythonModule)

  /** Raw text of any kind (a module's encoding only says how it was stored), its libraries `dependencies` and its own:
    *  - one Java compilation unit, Python module or Snap project: converter 1 ([[ProgrammingStateConverter.readState]]);
    *    loose Java statements (`.jsh`) are read as below and stay as written;
    *  - one Eva module (`.evacode`): the state its JSON serializes ([[ProgrammingState.serializer]]); beside other
    *    modules it fails;
    *  - several modules: a library's files among them (Java's `Turtle.java`, Python's `robot.py`) are that library and left
    *    out ([[LibraryFilesUsed.ofModule]]; a program of one module is no library); each other Java compilation unit and
    *    Python module is read by converter 1 as well (trimmed, Python's empty blocks with `pass`); Java modules (`.java`, `.jsh`) and Python modules (several of a language too: the text
    *    stays the state) stay text as a text-based state once they read; otherwise (Snap projects, which no text-based
    *    state holds) the program is read to the shared tree ([[Pipelines.rawToBe]]), which a notice reports.
    */
  private def raw(raw: RawProgram, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] = {
    val libraries = dependencies ++ raw.dependencies
    raw.modules match {
      case Vector(module) if module.format.kind == SourceKind.EvaExpression =>
        ProgrammingState.serializer.tryDeserialize(module.text) match {
          case Left(error) => failed(Messages("EvaProgramUnreadable", Messages.code(error.msg)))
          case Right(_: PseudoProgrammingState) => failed(Messages("EvaProgramWithoutState"))
          case Right(state) => PipelineResult.Succeeded(state.updateDependencies(_ ++ libraries))
        }
      case modules if modules.exists(_.format.kind == SourceKind.EvaExpression) =>
        failed(Messages("EvaProgramAlone"))
      case Vector(module) if module.format.kind != SourceKind.JavaStatements =>
        ProgrammingStateConverter.readState(module.text, module.format.kind.language, libraries)
      case modules if modules.size > 1 && modules.exists(blank) =>
        val filled = modules.filterNot(blank)
        this.raw(RawProgram.fromModules(filled).getOrElse(RawProgram.of(modules.head)), libraries)
      case modules if modules.size > 1 && modules.exists(LibraryFilesUsed.ofModule(_).nonEmpty) =>
        // Of a project of library files only, the first one is the program.
        val own = RawProgram.fromModules(modules.filter(LibraryFilesUsed.ofModule(_).isEmpty)).getOrElse(RawProgram.of(modules.head))
        this.raw(own, libraries ++ modules.filterNot(own.modules.contains).flatMap(LibraryFilesUsed.ofModule))
      case modules => Pipeline.continue(texts(modules)) { read =>
        if read.forall(module => Pipelines.textKinds(module.format.kind)) then {
          val state = ProgrammingStateTextBased(read, libraries)
          ProgrammingStateConverter.read(state) match {
            case failure: PipelineResult.Failed => failure
            case _ => PipelineResult.Succeeded(state)
          }
        } else RawProgram.fromModules(read, libraries).fold[PipelineResult[ProgrammingState]](failed(Messages("TextWithoutProgram"))) { program =>
          Pipelines.rawToBe(program).map(_.program: ProgrammingState).afterWarnings(Vector(StepDiagnostics(rawInfo,
            Vector(Diagnostic.notice(Messages("SnapAmongModules"))))))
        }
      }
    }
  }

  /** Whether `module` is a Java or Python module without text, which a program of several modules leaves out. */
  private def blank(module: TextBasedProgramModule): Boolean = Pipelines.textKinds(module.format.kind) && module.text.trim.isEmpty

  /** `modules` with each Java compilation unit and Python module as converter 1 reads it alone, under its path; other
    * modules stay as they are.
    */
  private def texts(modules: Vector[TextBasedProgramModule]): PipelineResult[Vector[TextBasedProgramModule]] =
    modules.foldLeft[PipelineResult[Vector[TextBasedProgramModule]]](PipelineResult.Succeeded(Vector.empty)) { (done, module) =>
      Pipeline.continue(done)(sofar => if !singlyRead(module.format.kind) then PipelineResult.Succeeded(sofar :+ module)
      else ProgrammingStateConverter.readState(module.text, module.format.kind.language).map {
        case ProgrammingStateTextBased(Vector(read), _) =>
          sofar :+ TextBasedProgramModule(module.id, ModuleFormat(module.format.kind, ModuleEncoding.Source), read.text)
        case _ => sofar :+ module
      })
    }

  /** A deployed answer: its plain text read by converter 1 (the text is kept; the current construction decides the
    * structure). That version wrote Java's `Turtle` class into the answer, which is the library now, and read turtle
    * commands without their import ([[GdpDeployedTurtle]]).
    */
  private def legacy(legacy: LegacyProgrammingState, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] = {
    val turtles = if legacy.associatedLanguage != Java then Vector.empty
    else ProgrammingStateConverter.source(legacy.text, Java).declarations.topLevelClasses
      .filter(owner => KnownDependencies.turtle.delivered(Java).exists(_.name == owner.name))
    val (text, libraries) = if turtles.isEmpty then (legacy.text, dependencies)
    else (SourceText.remove(legacy.text, turtles.map(owner => owner.span.start -> owner.span.end)).trim, dependencies + KnownDependencies.turtle)
    val current = if libraries.contains(KnownDependencies.turtle) then GdpDeployedTurtle.current(text, legacy.associatedLanguage) else text
    ProgrammingStateConverter.readState(current, legacy.associatedLanguage, libraries)
      .afterWarnings(Vector(StepDiagnostics(legacyInfo, Vector(Diagnostic.notice(Messages("SavedByEarlierVersion"))))))
  }

  /** An editor's state: its drafts committed as a forced commit commits them ([[ProgramCommits.forced]]); what reading
    * them rewrites is reported, drafts that cannot commit are dropped with a warning.
    */
  private def editor(state: CodeEditorState, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] = state match {
    case editor: CodeComponentEditorState =>
      val commit = editor.forcedCommit
      val rewritten = commit.rewritten.toVector.flatMap((path, changes) => changes.map(_.diagnostic))
      val dropped = commit.drafts.filter(draft => ProgramCommits.pending(commit.program, Map(draft))).keys.toVector.sortBy(_.label)
      val lost = Option.when(dropped.nonEmpty)(Diagnostic.loss(Messages("DroppedChanges", Messages.code(dropped.map(_.label).mkString(", ")))))
      // The focused module is written back among the others.
      PipelineResult.of(editorInfo, StepResult.Succeeded(editor.committed(commit).fullProgram.updateDependencies(_ => dependencies), rewritten ++ lost))
  }

  /** `state` with the dependencies it yields besides `before`. */
  def yielded(state: ProgrammingState, before: Set[BeDependency]): ConvertedState =
    ConvertedState(state, state.availableDependencies -- before, ProgrammingStateConverter.calledLibraries(state) -- state.availableDependencies,
      StateConversion.reading(state).toOption.flatMap(_.program.unknownDependency))

  val converting: SyncPipeline[Input, ConvertedState] = new SyncPipeline[Input, ConvertedState] {
    override val steps: Vector[PipelineStepInfo] = Vector(rawInfo, legacyInfo, editorInfo) ++ StateConversion.converting.steps :+ dependenciesInfo

    override def apply(input: Input): PipelineResult[ConvertedState] = {
      val (convertible, language, dependencies) = input
      val read = convertible match {
        case text: RawText => raw(text.raw, dependencies)
        case answer: LegacyProgrammingState => legacy(answer, dependencies)
        case state: CodeEditorState => editor(state, dependencies)
      }
      Pipeline.continue(read)(state => if state.associatedLanguage == language then PipelineResult.Succeeded(state)
      else StateConversion.converting(state -> language)).map(yielded(_, dependencies))
    }
  }.cached(Some(32))
}
