package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.distribution.command.SerializedException
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.parsing.source.SourceSpan

/** A step's stable identity: a literal, never a class name, as it also names the step to workers. */
final case class PipelineStepId(value: String)

/** An atomic step's identity and its description for the UI. */
final case class PipelineStepInfo(id: PipelineStepId, description: LanguageMap[HumanLanguage])

/** Where a diagnostic applies: a span of a module, when the step knows the module (syntax trees do through their nodes'
  * origins; the neutral layer and the binder only keep spans).
  */
final case class PipelineLocation(module: Option[ModuleId], span: SourceSpan)

object PipelineLocation {
  /** The location of the text a node stands for. */
  def of(origin: it.evadid.vm.conversion.layer.Origin): PipelineLocation = PipelineLocation(Some(origin.module), origin.span)
}

/** What a diagnostic reports: a message (a warning or error), or a pattern the step applied
  * ([[it.evadid.vm.conversion.layer.AppliedPattern]]).
  */
enum PipelineDiagnosticKind {
  case Message, AppliedPattern
}

/** A translatable warning or error, located where the step knows the place. A failure to convert a program keeps its
  * conversion error.
  */
final case class PipelineDiagnostic(message: LanguageMap[HumanLanguage], location: Option[PipelineLocation] = None,
    cause: Option[SerializedException] = None, conversion: Option[it.evadid.vm.code.errors.ProgrammingConversionError] = None,
    kind: PipelineDiagnosticKind = PipelineDiagnosticKind.Message) {
  /** This diagnostic as the conversion error callers of converters expect. */
  def toConversionException: it.evadid.vm.code.errors.ProgrammingConversionException =
    new it.evadid.vm.code.errors.ProgrammingConversionException(message.getInLanguage(it.evadid.core.datastructures.language.AppLanguage.English),
      conversion.getOrElse(it.evadid.vm.code.errors.ProgrammingConversionError(it.evadid.vm.code.errors.ProgrammingConversionKind.UnsupportedConstruct,
        location.map(_.span.startLine), None, location.map(_.span))))
}

object PipelineDiagnostic {
  def fromException(error: Throwable): PipelineDiagnostic = {
    val message = LanguageMap.universalMap[HumanLanguage](Option(error.getMessage).getOrElse(error.toString))
    error match {
      case failure: it.evadid.vm.code.errors.ProgrammingConversionException =>
        PipelineDiagnostic(message, failure.error.span.map(PipelineLocation(None, _)), Some(SerializedException(failure)), Some(failure.error))
      case other => PipelineDiagnostic(message, cause = Some(SerializedException(other)))
    }
  }
}

/** The warnings of one step. */
final case class StepDiagnostics(step: PipelineStepId, diagnostics: Vector[PipelineDiagnostic])

/** What an atomic step's function returns; the pipeline attributes its diagnostics to the step. Unfinished input
  * usually succeeds, with placeholders in the output and warnings.
  */
sealed trait StepResult[+O]

object StepResult {
  final case class Succeeded[+O](output: O, warnings: Vector[PipelineDiagnostic] = Vector.empty) extends StepResult[O]
  final case class Failed(error: PipelineDiagnostic, warnings: Vector[PipelineDiagnostic] = Vector.empty) extends StepResult[Nothing]
}

/** A pipeline's outcome with every step's warnings in step order; a failure names the step that failed. */
sealed trait PipelineResult[+O] {
  def warnings: Vector[StepDiagnostics]

  def toOption: Option[O] = this match {
    case PipelineResult.Succeeded(output, _) => Some(output)
    case _: PipelineResult.Failed => None
  }

  /** The output, or the failure as the conversion error it names. */
  def toEither: Either[it.evadid.vm.code.errors.ProgrammingConversionException, O] = this match {
    case PipelineResult.Succeeded(output, _) => Right(output)
    case PipelineResult.Failed(_, error, _) => Left(error.toConversionException)
  }

  /** The output; a failure is thrown as the conversion error it names. */
  def orThrow: O = toEither.fold(error => throw error, identity)

  /** The output transformed by `transform`, the warnings kept. */
  def map[T](transform: O => T): PipelineResult[T] = this match {
    case PipelineResult.Succeeded(output, warnings) => PipelineResult.Succeeded(transform(output), warnings)
    case failed: PipelineResult.Failed => failed
  }

  /** This result after the `earlier` steps' warnings. */
  def afterWarnings(earlier: Vector[StepDiagnostics]): PipelineResult[O] = if earlier.isEmpty then this else this match {
    case succeeded: PipelineResult.Succeeded[O] => succeeded.copy(warnings = earlier ++ succeeded.warnings)
    case failed: PipelineResult.Failed => failed.copy(warnings = earlier ++ failed.warnings)
  }
}

object PipelineResult {
  final case class Succeeded[+O](output: O, warnings: Vector[StepDiagnostics] = Vector.empty) extends PipelineResult[O]
  final case class Failed(step: PipelineStepId, error: PipelineDiagnostic, warnings: Vector[StepDiagnostics] = Vector.empty)
      extends PipelineResult[Nothing]

  /** `result` of the step `step`. */
  def of[O](step: PipelineStepId, result: StepResult[O]): PipelineResult[O] = {
    def attributed(warnings: Vector[PipelineDiagnostic]) = Option.when(warnings.nonEmpty)(StepDiagnostics(step, warnings)).toVector
    result match {
      case StepResult.Succeeded(output, warnings) => Succeeded(output, attributed(warnings))
      case StepResult.Failed(error, warnings) => Failed(step, error, attributed(warnings))
    }
  }
}

object PipelineStepInfo {
  /** A step with its English and German description (other languages fall back to English). */
  def apply(id: String, english: String, german: String): PipelineStepInfo = {
    import it.evadid.core.datastructures.language.AppLanguage.{English, German}
    PipelineStepInfo(PipelineStepId(id), LanguageMap.mapBasedLanguageMapWithFallback(Map[HumanLanguage, String](English -> english, German -> german), english))
  }
}

object PipelineMessage {
  /** An English and German message (other languages fall back to English). */
  def apply(english: String, german: String): LanguageMap[HumanLanguage] = {
    import it.evadid.core.datastructures.language.AppLanguage.{English, German}
    LanguageMap.mapBasedLanguageMapWithFallback(Map[HumanLanguage, String](English -> english, German -> german), english)
  }
}
