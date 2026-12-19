package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.{child, div, *}
import org.scalajs.dom.HTMLDivElement
import it.evadid.homepage.webElements.basic.{HoverBox, UiIcon}
import java.util.UUID
import com.raquo.laminar.nodes.{ReactiveHtmlElement, ReactiveSvgElement}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionInfoPanel.interactionInfoCssString
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.control.info.interaction.GradingReporter

case class InteractionInfoPanel[F <: InteractionFormat](
    fullInfo: FullInfo,
    workbookInteractionElement: WorkbookInteractionElement[F],
    gradingReporter: GradingReporter)
  extends HtmlAppElement {

  val iconGradingScaffolding = IconGradingAndScaffolding(fullInfo, workbookInteractionElement, gradingReporter)
  val iconSync = IconSync(fullInfo, workbookInteractionElement)

  val classSignalCss: Signal[String] =
    gradingReporter.report.map(report => (interactionInfoCssString +: report.progress.cssClass.toSeq).mkString(" "))


  lazy val domElement: Element = {
    div(cls <-- classSignalCss,
      div(cls := "interaction-info__icons",
        div(cls := "grading-report-icon", iconGradingScaffolding.gradingIcon(gradingReporter.summary)),
        div(cls := "scaffolding-report-icon", iconGradingScaffolding.scaffoldingIcon(gradingReporter.scaffolding)),
        div(cls := "sync-report-icon", iconSync.element),
        child.maybe <-- gradingReporter.report.map(report =>
          Option.when(report.checks.tracked && report.grading.status.isCorrect)(attemptsTracker(report.checks.failedChecks + 1))),
      )
    )
  }

  /** Shown on the green strip of a solved exercise: the checked answers up to the correct one. */
  private def attemptsTracker(count: Int): Element = {
    def label(id: LanguageMapContentId) = fullInfo.signals.textSignal(id)

    val unit = label(if count == 1 then WorkbookLabel.InteractionInfo("Attempt") else WorkbookLabel.InteractionInfo("Attempts"))
    div(cls := "interaction-info__attempts", role := "status",
      title <-- label(WorkbookLabel.InteractionInfo("AttemptsTooltip")).map(_.filledIn(Seq(count.toString))),
      span(cls := "interaction-info__attempts-count", count.toString),
      span(cls := "interaction-info__attempts-label", child.text <-- unit))
  }

  override def getDomElement(): Element = domElement

}

object InteractionInfoPanel {

  protected val interactionInfoCssString: String = "interaction-element-info"

  /** A clickable status icon as one stable element: only its SVG, tooltip and label follow the report. Pressing it
    * can change the report (an editor writes its typed text on blur); a replaced element would lose the click.
    * `icon` names the icon for a report, so it is rebuilt only when that changes. The icon looks clickable
    * (pointer, hover background) only while `actionable` holds, that is while a click would start something; it still
    * reacts to every click, since the press itself can make the report actionable. Where `summary` gives a box and
    * while it is shown, the box ([[HoverBox]], beside the icon) replaces the tooltip.
    */
  def statusIcon[R](fullInfo: FullInfo, cssClass: String, report: Signal[R], icon: R => UiIcon,
      tooltip: R => Signal[String], label: LanguageMapContentId, actionable: R => Boolean,
      onActivate: () => Unit, summary: Option[(HtmlElement, Signal[Boolean])] = None): ReactiveHtmlElement[HTMLDivElement] = {
    val helper = LaminarRenderHelper(fullInfo)
    val tooltipText = report.flatMapSwitch(tooltip)
    val summarized = summary.fold(Val(false): Signal[Boolean])(_._2)
    div(cls := s"info-svg-container $cssClass", cls("clickable") <-- report.map(actionable), role := "button", tabIndex := 0,
      helper.createTooltip(tooltipText.combineWith(summarized).map((text, boxed) => if boxed then "" else text)),
      aria.label <-- tooltipText,
      summary.map((box, shown) => HoverBox(s"$cssClass-${UUID.randomUUID()}", box, shown, HoverBox.Placement.Beside)),
      child <-- report.map(icon).distinct.map(_.element.amend(cls := s"info-svg $cssClass-svg")),
      span(aria.hidden := true, child.text <-- fullInfo.signals.textSignal(label)),
      onClick --> (_ => onActivate()),
      onKeyDown.filter(event => event.key == "Enter" || event.key == " ") --> { event =>
        event.preventDefault()
        onActivate()
      })
  }
}
