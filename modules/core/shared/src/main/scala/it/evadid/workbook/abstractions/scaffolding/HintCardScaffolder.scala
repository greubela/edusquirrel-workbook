package it.evadid.workbook.abstractions.scaffolding

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.workbook.abstractions.feedback.{FeedbackRecord, FeedbackSource}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, ScaffolderReference}

import scala.concurrent.{ExecutionContext, Future}

/** The author's hint cards of a task, shown one after another: each request on the answer gives the next card, whatever
  * the answer ([[hintSteps]]), until all are shown. A card is any language-file content (formatted text, code, an
  * image); its hint holds it in every language of the workbook as it was when shown, so that it stays readable when the
  * learner changes the language, and views show it as workbook content. Derived content such as a live view cannot be
  * saved this way, so cards do not support it. A hint carries no data, so it fits any format.
  */
final case class HintCardScaffolder[T, GA, SA](cards: Seq[LanguageMapContentId]) extends WorkbookInteractionScaffolder[T, GA, SA] {
  require(cards.nonEmpty, "Hint cards need a card")

  def persistedName: String = HintCardScaffolder.kind.persistedName

  override def scaffoldingEntity: FeedbackEntity = FeedbackEntity.AuthoredEntity

  override def hintSteps: Option[Int] = Some(cards.size)

  override def handleFeedbackGeneration(currentState: T, request: HintRequest, evidence: ScaffoldingEvidence.Reader[T, GA, SA],
      contextInformation: ExecutionContextInformation): Future[Hint[SA]] = {
    given ExecutionContext = contextInformation.futureExecutionContext

    val shown = HintCardScaffolder.shown(reference, evidence().hints)
    cards.lift(shown) match {
      case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, "Every hint card is shown"))
      case Some(card) => contextInformation.languageTexts match {
        case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, "Hint cards need the language-map texts"))
        case Some(texts) => texts.currentValueOrWaitForUpdate.map(_.translations(card)
          .filter(_.availableLanguages.nonEmpty)
          .fold(throw SerializedException.failed(FailureCause.Unavailable, s"Missing hint card: ${card.fullId}"))(
            Hint(_, FeedbackEntity.AuthoredEntity, None)))
      }
    }
  }
}

object HintCardScaffolder {
  val kind: WorkbookInteractionScaffolder.Kind = WorkbookInteractionScaffolder.kind[HintCardScaffolder[?, ?, ?]]("HintCardScaffolder")

  /** How many cards of the scaffolder `scaffolder` refers to `hints` show: its completed ones. */
  def shown(scaffolder: ScaffolderReference, hints: Seq[FeedbackRecord[?]]): Int =
    hints.count(record => (record.source match {
      case source: FeedbackSource.Hint[?] => source.scaffolder == scaffolder
      case _ => false
    }) && record.outcome.completed)
}
