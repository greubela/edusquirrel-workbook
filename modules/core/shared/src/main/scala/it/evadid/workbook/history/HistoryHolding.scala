package it.evadid.workbook.history

import it.evadid.workbook.abstractions.{InteractionFormat, StateReference}
import it.evadid.workbook.history.events.{EventId, EventKind, EventMetadata, Restoration}

/** Which contents of a history are held in memory: the one rule, applied to every history after a read, a change of
  * the view and in idle time ([[it.evadid.workbook.control.InteractionSync.hold]]). Every event stays known by its
  * metadata ([[it.evadid.workbook.sync.remote.RemoteHistoryCache.CacheState.metadataHistory]]); only contents are
  * released and loaded again.
  *
  * Always held: the latest answer and every event a destination still misses (`unconfirmed`). Wanted besides: the first
  * [[HistoryHolding.Limits.keepFirst]] and the last [[HistoryHolding.Limits.keepLast]] answers and, where the current
  * answer is a restoration, the [[HistoryHolding.Limits.keepLast]] steps up to the one it restored and the step after it,
  * so that back and forward find their targets at once; each with its feedback. Without a restoration, back's target
  * (the step before the latest) is among the last answers. Answers known without a reference (a destination of an
  * earlier version) are loaded once, so that they compare by reference from then on.
  *
  * Contents are released only above a threshold of held answers, so that switching sections back and forth reloads
  * nothing: [[HistoryHolding.Limits.reduceInViewAbove]] for an exercise in view, otherwise
  * [[HistoryHolding.Limits.reduceOutOfViewAbove]]. A reduction keeps the wanted answers.
  */
object HistoryHolding {
  final case class Limits(keepFirst: Int, keepLast: Int, reduceInViewAbove: Int, reduceOutOfViewAbove: Int)

  object Limits {
    /** A 300-line program is about 16 KB per answer: 200 answers hold about 3 MB, the 22 kept about 0.4 MB. */
    val default: Limits = Limits(keepFirst = 2, keepLast = 20, reduceInViewAbove = 200, reduceOutOfViewAbove = 50)
  }

  /** The contents to release and those to load. */
  final case class Decision(release: Set[EventId], load: Set[EventId])

  /** The decision for `history` (the held events) among `known` (every event known, held ones included). */
  def decide[F <: InteractionFormat](history: InteractionHistory[F], known: Map[EventId, EventMetadata], unconfirmed: Set[EventId],
      inView: Boolean, limits: Limits = Limits.default): Decision = {
    val held = history.metadata
    val all = known ++ held
    val answers = all.values.filter(_.kind == EventKind.Answer).toVector.sortBy(EventMetadata.order)
    val latest = InteractionHistory.latestBy(answers)(identity)
    // The navigation's steps are the answers that restore none ([[AnswerNavigation]]).
    val steps = answers.filter(_.restoredFrom.isEmpty)
    val restored = latest.flatMap(_.restoredFrom).flatMap(_.eventId).map(id => steps.indexWhere(_.eventId == id)).filter(_ >= 0)
    val window = restored.fold(Vector.empty[EventMetadata])(index => steps.slice(index - limits.keepLast + 1, index + 2))
    val wanted = (answers.take(limits.keepFirst) ++ answers.takeRight(limits.keepLast) ++ latest ++ window).map(_.eventId).toSet

    def withFeedback(ids: Set[EventId]): Set[EventId] = {
      val references: Set[StateReference] = ids.flatMap(all.get).flatMap(_.reference)
      ids ++ all.values.filter(event => event.kind != EventKind.Answer && event.reference.exists(references)).map(_.eventId)
    }

    val unreferenced = answers.filter(answer => answer.reference.isEmpty && !held.contains(answer.eventId)).map(_.eventId)
    val load = withFeedback(wanted) ++ unreferenced -- held.keySet
    val heldAnswers = held.values.count(_.kind == EventKind.Answer)
    val threshold = if inView then limits.reduceInViewAbove else limits.reduceOutOfViewAbove
    val release = if heldAnswers <= threshold then Set.empty[EventId] else {
      val keptAnswers = held.values.filter(event => event.kind == EventKind.Answer && (wanted(event.eventId) || unconfirmed(event.eventId))).map(_.eventId).toSet
      held.keySet -- withFeedback(keptAnswers) -- unconfirmed -- held.values.filter(event => event.kind != EventKind.Answer && event.reference.isEmpty).map(_.eventId)
    }
    Decision(release, load)
  }
}
