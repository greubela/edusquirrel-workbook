package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic, DiagnosticKind}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.state.{
  ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased,
  ProgrammingStateSnapStructured, PseudoProgrammingState
}

/** The routes of whole states behind [[ProgrammingStateConverter]]: converter 2 of any state ([[reading]]) and a state
  * converted to a language, kept per state and language ([[converting]]): its reading, then the target language's
  * writing step (converter 3). Java and Python states are read by [[Pipelines.rawToBe]], Snap projects by
  * [[Pipelines.snapDocumentToBe]], whose caches keep each reading once.
  */
private[conversion] object StateConversion {
  private val libraryClassesInfo = PipelineStepInfo("library-class-names", PipelineLayer.BeExpression)

  /** A program whose state depends on a library cannot define a class of that library's name (its own `Turtle` next to
    * the turtle module): calls of the name would be ambiguous. Library classes are not part of the program's tree. The
    * conflict is found once per read program ([[ProgrammingStateBeExpression.libraryClassConflict]]).
    */
  private val libraryClasses: SyncPipeline[ReadState, ReadState] = Pipeline.syncFromFunction(libraryClassesInfo) { (read: ReadState) =>
    read.program.libraryClassConflict.fold[StepResult[ReadState]](StepResult.Succeeded(read)) { (owner, library) =>
      StepResult.Failed(Diagnostic.failure(DiagnosticKind.Notice, Messages("LibraryClassConflict", Messages.code(owner.name.spelling(English)),
        Messages.code(library.structureName.spelling(English)))))
    }
  }

  /** Converter 2 of any state: a Java or Python state's program read by [[Pipelines.rawToBe]] (with the patterns reading
    * applied; kept per program), a Snap project by [[ProgrammingStateConverter.readSnap]] (kept per project), the shared
    * tree as it is; each bound to the state's dependencies and checked against their class names.
    */
  val reading: SyncPipeline[ProgrammingState, ReadState] = new SyncPipeline[ProgrammingState, ReadState] {
    override val steps: Vector[PipelineStepInfo] = (Pipelines.rawToBe.steps ++ Pipelines.snapDocumentToBe.steps) :+ libraryClassesInfo

    override def apply(state: ProgrammingState): PipelineResult[ReadState] = Pipeline.continue(state match {
      case value: ProgrammingStateTextBased =>
        Pipelines.rawToBe(value.raw).map(read => ReadState(read.program, Some(read), Some(value)))
      case value: ProgrammingStateSnapStructured => ProgrammingStateConverter.readSnap(value.model, value.metaInformation).map(ReadState(_))
      case value: ProgrammingStateBeExpression => PipelineResult.Succeeded(ReadState(value))
      case value: PseudoProgrammingState => Pipeline.continue(value.converted)(converted => apply(converted.state))
    })(libraryClasses.apply)
  }

  /** The step of a conversion to a language without a writer: the shared tree itself, or a language that has none. */
  private val treeInfo = PipelineStepInfo("be-expression-state", PipelineLayer.BeExpression)

  /** A read state written in `language`, converter 3, whose writing patterns report what the language changes or leaves
    * out ([[it.evadid.vm.conversion.writing.WritingPattern]]). A part kept as written in another language has no form in
    * `language` and fails the writing step ([[withoutForm]]).
    */
  private def writing(language: ProgrammingLanguage): SyncPipeline[ReadState, ProgrammingState] = {
    val write = written(language)
    val info = write.steps.last
    new SyncPipeline[ReadState, ProgrammingState] {
      override val steps: Vector[PipelineStepInfo] = write.steps

      override def apply(read: ReadState): PipelineResult[ProgrammingState] =
        withoutForm(read, language).fold(write(read.program))(PipelineResult.Failed(info, _))
    }
  }

  /** The steps writing a state of `language`, its profile's ([[LanguageProfile.stateWriting]]); a language without a
    * profile fails.
    */
  private def written(language: ProgrammingLanguage): SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] =
    LanguageProfile.of(language).fold[SyncPipeline[ProgrammingStateBeExpression, ProgrammingState]](Pipeline.syncFromFunction(treeInfo)(_ =>
      StepResult.Failed(Diagnostic.failure(DiagnosticKind.Notice, Messages("NotConvertible", Messages.code(language.toString))))))(_.stateWriting)

  /** A program held as the shared tree itself: Eva's state ([[EvaProfile]]). */
  val asTree: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = Pipeline.syncFromFunction(treeInfo)(program => StepResult.Succeeded(program))

  /** The first part of `read` without a form in `target`: unfinished or unsupported source keeps its text within its
    * own language, but has no form in another one. Its kind and, for a text state, its position; where reading reported
    * why, at the part or at the member that made it unsupported (an overloaded method of a class), that report's message
    * in each language and its place describe the failure.
    */
  private def withoutForm(read: ReadState, target: ProgrammingLanguage): Option[Diagnostic] = {
    def firstLine(fragment: String) = fragment.trim.linesIterator.nextOption().getOrElse("").trim

    read.program.expression.subtree.collectFirst {
      case value@BeExpressionUnparsable(fragment, reason, Some(origin)) if origin != target =>
        (value, DiagnosticKind.Unreadable, Messages("ReasonAt", Messages.text(reason.text), Messages.code(firstLine(fragment))))
      case value@BeExpressionUnsupported(fragment, Some(origin), reason, _) if origin != target =>
        (value, DiagnosticKind.Unsupported(reason), Messages("ReasonAt", Messages.text(reason.text), Messages.code(firstLine(fragment))))
    }.map { (value, kind, message) =>
      val span = read.reading.flatMap(_.sourceOrigins.get(SourceIdentity[BeExpression](value)))
      // The unsupported part's own report, at the part or at the member that made it unsupported.
      val reported = read.reading.toVector.flatMap(_.appliedPatterns).find(applied =>
        Messages.isNotSupported(applied.description) && applied.location.exists(found => span.exists(_.contains(found))))
      Diagnostic.failure(kind, reported.fold(message)(_.description), reported.flatMap(_.location).orElse(span))
    }
  }

  /** `state` in its own language: itself, a Snap project without its generated images, the shared tree once read. */
  private def own(state: ProgrammingState): PipelineResult[ProgrammingState] = state match {
    case value: ProgrammingStateSnapStructured => PipelineResult.Succeeded(value.persistent)
    case value: PseudoProgrammingState => value.converted.map(_.state)
    case value: ProgrammingStateBeExpression => reading(value).map(_.program)
    case value => PipelineResult.Succeeded(value)
  }

  /** Any state read ([[reading]], with what it applied and reported) and written by `language`'s [[writing]] step,
    * whatever its own language: converter 2, then converter 3.
    */
  def rewritten(language: ProgrammingLanguage): SyncPipeline[ProgrammingState, ProgrammingState] = reading.andThen(writing(language))

  /** A text state normalized: [[rewritten]] in its own language, kept per state. */
  val normalized: SyncPipeline[ProgrammingStateTextBased, ProgrammingStateTextBased] = new SyncPipeline[ProgrammingStateTextBased, ProgrammingStateTextBased] {
    override val steps: Vector[PipelineStepInfo] = Pipelines.textLanguages.flatMap(rewritten(_).steps).distinct

    override def apply(state: ProgrammingStateTextBased): PipelineResult[ProgrammingStateTextBased] = Pipeline.continue(rewritten(state.associatedLanguage)(state)) {
      case written: ProgrammingStateTextBased => PipelineResult.Succeeded(written)
      case _ => PipelineResult.Succeeded(state)
    }
  }.cached(Some(32))

  /** A state in a language, kept per state and language: itself in its own language ([[own]]), otherwise
    * [[rewritten]]. A block answer's lookup hashes its tree once ([[ProgrammingStateBeExpression.hashCode]]).
    */
  val converting: SyncPipeline[(ProgrammingState, ProgrammingLanguage), ProgrammingState] =
    new SyncPipeline[(ProgrammingState, ProgrammingLanguage), ProgrammingState] {
      override val steps: Vector[PipelineStepInfo] = AppLanguage.programmingLanguages.toVector.flatMap(rewritten(_).steps).distinct

      override def apply(input: (ProgrammingState, ProgrammingLanguage)): PipelineResult[ProgrammingState] = {
        val (state, language) = input
        state match {
          case pseudo: PseudoProgrammingState => ConvertibleReading.converting((pseudo.convertible, language, pseudo.availableDependencies)).map(_.state)
          case _ => if language == state.associatedLanguage then own(state) else rewritten(language)(state)
        }
      }
    }.cached(Some(32))
}
