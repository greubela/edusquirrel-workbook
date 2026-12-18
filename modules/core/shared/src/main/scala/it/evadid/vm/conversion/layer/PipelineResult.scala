package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.distribution.command.SerializedException
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.project.ModuleId
import upickle.default.{ReadWriter, readwriter}
import upickle.implicits.key

/** A step's stable identity: a literal, never a class name, as it also names the step to workers. */
final case class PipelineStepId(value: String)

object PipelineStepId {
  given ReadWriter[PipelineStepId] = readwriter[String].bimap(_.value, PipelineStepId(_))
}

/** The layer a step's output belongs to, in pipeline order ([LAYERED_PIPELINE.md](../../../../../../../../../../tmp/pipeline-refactor/LAYERED_PIPELINE.md)
  * B.1); results group their steps' diagnostics by it ([[PipelineResult.byLayer]]). A view of a layer (declarations,
  * the layout-free comparison) belongs to the layer it reads; writing a BeExpression in a language is [[Writing]].
  */
enum PipelineLayer(val id: String) {
  case Raw extends PipelineLayer("raw")
  case Parsed extends PipelineLayer("parsed")
  case Normalized extends PipelineLayer("normalized")
  case Adjusted extends PipelineLayer("adjusted")
  case LanguageIndependent extends PipelineLayer("language-independent")
  case BeExpression extends PipelineLayer("be-expression")
  case Writing extends PipelineLayer("writing")
}

object PipelineLayer {
  /** Written as its id. */
  given ReadWriter[PipelineLayer] = readwriter[String].bimap(_.id, id =>
    values.find(_.id == id).getOrElse(throw IllegalArgumentException(s"Unknown pipeline layer: $id")))
}

/** An atomic step's identity, the layer it produces and its description for the UI. */
final case class PipelineStepInfo(id: PipelineStepId, layer: PipelineLayer, description: LanguageMap[HumanLanguage])

/** Where a diagnostic applies: a span of a module, when the step knows the module (syntax trees do through their nodes'
  * origins; the neutral layer and the binder only keep spans).
  */
final case class PipelineLocation(module: Option[ModuleId], span: SourceSpan) derives ReadWriter

object PipelineLocation {
  /** The location of the text a node stands for. */
  def of(origin: Origin): PipelineLocation = PipelineLocation(Some(origin.module), origin.span)
}

/** What a diagnostic reports. */
enum PipelineDiagnosticKind derives ReadWriter {
  /** A warning or error. */
  @key("message")
  case Message
  /** Something of the input the step's output cannot hold (what a written language cannot express): the output
    * behaves differently ([[PipelineResult.losesFunctionality]]).
    */
  @key("loss")
  case Loss
  /** An automatic transformation: the step applied the pattern `pattern`, whose change is `relevant` or not
    * ([[PatternInfo.relevant]], [[it.evadid.vm.conversion.layer.AppliedPattern]]).
    */
  @key("applied-pattern")
  case AppliedPattern(pattern: PatternId, relevant: Boolean)
  /** A supported construct that computes otherwise than the language as written ([[BehaviorDifference]]), `silent` or
    * not. Editors show it as a warning; it is no change of the program, no message and no loss.
    */
  @key("behavior-difference")
  case Differs(difference: BehaviorDifferenceId, silent: Boolean)
}

/** A translatable warning or error, located where the step knows the place. A failure to convert a program keeps its
  * conversion error.
  */
final case class PipelineDiagnostic(message: LanguageMap[HumanLanguage], location: Option[PipelineLocation] = None,
    cause: Option[SerializedException] = None, conversion: Option[ProgrammingConversionError] = None,
    kind: PipelineDiagnosticKind = PipelineDiagnosticKind.Message) {
  /** The message in English, for logs and technical details. */
  def text: String = message.getInLanguage(AppLanguage.English)

  /** This diagnostic as the conversion error callers of converters expect. */
  def toConversionException: ProgrammingConversionException =
    new ProgrammingConversionException(text,
      conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct,
        location.map(_.span.startLine), None, location.map(_.span))))
}

object PipelineDiagnostic {
  def fromException(error: Throwable): PipelineDiagnostic = {
    val message = LanguageMap.universalMap[HumanLanguage](Option(error.getMessage).getOrElse(error.toString))
    error match {
      case failure: ProgrammingConversionException =>
        PipelineDiagnostic(message, failure.error.span.map(PipelineLocation(None, _)), Some(SerializedException(failure)), Some(failure.error))
      case other => PipelineDiagnostic(message, cause = Some(SerializedException(other)))
    }
  }
}

/** The warnings of one step. */
final case class StepDiagnostics(step: PipelineStepInfo, diagnostics: Vector[PipelineDiagnostic])

/** What an atomic step's function returns; the pipeline attributes its diagnostics to the step. Unfinished input
  * usually succeeds, with placeholders in the output and warnings.
  */
sealed trait StepResult[+O]

object StepResult {
  final case class Succeeded[+O](output: O, warnings: Vector[PipelineDiagnostic] = Vector.empty) extends StepResult[O]

  final case class Failed(error: PipelineDiagnostic, warnings: Vector[PipelineDiagnostic] = Vector.empty) extends StepResult[Nothing]
}

/** A pipeline's outcome with every step's warnings in step order; a failure names the step that failed. The warnings
  * hold every automatic transformation ([[appliedPatterns]]), every loss and every message, each attributed to its
  * step and thereby to its layer ([[byLayer]]).
  */
sealed trait PipelineResult[+O] {
  def warnings: Vector[StepDiagnostics]

  def toOption: Option[O] = this match {
    case PipelineResult.Succeeded(output, _) => Some(output)
    case _: PipelineResult.Failed => None
  }

  /** The output, or the failure as the conversion error it names. */
  def toEither: Either[ProgrammingConversionException, O] = this match {
    case PipelineResult.Succeeded(output, _) => Right(output)
    case PipelineResult.Failed(_, error, _) => Left(error.toConversionException)
  }

  /** The output; a failure is thrown as the conversion error it names. */
  def orThrow: O = toEither.fold(error => throw error, identity)

  /** Why the pipeline failed, if it did. */
  def failure: Option[PipelineDiagnostic] = this match {
    case PipelineResult.Failed(_, error, _) => Some(error)
    case _ => None
  }

  /** Every step's diagnostics in step order, a failure as the last diagnostic of its step. */
  def stepDiagnostics: Vector[StepDiagnostics] = this match {
    case PipelineResult.Failed(step, error, warnings) => warnings :+ StepDiagnostics(step, Vector(error))
    case _ => warnings
  }

  /** Every diagnostic in step order, a failure included. */
  def diagnostics: Vector[PipelineDiagnostic] = stepDiagnostics.flatMap(_.diagnostics)

  /** The messages, losses and failure, without the patterns the steps applied and the behavior differences they found. */
  def messages: Vector[PipelineDiagnostic] = diagnostics.filter(_.kind match {
    case _: PipelineDiagnosticKind.AppliedPattern | _: PipelineDiagnosticKind.Differs => false
    case _ => true
  })

  /** What students are told about a conversion: the [[messages]] and the relevant changes of the writing patterns
    * (what the target language changes or leaves out, [[it.evadid.vm.conversion.writing.WritingPattern]]), in step order.
    */
  def notices: Vector[PipelineDiagnostic] = stepDiagnostics.flatMap(step => step.diagnostics.filter(_.kind match {
    case PipelineDiagnosticKind.AppliedPattern(_, relevant) => relevant && step.step.layer == PipelineLayer.Writing
    case _: PipelineDiagnosticKind.Differs => false
    case _ => true
  }))

  /** The automatic transformations the steps applied, in order. */
  def appliedPatterns: Vector[AppliedPattern] = AppliedPattern.from(warnings)

  /** Whether the output behaves differently from the input: the pipeline failed, or a step reported a loss. */
  def losesFunctionality: Boolean = failure.nonEmpty || diagnostics.exists(_.kind == PipelineDiagnosticKind.Loss)

  /** The diagnostics grouped by layer, the layers in pipeline order, each layer's steps in step order. */
  def byLayer: Vector[(PipelineLayer, Vector[StepDiagnostics])] =
    PipelineLayer.values.toVector.map(layer => layer -> stepDiagnostics.filter(_.step.layer == layer)).filter(_._2.nonEmpty)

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

  final case class Failed(step: PipelineStepInfo, error: PipelineDiagnostic, warnings: Vector[StepDiagnostics] = Vector.empty)
    extends PipelineResult[Nothing]

  /** `result` of the step `step`. */
  def of[O](step: PipelineStepInfo, result: StepResult[O]): PipelineResult[O] = {
    def attributed(warnings: Vector[PipelineDiagnostic]) = Option.when(warnings.nonEmpty)(StepDiagnostics(step, warnings)).toVector

    result match {
      case StepResult.Succeeded(output, warnings) => Succeeded(output, attributed(warnings))
      case StepResult.Failed(error, warnings) => Failed(step, error, attributed(warnings))
    }
  }
}

object PipelineStepInfo {
  /** A step of `layer` with its English, German and French description (other languages fall back to English). */
  def apply(id: String, layer: PipelineLayer, english: String, german: String, french: String): PipelineStepInfo =
    PipelineStepInfo(PipelineStepId(id), layer, PipelineMessage(english, german, french))
}

object PipelineMessage {
  /** An English, German and French message (other languages fall back to English). */
  def apply(english: String, german: String, french: String): LanguageMap[HumanLanguage] = {
    import it.evadid.core.datastructures.language.AppLanguage.{English, French, German}
    LanguageMap.mapBasedLanguageMapWithFallback(Map[HumanLanguage, String](English -> english, German -> german, French -> french), english)
  }
}
