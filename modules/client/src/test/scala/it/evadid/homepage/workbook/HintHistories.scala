package it.evadid.homepage.workbook

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat}
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.history.InteractionHistory
import java.time.Instant

/** Hints recorded in a history as the hint request path records them, for tests of what the views show. */
object HintHistories {
  def requested[F <: InteractionFormat](history: InteractionHistory[F], state: InteractionFormat.State[F], entity: FeedbackEntity,
                                           at: Instant): InteractionHistory[F] =
    history.addFeedbackRequest(InteractionFormat.hintSource(history.format, entity), state, at)

  def shown[F <: InteractionFormat](history: InteractionHistory[F], state: InteractionFormat.State[F], text: LanguageMap[HumanLanguage],
                                       entity: FeedbackEntity, at: Instant): InteractionHistory[F] =
    ended(history, state, entity, at, FeedbackOutcome.Completed(Hint(text, entity, None)))

  def failed[F <: InteractionFormat](history: InteractionHistory[F], state: InteractionFormat.State[F], detail: String,
                                        entity: FeedbackEntity, at: Instant): InteractionHistory[F] =
    ended(history, state, entity, at, FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Internal, detail), None))

  private def ended[F <: InteractionFormat](history: InteractionHistory[F], state: InteractionFormat.State[F], entity: FeedbackEntity,
                                               at: Instant, outcome: FeedbackOutcome[Hint[InteractionFormat.Scaffolding[F]]]): InteractionHistory[F] =
    history.addFeedback(FeedbackRecord(InteractionFormat.hintSource(history.format, entity), history.referenceOf(state), outcome, at))
}
