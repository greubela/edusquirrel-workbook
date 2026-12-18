package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.{MessageArg, MessageText}
import it.evadid.workbook.abstractions.InteractionEditorLabel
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
final case class PipelineStepInfo(id: PipelineStepId, layer: PipelineLayer, description: MessageText)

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
final case class PipelineDiagnostic(message: MessageText, location: Option[PipelineLocation] = None,
    cause: Option[SerializedException] = None, conversion: Option[ProgrammingConversionError] = None,
    kind: PipelineDiagnosticKind = PipelineDiagnosticKind.Message) {
  /** The message without a language, for logs and technical details ([[MessageText.technical]]). */
  def text: String = message.technical

  /** This diagnostic as the conversion error callers of converters expect. */
  def toConversionException: ProgrammingConversionException =
    new ProgrammingConversionException(message,
      conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct,
        location.map(_.span.startLine), None, location.map(_.span))))
}

object PipelineDiagnostic {
  def fromException(error: Throwable): PipelineDiagnostic = {
    val message = MessageText.Untranslated(Option(error.getMessage).getOrElse(error.toString))
    error match {
      case failure: ProgrammingConversionException =>
        PipelineDiagnostic(failure.text, failure.error.span.map(PipelineLocation(None, _)), Some(SerializedException(failure)), Some(failure.error))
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
  /** A step of `layer`, described by its entry `Message-Step-<id>` ([[Messages.step]]). */
  def apply(id: String, layer: PipelineLayer): PipelineStepInfo = PipelineStepInfo(PipelineStepId(id), layer, Messages.step(id))
}

/** The texts core names ([[MessageText]]): entries `Message-<key>` of the `interactionEditor` language maps, with the
  * values of their places in order ([docs/messages.md](../../../../../../../../../../docs/messages.md#translations)).
  */
object Messages {
  /** The entry `Message-<key>` with `args`, one for each place in order. */
  def apply(key: String, args: MessageArg*): MessageText =
    MessageText.Entry(InteractionEditorLabel.Message(key), args.toVector)

  /** A pipeline step's description, `Message-Step-<id>`. */
  def step(id: String): MessageText = apply(s"Step-$id")

  /** A pattern's description, `Message-Pattern-<id>`. */
  def pattern(id: String): MessageText = apply(s"Pattern-$id")

  /** A behavior difference's description, `Message-Difference-<id>`. */
  def difference(id: String): MessageText = apply(s"Difference-$id")

  /** Code (or a name) shown as written. */
  def code(text: String): MessageArg = MessageArg.Code(text)

  /** A number. */
  def number(value: Int): MessageArg = MessageArg.Number(value)

  /** Another text. */
  def text(value: MessageText): MessageArg = MessageArg.Text(value)

  /** A part reading keeps unsupported, with its `reason`: `Message-NotSupported`. */
  def notSupported(reason: MessageText): MessageText = apply("NotSupported", text(reason))

  /** Whether `message` is a [[notSupported]] report. */
  def isNotSupported(message: MessageText): Boolean = message match {
    case MessageText.Entry(id, _) => id == InteractionEditorLabel.Message("NotSupported")
    case _ => false
  }

  /** Other texts joined by `separator`. */
  def texts(values: Seq[MessageText], separator: String): MessageArg = MessageArg.Texts(values.toVector, separator)
}
