package it.evadid.workbook.interactions.slideshow

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.state.GdpDeployedData
import it.evadid.workbook.serialization.WorkbookElementReference
import upickle.default.*

import scala.util.Try

/** A slideshow's answer: the slide it shows. Which slides were seen is what its history recorded
  * ([[SlideshowGrader]]); the answer holds no record of the navigation.
  */
final case class SlideshowState(shownPanel: WorkbookElementReference)

object SlideshowState {
  private val current: ReadWriter[SlideshowState] = macroRW

  /** The answers the version deployed for the GdP course wrote are read after the current reader failed
    * ([[GdpDeployedData.slideshowState]]).
    */
  given ReadWriter[SlideshowState] = readwriter[ujson.Value].bimap[SlideshowState](
    state => writeJs(state)(using current),
    json => Try(JsonText.read[SlideshowState](json)(using current))
      .fold(failure => GdpDeployedData.slideshowState(json).getOrElse(throw failure), identity))
}
