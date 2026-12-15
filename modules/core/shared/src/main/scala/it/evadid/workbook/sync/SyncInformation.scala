package it.evadid.workbook.sync

import it.evadid.workbook.sync.destination.{SyncDestinationDefinition, SyncDestinationHistoryHandler}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
import upickle.default.*

/** A configured destination. What it receives follows from its kind, not from configuration: servers receive every
  * settled (non-TEMPORARY) answer with its feedback; the browser stores keep the whole history or only the latest
  * answer ([[LocalRetention]]) and remove what they no longer keep.
  */
case class SyncInformation(syncDestination: SyncDestinationDefinition) derives ReadWriter {

  def withoutCredentials: SyncInformation = copy(syncDestination = syncDestination.withoutCredentials)

  def forContext(context: UsageContext, resolver: SyncDestinationDefinition => SyncDestinationHistoryHandler): SyncInformationWithContext = SyncInformationWithContext(this, context, resolver)

  /** The events the destination receives and reports. */
  def strategy: EventSyncStrategy = syncDestination match {
    case _: SyncDestinationBasedOnHistoryDatabase => EventSyncStrategy.SYNC_SETTLED
    case local: LocalIndexedDbSyncDefinition => local.retention match {
      case LocalRetention.KEEP_ALL => EventSyncStrategy.SYNC_EVERYTHING
      case LocalRetention.KEEP_LAST => EventSyncStrategy.SYNC_LAST
    }
    case _: LocalStorageSyncDefinition => EventSyncStrategy.SYNC_LAST
  }

  /** Whether the destination keeps only [[strategy]]'s selection: the browser stores do, servers keep what they get. */
  def keepsOnlySelection: Boolean = !syncDestination.isRemote
}
