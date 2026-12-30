package it.evadid.workbook.interactions.compression

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.{AnswersInHistoryGrader, GradingImportance, WorkbookInteractionGrader}
import it.evadid.workbook.elements.WorkbookContent
import upickle.default.*
import upickle.implicits.key

/** A goal the learner reaches once while experimenting: some state the history recorded meets it, even if the
  * learner changed the experiment afterwards. [[description]] names the goal's text in the compression language map.
  */
enum CompressionChallenge(val description: LanguageMapContentId) derives ReadWriter {
  /** A text of at least five characters whose tuples take at most half its characters. */
  @key("RunLengthSave50") case RunLengthSave50 extends CompressionChallenge(CompressionText.source("widget.rle.challenges.save50"))
  /** A text of at least five characters whose tuples take more characters than the text. */
  @key("RunLengthNegativeSaving") case RunLengthNegativeSaving extends CompressionChallenge(CompressionText.source("widget.rle.challenges.negativeSaving"))
  /** A run of at least ten equal characters. */
  @key("RunLengthLongRun") case RunLengthLongRun extends CompressionChallenge(CompressionText.source("widget.rle.challenges.longRun"))
  /** The estimated file is at most a fifth of the original. */
  @key("ImageSmallFile") case ImageSmallFile extends CompressionChallenge(CompressionText.source("lossy.task3.challenge1"))
  /** Brightness blocks of at most 4 × 4 pixels keep the face recognisable. */
  @key("ImageFaceDetails") case ImageFaceDetails extends CompressionChallenge(CompressionText.source("lossy.task3.challenge2"))
  /** Colour blocks of at most 32 × 32 pixels keep the eye colour recognisable. */
  @key("ImageEyeColour") case ImageEyeColour extends CompressionChallenge(CompressionText.source("lossy.task3.challenge3"))

  /** Whether `state` meets the goal; a state of another experiment never does. */
  def isMet(state: CompressionExperiment): Boolean = (this, state) match {
    case (RunLengthSave50, v: RunLengthText) => v.originalCharacters >= 5 && v.encodedCharacters <= v.originalCharacters * 0.5
    case (RunLengthNegativeSaving, v: RunLengthText) => v.originalCharacters >= 5 && v.encodedCharacters > v.originalCharacters
    case (RunLengthLongRun, v: RunLengthText) => v.runs.exists(_.count >= 10)
    case (ImageSmallFile, v: ImageBlocks) => v.estimatePercent <= 20
    case (ImageFaceDetails, v: ImageBlocks) => v.luminanceBlock <= 4
    case (ImageEyeColour, v: ImageBlocks) => v.chromaBlock <= 32
    case _ => false
  }
}

/** Whether the experiment's history reached `challenge` once ([[CompressionChallenge]]). */
final case class CompressionChallengeGrader(challenge: CompressionChallenge) extends AnswersInHistoryGrader[CompressionExperiment]
  derives ReadWriter {
  def persistedName: String = CompressionChallengeGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def conditions: Seq[CompressionExperiment => Boolean] = List(challenge.isMet)

  override protected def feedback(met: Int, total: Int): Option[WorkbookContent] = None
}

object CompressionChallengeGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[CompressionChallengeGrader] = WorkbookInteractionGrader.codec("CompressionChallengeGrader")
}
