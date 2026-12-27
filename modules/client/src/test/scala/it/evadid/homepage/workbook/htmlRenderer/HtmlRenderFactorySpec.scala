package it.evadid.homepage.workbook.htmlRenderer

import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSamples}
import munit.FunSuite

/** Element classes are not sealed, so the compiler cannot tell when a registered element type has no renderer: the page
  * would show a placeholder at runtime.
  */
class HtmlRenderFactorySpec extends FunSuite {
  /** Types rendered by something else: the workbook and its sections as the page, a chat by its GPT element. */
  private val renderedElsewhere = Set("Workbook", "WorkbookSection", "MessagingInteraction")

  test("every registered element type has a renderer") {
    val samples = WorkbookElementSamples.elements.filterNot(element => renderedElsewhere(WorkbookElementFactory.persistedNameOf(element)))
    assertEquals(samples.map(WorkbookElementFactory.persistedNameOf).toSet, WorkbookElementFactory.registry.names -- renderedElsewhere)
    assertEquals(samples.filter(HtmlRenderFactory.renderingOf(_).isEmpty).map(WorkbookElementFactory.persistedNameOf), List.empty[String])
  }
}
