package it.evadid.workbook.reports

import it.evadid.workbook.sync.WriteFailure
import it.evadid.workbook.sync.destination.SyncDestinationDefinition

/** Confirmation requires the latest answer and all associated feedback events at the destination; `failedWrites` holds,
  * per destination, its last failed write unless a later one succeeded.
  */
case class InteractionSyncReport[RW](allSyncDestinations: Set[RW], destinationsWithSufficientWrites: Set[RW],
    failedWrites: Map[RW, WriteFailure]) {
  /** Each place the answer syncs to (`definition` of a destination) and where it stands, in the order of the settings
    * ([[SyncDestinationDefinition.standard]]), any other place after them.
    */
  def summary(definition: RW => SyncDestinationDefinition): InteractionSyncReport.Summary =
    InteractionSyncReport.Summary(allSyncDestinations.toSeq
      .map(destination => InteractionSyncReport.Place(definition(destination), placeState(destination)))
      .sortBy(place => SyncDestinationDefinition.standard.indexOf(place.definition) match {
        case -1 => SyncDestinationDefinition.standard.size
        case index => index
      }))

  /** A place that confirmed the answer counts as confirmed even if a later write to it failed. */
  private def placeState(destination: RW): InteractionSyncReport.PlaceState =
    if destinationsWithSufficientWrites.contains(destination) then InteractionSyncReport.PlaceState.Confirmed
    else failedWrites.get(destination).fold(InteractionSyncReport.PlaceState.Pending)(InteractionSyncReport.PlaceState.Failed(_))
}

object InteractionSyncReport {
  /** No destination: sync is off. */
  def disabled[RW]: InteractionSyncReport[RW] = InteractionSyncReport(Set.empty, Set.empty, Map.empty)

  /** Whether the answer syncs anywhere, and how many places confirmed it; `Failed`: none did and a write failed. */
  enum Status {
    case Disabled, Unsynced, Failed, Partial, Synced
  }

  /** Where a place stands with the answer: confirmed it, not yet, or its last write failed. */
  enum PlaceState {
    case Confirmed
    case Pending
    case Failed(failure: WriteFailure)
  }

  /** A place the answer syncs to and where it stands with the answer. */
  final case class Place(definition: SyncDestinationDefinition, state: PlaceState) {
    def confirmed: Boolean = state == PlaceState.Confirmed
  }

  /** The places an answer syncs to; no place means sync is off. */
  final case class Summary(places: Seq[Place]) {
    /** This answer's and another's as one: a place confirmed both, else failed one, else one is pending. */
    def and(other: Summary): Summary = Summary((places ++ other.places).groupBy(_.definition).values.map(_.maxBy(_.state match {
      case PlaceState.Confirmed => 0
      case PlaceState.Pending => 1
      case PlaceState.Failed(_) => 2
    })).toSeq.sortBy(place => (places ++ other.places).indexWhere(_.definition == place.definition)))

    def total: Int = places.size

    def confirmed: Int = places.count(_.confirmed)

    def status: Status =
      if total == 0 then Status.Disabled
      else if confirmed == total then Status.Synced
      else if confirmed > 0 then Status.Partial
      else if places.exists(_.state match {
        case PlaceState.Failed(_) => true
        case _ => false
      }) then Status.Failed
      else Status.Unsynced
  }
}
