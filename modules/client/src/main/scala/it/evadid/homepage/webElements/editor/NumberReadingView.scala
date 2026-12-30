package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.number.ReadNumber
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.abstractions.grading.NumberReading

/** Shows how a field that accepts a number reads what is typed ([[NumberReading]]); hidden while it reads no number. */
object NumberReadingView {
  def element(fullInfo: FullInfo, typed: Signal[String]): HtmlElement = {
    val reading = fullInfo.signals.texts.combineWith(typed).map((texts, text) => ReadNumber.parse(text).map(NumberReading.text(_, texts)))
    span(cls := "number-reading", aria.live := "polite", hidden <-- reading.map(_.isEmpty), child.text <-- reading.map(_.getOrElse("")))
  }
}
