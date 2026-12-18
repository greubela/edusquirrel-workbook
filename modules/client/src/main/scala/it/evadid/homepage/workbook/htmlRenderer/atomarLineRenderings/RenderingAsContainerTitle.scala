package it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings

import com.raquo.laminar.api.L.*
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection.*

/** A container's title line: the heading, preceded by the container's task number where it has one
  * ([[it.evadid.workbook.elements.structure.Workbook.taskNumbers]]); the number stands beside the heading, not in its
  * name.
  */
case class RenderingAsContainerTitle(title: Signal[String], level: Int, number: Signal[Option[String]]) extends AtomarLineRendering {

  private def normalizedLevel: Int = math.max(0, math.min(5, level))

  private def headingElement(content: String): Element = normalizedLevel match {
    case 0 => h1(content)
    case 1 => h2(content)
    case 2 => h3(content)
    case 3 => h4(content)
    case 4 => h5(content)
    case _ => h6(content)
  }

  override lazy val render: Element = div(
    cls := elementCssString + " " + structureCssString + " " + s"container-title container-title-level-$normalizedLevel",
    children <-- elementsWithoutContainer.allElementsSignal
  )

  override lazy val elementsWithoutContainer: DomElementCollection =
    title.combineWith(number).map[Seq[Element]]((text, taskNumber) => taskNumber.map(span(cls := "container-number", _)).toSeq :+ headingElement(text))


}

