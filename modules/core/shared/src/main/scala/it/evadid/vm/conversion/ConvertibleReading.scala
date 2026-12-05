package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.project.{ModuleEncoding, RawProgram}
import it.evadid.vm.editing.commits.ProgramCommits
import it.evadid.workbook.interactions.programming.state.{ConvertibleToProgrammingState, ProgrammingState, ProgrammingStateBeExpression,
  ProgrammingStateTextBased}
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

  /** Raw text: one module read by converter 1 for its language ([[ProgrammingStateConverter.readState]]); Java and
    * Python source modules of several modules as they are, once they read.
    */
  private def raw(raw: RawProgram, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] = raw.modules match {
    case Vector(module) if module.format.encoding == ModuleEncoding.Source => ProgrammingStateConverter.readState(module.text, module.format.kind.language,
      dependencies ++ raw.dependencies)
    case modules if modules.nonEmpty && modules.forall(module => module.format.encoding == ModuleEncoding.Source &&
        Set(AppLanguage.Java, AppLanguage.Python)(module.format.kind.language)) =>
      val state = ProgrammingStateTextBased(modules, dependencies ++ raw.dependencies)
      Pipeline.continue(ProgrammingStateConverter.read(state.raw))(_ => PipelineResult.Succeeded(state))
    case _ => PipelineResult.Failed(rawInfo, PipelineDiagnostic(PipelineMessage("Only one module, or Java and Python source modules, read as a state.",
      "Nur ein Modul oder Java- und Python-Quelltextmodule werden als Zustand gelesen.")))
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

  /** The dependencies `state` yields besides `before`. */
  private def yielded(state: ProgrammingState, before: Set[BeDependency]): ConvertedState = {
    val read = StateConversion.reading(state).toOption
    val called = read.flatMap(_.reading).fold(read.fold(Set.empty[BeDependency])(found =>
      it.evadid.vm.conversion.dependencies.KnownDependencies.calledIn(found.program.expression).toSet))(_.calledLibraries)
    ConvertedState(state, state.availableDependencies -- before, called -- state.availableDependencies, read.flatMap(_.program.unknownDependency))
  }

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
              val stem = id.path.lastIndexOf('.') match {
                case dot if dot > id.path.lastIndexOf('/') => id.path.substring(0, dot)
                case _ => id.path
              }
              val replaced = written.copy(id = project.ModuleId(s"$stem.${written.format.kind.extension}"))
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
}
