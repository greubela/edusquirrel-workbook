package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.facades.Algebrite
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.abstractions.grading.NumberReading
import scala.scalajs.concurrent.JSExecutionContext

/** Shows how a field that accepts a number reads what is typed in `mode` ([[NumberReading]]); hidden while it reads no
  * number. It reads again once Algebrite, which reads exactly, has loaded. */
object NumberReadingView {
  private lazy val algebriteLoaded: Signal[Boolean] = Signal.fromFuture(Algebrite.preload())(using JSExecutionContext.queue).map(_.nonEmpty)

  def element(fullInfo: FullInfo, typed: Signal[String], mode: NumberMode): HtmlElement = {
    val reading = fullInfo.signals.texts.combineWith(typed, algebriteLoaded).map((texts, text, _) => mode.read(text).map(NumberReading.text(_, texts)))
    span(cls := "number-reading", aria.live := "polite", hidden <-- reading.map(_.isEmpty), child.text <-- reading.map(_.getOrElse("")))
  }
}
