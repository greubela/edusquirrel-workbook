package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}

/** One change reading a program into the shared tree makes: the pattern (`patternId`), what it does, and the first line
  * of the element it replaces in the program's text (a Java or Python state's `toString`).
  */
final case class ProgramTransformation(patternId: String, description: LanguageMap[HumanLanguage], line: Int) derives ReadWriter

/** What reading a program into the shared tree changes, so editors can show what switching editors or languages does. */
final case class ProgramTransformations(transformations: Vector[ProgramTransformation]) derives ReadWriter

/** Annotates each MAJOR answer with the patterns converter 2 applies to it ([[ProgramTransformations]]), from the same
  * reading that converts it ([[it.evadid.vm.conversion.ProgrammingStateDerivations.appliedPatterns]]).
  */
final case class ProgramTransformationsAnnotator(environment: ProgrammingEnvironment,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_MAJOR)
    extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTransformations] {
  val format: AnnotationFormat[ProgrammingState, ProgramTransformations] = AnnotationFormat.ProgramTransformationsFormat

  def annotate(state: ProgrammingState, execution: ExecutionContextInformation,
      partial: ProgramTransformations => Unit): it.evadid.workbook.abstractions.annotation.AnnotationRun[ProgramTransformations] = {
    given ExecutionContext = execution.futureExecutionContext
    AnnotationRun(Future(ProgramTransformations(state.inEnvironment(environment).appliedPatterns.map(applied =>
      ProgramTransformation(applied.patternId.value, applied.description, applied.span.startLine)).distinct)), () => ())
  }
}
