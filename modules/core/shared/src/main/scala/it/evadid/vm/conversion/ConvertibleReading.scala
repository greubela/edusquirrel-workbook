package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.errors.{BeSingleLineComment, ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDependency, BeUnknownDependency}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, RawProgram, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.commits.ProgramCommits
import it.evadid.workbook.interactions.programming.state.{ConvertibleToProgrammingState, ProgrammingState, ProgrammingStateBeExpression,
  ProgrammingStateTextBased, PseudoProgrammingState}
import it.evadid.workbook.interactions.programming.state.ConvertibleToProgrammingState.{CodeEditorState, LegacySource, LegacyProgrammingState,
  RawText}

/** A state converted from something that was none ([[ProgrammingStateConverter.convert]]), with the dependencies the
  * conversion yields besides those it was given: the libraries reading added (`added`, e.g. a `Turtle` class held
  * verbatim), the known libraries the program calls without depending on them (`missing`) and the definitions it calls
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

  private val rawInfo = PipelineStepInfo("convertible-raw-text", PipelineLayer.Raw, "Read the text's modules", "Die Module des Texts lesen")
  private val legacyInfo = PipelineStepInfo("convertible-gdp-deployed", PipelineLayer.Raw,
    "Read an answer of the version deployed for the GdP course", "Eine Antwort der für den GdP-Kurs eingesetzten Version lesen")
  private val editorInfo = PipelineStepInfo("convertible-editor-commit", PipelineLayer.Raw,
    "Commit the editor's drafts", "Die Entwürfe des Editors übernehmen")
  private val dependenciesInfo = PipelineStepInfo("convertible-dependencies", PipelineLayer.BeExpression,
    "Find the dependencies the program yields", "Die Abhängigkeiten des Programms finden")

  private def failed(english: String, german: String): PipelineResult.Failed =
    PipelineResult.Failed(rawInfo, PipelineDiagnostic(PipelineMessage(english, german)))

  /** The kinds a text-based state holds. */
  private val textKinds: Set[SourceKind] = Set(SourceKind.JavaCompilationUnit, SourceKind.PythonModule)

  /** Raw text of any kind (a module's encoding only says how it was stored), its libraries `dependencies` and its own:
    *  - one Java compilation unit, Python module or Snap project: converter 1 ([[ProgrammingStateConverter.readState]]);
    *  - one Eva module (`.evacode`): the state its JSON serializes ([[ProgrammingState.serializer]]); beside other
    *    modules it fails;
    *  - several modules: each Java compilation unit and Python module read by converter 1 as well (trimmed, Python's
    *    empty blocks with `pass`, a library's verbatim Java classes left out as that library, a module holding only
    *    such classes dropped); Java and Python modules, at most one of each language (an editor shows one module per
    *    language), stay text as a text-based state once they read; otherwise (several modules of a language, Java
    *    statements `.jsh` or Snap projects, which no text-based state holds) the program is read to the shared tree
    *    ([[Pipelines.rawToBe]]), which a notice reports.
    */
  private def raw(raw: RawProgram, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] = {
    val libraries = dependencies ++ raw.dependencies
    raw.modules match {
      case Vector() => failed("The text holds no program.", "Der Text enthält kein Programm.")
      case Vector(module) if module.format.kind == SourceKind.EvaExpression =>
        ProgrammingState.serializer.tryDeserialize(module.text) match {
          case Left(error) => failed(s"The Eva program cannot be read: ${error.msg}", s"Das Eva-Programm lässt sich nicht lesen: ${error.msg}")
          case Right(_: PseudoProgrammingState) => failed("The Eva program holds no state.", "Das Eva-Programm enthält keinen Zustand.")
          case Right(state) => PipelineResult.Succeeded(state.updateDependencies(_ ++ libraries))
        }
      case modules if modules.exists(_.format.kind == SourceKind.EvaExpression) =>
        failed("An Eva program (.evacode) is read on its own.", "Ein Eva-Programm (.evacode) wird nur allein gelesen.")
      case Vector(module) if module.format.kind != SourceKind.JavaStatements =>
        ProgrammingStateConverter.readState(module.text, module.format.kind.language, libraries)
      case modules if modules.size > 1 && modules.exists(blank) =>
        val filled = modules.filterNot(blank)
        this.raw(RawProgram(if filled.isEmpty then modules.take(1) else filled), libraries)
      case modules => Pipeline.continue(texts(modules)) { (read, held) =>
        if read.forall(module => textKinds(module.format.kind)) && read.groupBy(_.format.kind).forall(_._2.size == 1) then {
          val state = ProgrammingStateTextBased(read, libraries ++ held)
          ProgrammingStateConverter.read(state) match {
            case failure: PipelineResult.Failed => failure
            case _ => PipelineResult.Succeeded(state)
          }
        } else Pipelines.rawToBe(RawProgram(read, libraries ++ held)).map(_.program: ProgrammingState).afterWarnings(Vector(StepDiagnostics(rawInfo,
          Vector(PipelineDiagnostic(PipelineMessage(
            "Several modules of one language, Java statements (.jsh) and Snap projects among modules are read to the shared tree.",
            "Mehrere Module einer Sprache, Java-Anweisungen (.jsh) und Snap-Projekte unter Modulen werden zum gemeinsamen Baum gelesen."))))))
      }
    }
  }

  /** Whether `module` is a Java or Python module without text, which a program of several modules leaves out. */
  private def blank(module: TextBasedProgramModule): Boolean = textKinds(module.format.kind) && module.text.trim.isEmpty

  /** `modules` with each Java compilation unit and Python module as converter 1 reads it alone, under its path, and the
    * libraries whose verbatim classes it left out; a module of only such classes is dropped (unless all are). Other
    * modules stay as they are.
    */
  private def texts(modules: Vector[TextBasedProgramModule]): PipelineResult[(Vector[TextBasedProgramModule], Set[BeDependency])] = {
    val read = modules.foldLeft[PipelineResult[Vector[(TextBasedProgramModule, Set[BeDependency])]]](PipelineResult.Succeeded(Vector.empty)) { (done, module) =>
      Pipeline.continue(done)(sofar => if !textKinds(module.format.kind) then PipelineResult.Succeeded(sofar :+ (module -> Set.empty))
        else ProgrammingStateConverter.readState(module.text, module.format.kind.language).map {
          case state: ProgrammingStateTextBased => sofar :+ (TextBasedProgramModule(module.id, ModuleFormat(module.format.kind, ModuleEncoding.Source),
            state.modules.head.text) -> state.availableDependencies)
          case _ => sofar :+ (module -> Set.empty)
        })
    }
    read.map { found =>
      val libraries = found.flatMap(_._2).toSet
      val kept = found.filterNot((module, held) => held.nonEmpty && module.text.isEmpty).map(_._1)
      (if kept.isEmpty then found.take(1).map(_._1) else kept, libraries)
    }
  }

  /** A deployed answer: its plain text read by converter 1 (the text is kept; the current construction decides the
    * structure), a block program's tree as it is.
    */
  private def legacy(legacy: LegacyProgrammingState, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    (legacy.source match {
      case LegacySource.Text(text, language) => ProgrammingStateConverter.readState(text, language, dependencies)
      case LegacySource.Tree(expression) => PipelineResult.Succeeded(ProgrammingStateBeExpression.of(expression, dependencies))
    }).afterWarnings(Vector(StepDiagnostics(legacyInfo, Vector(PipelineDiagnostic(PipelineMessage(
      "The answer was saved by an earlier version; it is stored in the current format, its program text is kept.",
      "Die Antwort wurde von einer früheren Version gespeichert; sie wird im aktuellen Format gespeichert, ihr Programmtext bleibt erhalten."))))))

  /** An editor's state: its drafts committed as a forced commit commits them ([[ProgramCommits.forced]]); what reading
    * them rewrites is reported, drafts that cannot commit are dropped with a warning.
    */
  private def editor(editor: CodeEditorState, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] = {
    val commit = if editor.uncommittedChanges.isEmpty then ProgramCommits.Commit(editor.fullProgram, Map.empty, Map.empty)
      else ProgramCommits.forced(editor.fullProgram, editor.uncommittedChanges)
    val rewritten = commit.rewritten.toVector.flatMap((path, changes) => changes.map(change =>
      PipelineDiagnostic(change.message, change.location, kind = change.kind)))
    val dropped = commit.drafts.filter(draft => ProgramCommits.pending(commit.program, Map(draft))).keys.toVector.sortBy(_.label)
    val lost = Option.when(dropped.nonEmpty)(PipelineDiagnostic(PipelineMessage(
      s"Changes that do not read are dropped: ${dropped.map(_.label).mkString(", ")}.",
      s"Änderungen, die sich nicht lesen lassen, werden verworfen: ${dropped.map(_.label).mkString(", ")}."), kind = PipelineDiagnosticKind.Loss))
    PipelineResult.of(editorInfo, StepResult.Succeeded(commit.program.updateDependencies(_ => dependencies), rewritten ++ lost))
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

  private val moduleInfo = PipelineStepInfo("module-language", PipelineLayer.Writing, "Write the module in the language",
    "Das Modul in der Sprache schreiben")

  /** One module of a text-based state converted to a language: the module read alone with the state's dependencies
    * ([[converting]] of the module as raw text), its text replaced by its conversion under the same path with the
    * target's extension; the other modules stay as they are. The dependencies are those of the whole result.
    */
  val convertingModule: SyncPipeline[(ProgrammingStateTextBased, project.ModuleId, ProgrammingLanguage), ConvertedState] =
    new SyncPipeline[(ProgrammingStateTextBased, project.ModuleId, ProgrammingLanguage), ConvertedState] {
      override val steps: Vector[PipelineStepInfo] = converting.steps :+ moduleInfo
      override def apply(input: (ProgrammingStateTextBased, project.ModuleId, ProgrammingLanguage)): PipelineResult[ConvertedState] = {
        val (state, id, language) = input
        state.modules.find(_.id == id).fold[PipelineResult[ConvertedState]](PipelineResult.Failed(moduleInfo, PipelineDiagnostic(PipelineMessage(
          s"The program has no module ${id.path}.", s"Das Programm hat kein Modul ${id.path}.")))) { module =>
          Pipeline.continue(converting((module, language, state.availableDependencies))) {
            case ConvertedState(converted: ProgrammingStateTextBased, _, _, _) if converted.modules.size == 1 =>
              val written = converted.modules.head
              val replaced = written.copy(id = project.ModuleId(s"${stem(id)}.${written.format.kind.extension}"))
              val result = state.copy(modules = state.modules.map(found => if found.id == id then replaced else found),
                availableDependencies = state.availableDependencies ++ converted.availableDependencies)
              PipelineResult.of(moduleInfo, scala.util.Try(result.raw).fold(error => StepResult.Failed(PipelineDiagnostic.fromException(error)),
                _ => StepResult.Succeeded(yielded(result, state.availableDependencies))))
            case _ => PipelineResult.Failed(moduleInfo, PipelineDiagnostic(PipelineMessage(s"$language has no text module.",
              s"$language hat kein Textmodul.")))
          }
        }
      }
    }

  /** A module's path without its extension. */
  private def stem(id: project.ModuleId): String = id.path.lastIndexOf('.') match {
    case dot if dot > id.path.lastIndexOf('/') => id.path.substring(0, dot)
    case _ => id.path
  }

  private val mergeInfo = PipelineStepInfo("modules-merge", PipelineLayer.Writing,
    "Merge the modules into one module of the language", "Die Module zu einem Modul der Sprache zusammenführen")

  /** The languages a merged module is written in. */
  private val textLanguages: Vector[ProgrammingLanguage] = Vector(AppLanguage.Java, AppLanguage.Python)

  /** All modules of a text-based state (of one or several languages) as one module of `language` (Java or Python), as
    * a view of the whole program as one text needs it: the modules read to the shared tree as one program (converter 2,
    * each by its language's builder, [[StateConversion.reading]]) and written once by `language`'s writer (converter 3);
    * no module is converted to another language on its own. Modules of definitions only (classes, functions, comments)
    * are read first, as modules the program imports, the others after them in the program's order, so the merged
    * program runs as the modules did. The result keeps the path of the first module of `language` (else the first
    * module's, with the target's extension) and the state's dependencies; a notice names the merge, the writer's
    * patterns report what writing changes. A program of one module of `language` stays as it is. A class, or a function
    * of the same number of parameters, that several modules define fails the merge with their names and modules: no
    * definition is dropped or renamed, the student renames one first.
    */
  val mergingModules: SyncPipeline[(ProgrammingStateTextBased, ProgrammingLanguage), ConvertedState] =
    new SyncPipeline[(ProgrammingStateTextBased, ProgrammingLanguage), ConvertedState] {
      override val steps: Vector[PipelineStepInfo] =
        (StateConversion.reading.steps ++ textLanguages.flatMap(StateConversion.writing(_).steps)).distinct :+ mergeInfo
      override def apply(input: (ProgrammingStateTextBased, ProgrammingLanguage)): PipelineResult[ConvertedState] = {
        val (state, language) = input
        def failed(english: String, german: String) = PipelineResult.Failed(mergeInfo, PipelineDiagnostic(PipelineMessage(english, german),
          conversion = Some(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct))))
        if !textLanguages.contains(language) then failed(s"$language has no text module.", s"$language hat kein Textmodul.")
        else if state.modules.size == 1 && state.associatedLanguage == language then PipelineResult.Succeeded(yielded(state, state.availableDependencies))
        else {
          // Each module's definitions as it reads alone; what reading reports is reported once, by reading all together.
          val alone = state.modules.map(module => module -> StateConversion.reading(ProgrammingStateTextBased(Vector(module),
            state.availableDependencies)).toOption.map(_.program.expression))
          val defined = alone.flatMap((module, read) => read.toVector.flatMap(definitions).map((key, name) => (key, name, module.id.path)))
          val clashes = defined.groupBy(_._1).values.filter(_.map(_._3).distinct.size > 1).toVector
            .map(found => s"${found.head._2} (${found.map(_._3).distinct.mkString(", ")})").sorted
          if clashes.nonEmpty then failed(
            s"Several modules define ${clashes.mkString(", ")}; rename them before merging the modules.",
            s"Mehrere Module definieren ${clashes.mkString(", ")}; benenne sie um, bevor die Module zusammengeführt werden.")
          else {
            val (imported, others) = alone.partition(_._2.exists(definitionsOnly))
            val parts = ProgrammingStateTextBased((imported ++ others).map(_._1), state.availableDependencies)
            val target = state.modules.find(_.format.kind.language == language)
            Pipeline.continue(Pipeline.continue(StateConversion.reading(parts))(StateConversion.writing(language).apply)) {
              case written: ProgrammingStateTextBased if written.modules.size == 1 =>
                val module = written.modules.head
                val into = module.copy(id = target.fold(project.ModuleId(s"${stem(state.modules.head.id)}.${module.format.kind.extension}"))(_.id))
                val result = ProgrammingStateTextBased(Vector(into), state.availableDependencies ++ written.availableDependencies)
                val merged = state.modules.map(_.id.path).filterNot(_ == into.id.path).mkString(", ")
                PipelineResult.of(mergeInfo, StepResult.Succeeded(yielded(result, state.availableDependencies), Vector(PipelineDiagnostic(PipelineMessage(
                  s"$merged ${if target.isEmpty then "is written as" else "is merged into"} ${into.id.path} by the $language writer.",
                  s"$merged wird vom $language-Writer ${if target.isEmpty then "als" else "in"} ${into.id.path} geschrieben.")))))
              case _ => failed(s"$language has no text module.", s"$language hat kein Textmodul.")
            }
          }
        }
      }
    }

  /** The top-level statements of a read program. */
  private def topLevel(program: BeExpression): Seq[BeExpression] = program match {
    case BeStartProgram(Some(BeSequence(statements, _))) => statements
    case BeSequence(statements, _) => statements
    case _ => Nil
  }

  /** The classes and functions a read program defines at its top level, by name (a function with its number of
    * parameters, as overloads differ), each spelled for the student.
    */
  private def definitions(program: BeExpression): Map[(String, Int), String] = topLevel(program).collect {
    case definition: BeDefineClass =>
      val name = definition.name.spelling(English)
      (name, -1) -> name
    case definition: BeDefineFunction =>
      val name = definition.functionTypeInfo.displayName.spelling(English)
      (name, definition.inputs.size) -> s"$name()"
  }.toMap

  /** Whether a read program holds only definitions (classes, functions, comments) at its top level. */
  private def definitionsOnly(program: BeExpression): Boolean = topLevel(program).forall {
    case _: BeDefineClass | _: BeDefineFunction | _: BeSingleLineComment => true
    case _ => false
  }
}
