package it.evadid.workbook.reports

import it.evadid.workbook.sync.destination.SyncDestinationDefinition

/** Confirmation requires the latest answer and all associated feedback events at the destination. */
case class InteractionSyncReport[RW](allSyncDestinations: Set[RW], destinationsWithSufficientWrites: Set[RW]) {
  /** Each place the answer syncs to (`definition` of a destination) and whether it confirmed the answer, in the order of
    * the settings ([[SyncDestinationDefinition.standard]]), any other place after them.
    */
  def summary(definition: RW => SyncDestinationDefinition): InteractionSyncReport.Summary =
    InteractionSyncReport.Summary(allSyncDestinations.toSeq
      .map(destination => InteractionSyncReport.Place(definition(destination), destinationsWithSufficientWrites.contains(destination)))
      .sortBy(place => SyncDestinationDefinition.standard.indexOf(place.definition) match {
        case -1 => SyncDestinationDefinition.standard.size
        case index => index
      }))
}

object InteractionSyncReport {
  /** Whether the answer syncs anywhere, and how many places confirmed it. */
  enum Status {
    case Disabled, Unsynced, Partial, Synced
  }

  /** A place the answer syncs to and whether it confirmed the answer. */
  final case class Place(definition: SyncDestinationDefinition, confirmed: Boolean)

  /** The places an answer syncs to; no place means sync is off. */
  final case class Summary(places: Seq[Place]) {
    def total: Int = places.size
    def confirmed: Int = places.count(_.confirmed)
    def status: Status =
      if total == 0 then Status.Disabled
      else if confirmed == 0 then Status.Unsynced
      else if confirmed == total then Status.Synced
      else Status.Partial
  }
}
