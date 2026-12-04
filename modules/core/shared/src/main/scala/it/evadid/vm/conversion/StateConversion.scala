package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineClass
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation,
  ProgrammingStateSnapScalaModel}

/** The routes of whole states behind [[ProgrammingStateConverter]], kept per state: converter 2 of any state
  * ([[reading]]) and a state converted to a language ([[converting]]): its reading, then the target language's writing
  * step (converter 3). Java and Python states are read by [[Pipelines.rawToBe]], Snap projects by Snap's frontend.
  */
private[conversion] object StateConversion {
  /** A state read to the shared tree; a text state with its reading and text, which place the parts of the tree. */
  final case class Read(program: ProgrammingStateBeExpression, reading: Option[ReadProgram] = None, text: String = "")

  private val libraryClassesInfo = PipelineStepInfo("library-class-names", PipelineLayer.BeExpression,
    "Check the program's classes against its libraries", "Die Klassen des Programms mit seinen Bibliotheken abgleichen")

  /** A program whose state depends on a library cannot define a class of that library's name (its own `Turtle` next to
    * the turtle module): calls of the name would be ambiguous. Library classes are not part of the program's tree.
    */
  private val libraryClasses: SyncPipeline[Read, Read] = Pipeline.syncFromFunction(libraryClassesInfo) { (read: Read) =>
    val libraries = read.program.availableDependencies.flatMap(dependency =>
      dependency.definedClasses.map(_.name.universalInterpretation() -> dependency)).toMap
    read.program.expression.subtree.collectFirst {
      case owner: BeDefineClass if libraries.contains(owner.name.universalInterpretation()) => owner
    }.fold[StepResult[Read]](StepResult.Succeeded(read))(owner => StepResult.Failed(PipelineDiagnostic(LanguageMap.universalMap[HumanLanguage](
      s"The class ${owner.name.spelling(English)} conflicts with the library " +
        s"${libraries(owner.name.universalInterpretation()).structureName.spelling(English)} this program uses; rename the program's own class."),
      conversion = Some(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct)))))
  }

  /** Converter 2 of any state, kept per state: a Java or Python state's program read by [[Pipelines.rawToBe]] (with
    * the patterns reading applied), a Snap project by Snap's frontend, the shared tree as it is; each bound to the
    * state's dependencies and checked against their class names.
    */
  val reading: SyncPipeline[ProgrammingState, Read] = new SyncPipeline[ProgrammingState, Read] {
    override val steps: Vector[PipelineStepInfo] =
      (Pipelines.rawToBe.steps ++ snapcode.SnapFrontend.parse.steps ++ Pipelines.snapToBe.steps) :+ libraryClassesInfo
    override def apply(state: ProgrammingState): PipelineResult[Read] = Pipeline.continue(state match {
      case value: ProgrammingStateInternalRepresentation =>
        Pipelines.rawToBe(value.raw).map(read => Read(read.program, Some(read), value.text))
      case value: ProgrammingStateSnapScalaModel => ProgrammingStateConverter.readSnap(value.model, value.metaInformation)
        .map(start => Read(ProgrammingStateBeExpression.of(start, value.availableDependencies)))
      case value: ProgrammingStateBeExpression => PipelineResult.Succeeded(Read(value))
    })(libraryClasses.apply)
  }.cached(Some(32))

  /** The step of a conversion to a language without a writer: the shared tree itself, or a language that has none. */
  private val treeInfo = PipelineStepInfo("be-expression-state", PipelineLayer.BeExpression, "Take the shared tree", "Den gemeinsamen Baum nehmen")

  /** A read state written in `language`, converter 3 ([[ProgrammingStateInternalRepresentation.of]],
    * [[ProgrammingStateSnapScalaModel.of]]), reporting what the language's writer loses ([[LanguageWriter.diagnostics]]).
    * A part kept as written in another language has no form in `language` and fails it ([[withoutForm]]).
    */
  private def writing(language: ProgrammingLanguage): SyncPipeline[Read, ProgrammingState] =
    Pipeline.syncFromFunction(LanguageWriter.forLanguage(language).fold(treeInfo)(_.stepInfo)) { (read: Read) =>
      withoutForm(read, language).fold[StepResult[ProgrammingState]](StepResult.Succeeded(written(read.program, language),
        LanguageWriter.forLanguage(language).toVector.flatMap(_.diagnostics(read.program))))(StepResult.Failed(_))
    }

  private def written(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): ProgrammingState = language match {
    case AppLanguage.Python | AppLanguage.Java => ProgrammingStateInternalRepresentation.of(program, language)
    case AppLanguage.SnapLanguage => ProgrammingStateSnapScalaModel.of(program).persistent
    case AppLanguage.EvaLanguage => program
    case other => throw UnsupportedOperationException(s"Programming language '$other' cannot be converted.")
  }

  /** The first part of `read` without a form in `target`: unfinished or unsupported source keeps its text within its
    * own language, but has no form in another one. Its kind and, for a text state, its position; where reading reported
    * why, at the part or at the member that made it unsupported (an overloaded method of a class), that report's message
    * in each language and its place describe the failure.
    */
  private def withoutForm(read: Read, target: ProgrammingLanguage): Option[PipelineDiagnostic] = {
    def firstLine(fragment: String) = fragment.trim.linesIterator.nextOption().getOrElse("").trim
    read.program.expression.subtree.collectFirst {
      case value @ BeExpressionUnparsable(fragment, reason, Some(origin)) if origin != target =>
        (value, ProgrammingConversionKind.Unparsable, reason, s"$reason: ${firstLine(fragment)}")
      case value @ BeExpressionUnsupported(fragment, Some(origin), reason, _) if origin != target =>
        (value, ProgrammingConversionKind.UnsupportedConstruct, reason,
          if reason.nonEmpty then s"$reason: ${firstLine(fragment)}" else s"${firstLine(fragment)} has no form in $target.")
    }.map { (value, kind, reason, message) =>
      val span = read.reading.flatMap(_.sourceOrigins.get(SourceIdentity[BeExpression](value)))
      val reported = read.reading.toVector.flatMap(_.appliedPatterns).find(applied => reason.nonEmpty &&
        applied.description.getInLanguage(English).endsWith(reason) && applied.location.exists(found => span.exists(_.contains(found.span))))
      val location = reported.flatMap(_.location).orElse(span.map(PipelineLocation(None, _)))
      val lines = SourceLines(read.text)
      PipelineDiagnostic(reported.fold(LanguageMap.universalMap[HumanLanguage](message))(_.description), location, conversion = Some(
        ProgrammingConversionError(kind, location.map(_.span.startLine), location.map(found => lines.column(found.span.start)), location.map(_.span))))
    }
  }

  /** `state` in its own language: itself, a Snap project without its generated images, the shared tree once read. */
  private def own(state: ProgrammingState): PipelineResult[ProgrammingState] = state match {
    case value: ProgrammingStateSnapScalaModel => PipelineResult.Succeeded(value.persistent)
    case value: ProgrammingStateBeExpression => reading(value).map(_.program)
    case value => PipelineResult.Succeeded(value)
  }

  /** A state in a language, kept per state and language: itself in its own language ([[own]]), otherwise [[reading]]
    * with what it applied and reported, then the target language's [[writing]] step.
    */
  val converting: SyncPipeline[(ProgrammingState, ProgrammingLanguage), ProgrammingState] =
    new SyncPipeline[(ProgrammingState, ProgrammingLanguage), ProgrammingState] {
      override val steps: Vector[PipelineStepInfo] = reading.steps ++ LanguageWriter.all.map(_.stepInfo) :+ treeInfo
      override def apply(input: (ProgrammingState, ProgrammingLanguage)): PipelineResult[ProgrammingState] = {
        val (state, language) = input
        if language == state.associatedLanguage then own(state) else Pipeline.continue(reading(state))(writing(language).apply)
      }
    }.cached(Some(32))
}
