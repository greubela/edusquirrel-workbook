package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.*
import it.evadid.workbook.interactions.programming.state.{
  ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased,
  ProgrammingStateSnapStructured, PseudoProgrammingState
}

/** The routes of whole states behind [[ProgrammingStateConverter]]: converter 2 of any state ([[reading]]) and a state
  * converted to a language, kept per state and language ([[converting]]): its reading, then the target language's
  * writing step (converter 3). Java and Python states are read by [[Pipelines.rawToBe]], Snap projects by
  * [[Pipelines.snapDocumentToBe]], whose caches keep each reading once.
  */
private[conversion] object StateConversion {
  /** A state read to the shared tree; a text state with its reading and itself, whose module texts place the parts of
    * the tree.
    */
  final case class Read(program: ProgrammingStateBeExpression, reading: Option[ReadProgram] = None,
      source: Option[ProgrammingStateTextBased] = None) {
    /** The text of `module`, or of the first module where no module is named; empty for a state without text. */
    def text(module: Option[project.ModuleId]): String = source.fold("")(state =>
      module.flatMap(id => state.modules.find(_.id == id)).getOrElse(state.modules.head).text)
  }

  private val libraryClassesInfo = PipelineStepInfo("library-class-names", PipelineLayer.BeExpression,
    "Check the program's classes against its libraries", "Die Klassen des Programms mit seinen Bibliotheken abgleichen", "Comparer les classes du programme avec ses bibliothèques")

  /** A program whose state depends on a library cannot define a class of that library's name (its own `Turtle` next to
    * the turtle module): calls of the name would be ambiguous. Library classes are not part of the program's tree. The
    * conflict is found once per read program ([[ProgrammingStateBeExpression.libraryClassConflict]]).
    */
  private val libraryClasses: SyncPipeline[Read, Read] = Pipeline.syncFromFunction(libraryClassesInfo) { (read: Read) =>
    read.program.libraryClassConflict.fold[StepResult[Read]](StepResult.Succeeded(read)) { (owner, library) =>
      StepResult.Failed(PipelineDiagnostic(LanguageMap.universalMap[HumanLanguage](s"The class ${owner.name.spelling(English)} conflicts with the " +
        s"library ${library.structureName.spelling(English)} this program uses; rename the program's own class."),
        conversion = Some(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct))))
    }
  }

  /** Converter 2 of any state: a Java or Python state's program read by [[Pipelines.rawToBe]] (with the patterns reading
    * applied; kept per program), a Snap project by [[ProgrammingStateConverter.readSnap]] (kept per project), the shared
    * tree as it is; each bound to the state's dependencies and checked against their class names.
    */
  val reading: SyncPipeline[ProgrammingState, Read] = new SyncPipeline[ProgrammingState, Read] {
    override val steps: Vector[PipelineStepInfo] = (Pipelines.rawToBe.steps ++ Pipelines.snapDocumentToBe.steps) :+ libraryClassesInfo

    override def apply(state: ProgrammingState): PipelineResult[Read] = Pipeline.continue(state match {
      case value: ProgrammingStateTextBased =>
        Pipelines.rawToBe(value.raw).map(read => Read(read.program, Some(read), Some(value)))
      case value: ProgrammingStateSnapStructured => ProgrammingStateConverter.readSnap(value.model, value.metaInformation).map(Read(_))
      case value: ProgrammingStateBeExpression => PipelineResult.Succeeded(Read(value))
      case value: PseudoProgrammingState => Pipeline.continue(value.converted)(converted => apply(converted.state))
    })(libraryClasses.apply)
  }

  /** The step of a conversion to a language without a writer: the shared tree itself, or a language that has none. */
  private val treeInfo = PipelineStepInfo("be-expression-state", PipelineLayer.BeExpression, "Take the shared tree", "Den gemeinsamen Baum nehmen", "Prendre l’arbre commun")

  /** A read state written in `language`, converter 3, whose writing patterns report what the language changes or leaves
    * out ([[it.evadid.vm.conversion.writing.WritingPattern]]). A part kept as written in another language has no form in
    * `language` and fails the writing step ([[withoutForm]]).
    */
  private def writing(language: ProgrammingLanguage): SyncPipeline[Read, ProgrammingState] = {
    val write = written(language)
    val info = write.steps.last
    new SyncPipeline[Read, ProgrammingState] {
      override val steps: Vector[PipelineStepInfo] = write.steps

      override def apply(read: Read): PipelineResult[ProgrammingState] =
        withoutForm(read, language).fold(write(read.program))(PipelineResult.Failed(info, _))
    }
  }

  /** The steps writing a state of `language`: Java's and Python's module, its writer's patterns first
    * ([[WritingSteps.module]], as [[ProgrammingStateTextBased.of]] writes), Snap's
    * patterns and document ([[snapcode.SnapWriter.document]]; a Snap state holds it, not its XML), the shared tree itself.
    */
  private def written(language: ProgrammingLanguage): SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = language match {
    case AppLanguage.Python | AppLanguage.Java => new SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] {
      private val module = WritingSteps.module(language)
      override val steps: Vector[PipelineStepInfo] = module.steps

      override def apply(program: ProgrammingStateBeExpression): PipelineResult[ProgrammingState] =
        module(program).map(text => ProgrammingStateTextBased.single(language, text, program.availableDependencies))
    }
    case AppLanguage.SnapLanguage =>
      snapcode.SnapWriter.document(English).map((document, meta) => ProgrammingStateSnapStructured(document, meta).persistent)
    case AppLanguage.EvaLanguage => Pipeline.syncFromFunction(treeInfo)(program => StepResult.Succeeded(program))
    case other => Pipeline.syncFromFunction(treeInfo)(_ => StepResult.Failed(PipelineDiagnostic(PipelineMessage(
      s"Programming language '$other' cannot be converted.", s"Die Programmiersprache '$other' kann nicht umgewandelt werden.", s"Le langage de programmation '$other' ne peut pas être converti."))))
  }

  /** The first part of `read` without a form in `target`: unfinished or unsupported source keeps its text within its
    * own language, but has no form in another one. Its kind and, for a text state, its position; where reading reported
    * why, at the part or at the member that made it unsupported (an overloaded method of a class), that report's message
    * in each language and its place describe the failure.
    */
  private def withoutForm(read: Read, target: ProgrammingLanguage): Option[PipelineDiagnostic] = {
    def firstLine(fragment: String) = fragment.trim.linesIterator.nextOption().getOrElse("").trim

    read.program.expression.subtree.collectFirst {
      case value@BeExpressionUnparsable(fragment, reason, Some(origin)) if origin != target =>
        (value, ProgrammingConversionKind.Unparsable, reason, s"$reason: ${firstLine(fragment)}")
      case value@BeExpressionUnsupported(fragment, Some(origin), reason, _) if origin != target =>
        (value, ProgrammingConversionKind.UnsupportedConstruct, reason,
          if reason.nonEmpty then s"$reason: ${firstLine(fragment)}" else s"${firstLine(fragment)} has no form in $target.")
    }.map { (value, kind, reason, message) =>
      val span = read.reading.flatMap(_.sourceOrigins.get(SourceIdentity[BeExpression](value)))
      val reported = read.reading.toVector.flatMap(_.appliedPatterns).find(applied => reason.nonEmpty &&
        applied.description.getInLanguage(English).endsWith(reason) && applied.location.exists(found => span.exists(_.contains(found.span))))
      val location = reported.flatMap(_.location).orElse(span.map(PipelineLocation(None, _)))
      val lines = SourceLines(read.text(location.flatMap(_.module)))
      PipelineDiagnostic(reported.fold(LanguageMap.universalMap[HumanLanguage](message))(_.description), location, conversion = Some(
        ProgrammingConversionError(kind, location.map(_.span.startLine), location.map(found => lines.column(found.span.start)), location.map(_.span))))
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
