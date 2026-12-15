package it.evadid.workbook.interactions.slideshow


import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.Serializer
import it.evadid.core.util.io.serializer.DefaultSerializer
import it.evadid.workbook.abstractions.WorkbookDisplayElement
import it.evadid.workbook.interactions.slideshow.SlideshowState.*
import it.evadid.workbook.serialization.WorkbookElementReference
import upickle.default.*

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import java.time.Instant

/**
 * Stores the interaction history for a slideshow without owning any UI rendering details.
 * Transition recording lives here so renderers only decide when navigation happened while the model decides how that navigation is represented.
 */
case class SlideshowState(
                           allPanels: Seq[WorkbookElementReference],
                           events: Set[SlideshowProceededEvent]
                         ) derives ReadWriter {

  lazy val seenPanels: Set[WorkbookElementReference] = events.flatMap(state => List(state.newPanel, state.oldPanel)).toSet

  lazy val unseenPanels: Set[WorkbookElementReference] = allPanels.filter(curPanel => !seenPanels.contains(curPanel)).toSet

  private lazy val eventsSorted: Seq[SlideshowProceededEvent] = events.toList.sortBy(_.proceededAt)

  /**
   * Records that the user moved from one panel index to another and returns the updated slideshow state.
   * Both indices are resolved against `allPanels`, keeping event creation tied to the model's panel list rather than to a specific renderer.
   */
  def recordTransitionByIndex(oldPanelIndex: Int, newPanelIndex: Int, proceededAt: Instant = Instant.now()): SlideshowState = {
    val event = SlideshowProceededEvent(allPanels(oldPanelIndex), allPanels(newPanelIndex), proceededAt)
    copy(events = events + event)
  }

  def timestampsWhereUserSwitchedFromOrToPanel(panel: WorkbookDisplayElement): Set[Instant] =
    timestampsWhereUserSwitchedFromPanel(panel) ++ timestampsWhereUserSwitchedToPanel(panel)

  private def timestampsWhereUserSwitchedFromPanel(panel: WorkbookDisplayElement): Set[Instant] =
    eventsSorted.filter(_.oldPanel == panel.asRef).map(_.proceededAt).toSet

  private def timestampsWhereUserSwitchedToPanel(panel: WorkbookDisplayElement): Set[Instant] =
    eventsSorted.filter(_.newPanel == panel.asRef).map(_.proceededAt).toSet

  def serializer(): Serializer[SlideshowState] = new Serializer[SlideshowState] {
    override def serialize(obj: SlideshowState): String = JsonText.write(obj)

    override def deserialize(str: String): SlideshowState = JsonText.read(str)
  }

}

object SlideshowState {


  case class SlideshowProceededEvent(oldPanel: WorkbookElementReference, newPanel: WorkbookElementReference, proceededAt: Instant) derives ReadWriter {

  }

  // Hand-written: the events are written in one order, for the answer's fingerprint (DefaultSerializer.canonicalSet).
  private given ReadWriter[Set[SlideshowProceededEvent]] = DefaultSerializer.canonicalSet(readwriter[SlideshowProceededEvent])

}
