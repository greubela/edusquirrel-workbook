package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveSvgElement
import org.scalajs.dom.{SVGPathElement, SVGSVGElement}

object InteractionInfoPanelIcons {

  // Shared
  private def createSvgPath(pathCssString: String, dString: String): ReactiveSvgElement[SVGPathElement] = {
    svg.path(
      svg.cls := s"svg-path ${pathCssString}",
      svg.d := dString
    )
  }

  // Sync  Big
  private def createCloudSyncSvg(additionalCssStr: String, paths: Seq[ReactiveSvgElement[SVGPathElement]]): ReactiveSvgElement[SVGSVGElement] = {
    svg.svg(
      svg.cls := s"info-svg sync-info-svg $additionalCssStr",
      aria.hidden := true,
      svg.viewBox := "-0.5 -0.25 16 13"
    ).amend(paths *)
  }

  def createCloudFullySyncedSvg(): ReactiveSvgElement[SVGSVGElement] = createCloudSyncSvg("sync-info-svg-fully", List(pathCloudSmall, pathDecoTick))

  def createCloudPartiallySyncedSvg(): ReactiveSvgElement[SVGSVGElement] = createCloudSyncSvg("sync-info-svg-fully", List(pathCloudSmall, pathDecoExclamationLine, pathDecoExclamationCircle))

  def createCloudUnsyncedSvg(): ReactiveSvgElement[SVGSVGElement] = createCloudSyncSvg("sync-info-svg-fully", List(pathCloudSmall, pathDecoCross))

  def createCloudDisabledSvg(): ReactiveSvgElement[SVGSVGElement] = createCloudSyncSvg("sync-info-svg-fully", List(pathCloudSmall, pathDecoMissing))

  /** A counter-clockwise arrow, as a reload: the reset button that writes the exercise's default answer. */
  def createResetSvg(): ReactiveSvgElement[SVGSVGElement] = {
    def stroked(cssClass: String, d: String) = svg.path(svg.cls := s"svg-path $cssClass", svg.fill := "none",
      svg.stroke := "currentColor", svg.strokeWidth := "2", svg.strokeLineCap := "round", svg.strokeLineJoin := "round", svg.d := d)
    svg.svg(svg.cls := "info-svg reset-info-svg", aria.hidden := true, svg.viewBox := "0 0 24 24",
      stroked("reset-icon-circle", "M4.5 12a7.5 7.5 0 1 0 2.2-5.3L4 9.4"),
      stroked("reset-icon-arrow", "M4 4.5v4.9h4.9"))
  }

  // Cloud Paths

  def pathCloudSmall: ReactiveSvgElement[SVGPathElement] = svg.path(
    svg.cls := "svg-path path-cloud-small", svg.fill := "none",
    svg.stroke := "currentColor", svg.strokeWidth := "1.05",
    svg.strokeLineCap := "round", svg.strokeLineJoin := "round",
    svg.d := "M3.6 9.8H2.8a2.3 2.3 0 0 1-.4-4.6A4.6 4.6 0 0 1 11.4 4a2.8 2.8 0 0 1 .8 5.5h-1.1")

  def pathDecoMissing: ReactiveSvgElement[SVGPathElement] = createSvgPath("path-deco-missing", "M 7.1249997,7.575 A 2.25,2.25 0 0 0 4.875,9.825 2.25,2.25 0 0 0 7.1249997,12.075 2.25,2.25 0 0 0 9.375,9.825 2.25,2.25 0 0 0 7.1249997,7.575 Z m 0.01692,1.1052627 a 1.1785715,1.1785715 0 0 1 0.287594,0.039471 L 6.0535736,10.090035 A 1.1785715,1.1785715 0 0 1 6.0141014,9.80808 1.1278196,1.1278196 0 0 1 7.1419213,8.6802597 Z M 8.2302663,9.526128 a 1.1785715,1.1785715 0 0 1 0.039471,0.287594 1.1278196,1.1278196 0 0 1 -0.3327065,0.789474 1.1278196,1.1278196 0 0 1 -1.077068,0.281955 z")

  def pathDecoCross: ReactiveSvgElement[SVGPathElement] = createSvgPath("path-deco-cross", "m 8.6221134,7.575 a 0.74855308,0.74855402 0 0 1 0.5314582,0.2214527 0.74855308,0.74855402 0 0 1 0,1.0629173 L 8.1804818,9.825005 9.1535716,10.79064 a 0.74855308,0.74855402 0 0 1 0,1.062962 0.74855308,0.74855402 0 0 1 -1.0629163,0 L 7.1250219,10.880466 6.1593884,11.853602 a 0.74855308,0.74855402 0 0 1 -1.0629599,0 0.74855308,0.74855402 0 0 1 0,-1.062962 L 6.0695621,9.825005 5.0964285,8.85937 A 0.75161586,0.75161681 0 0 1 6.1593884,7.7964527 L 7.1250219,8.769544 8.0906553,7.7964527 A 0.74855308,0.74855402 0 0 1 8.6221134,7.575 Z")

  def pathDecoTick: ReactiveSvgElement[SVGPathElement] = createSvgPath("path-deco-tick", "m 9.3745651,7.575 a 0.74985501,0.74979885 0 0 1 0.5323824,0.2217759 0.74985501,0.74979885 0 0 1 0,1.0572168 L 6.9075573,11.853203 a 0.74985501,0.74979885 0 0 1 -1.0648091,0 l -1.499696,-1.499628 a 0.74985501,0.74979885 0 0 1 0,-1.057216 0.74985501,0.74979885 0 0 1 1.0647649,0 l 0.9673131,0.96724 2.4670534,-2.4668231 A 0.74985501,0.74979885 0 0 1 9.3745651,7.575 Z")

  def pathDecoExclamationLine: ReactiveSvgElement[SVGPathElement] = createSvgPath("path-deco-exclamation-line", "m 7.4942629,6.7936909 a 0.74845709,0.74845709 0 0 0 -0.748472,0.748472 v 2.245372 a 0.74847206,0.74847206 0 0 0 1.496944,0 v -2.245372 a 0.74845709,0.74845709 0 0 0 -0.748472,-0.748472 z")

  def pathDecoExclamationCircle: ReactiveSvgElement[SVGPathElement] = createSvgPath("path-deco-exclamation-circle", "m 7.4929037,11.285837 a 0.74845709,0.74845709 0 0 0 -0.5300304,0.215679 0.78587994,0.78587994 0 0 0 -0.2170824,0.53139 0.74845709,0.74845709 0 0 0 0.2170824,0.53139 0.86072565,0.86072565 0 0 0 0.2469909,0.157176 A 0.74845709,0.74845709 0 0 0 8.1828289,11.748507 0.74845709,0.74845709 0 0 0 8.0256529,11.501516 0.86072565,0.86072565 0 0 0 7.7786616,11.34434 0.74845709,0.74845709 0 0 0 7.4929037,11.28583 Z")

  /** Compact line icons for feedback panels; they inherit the status color through currentColor. */
  enum FeedbackIcon {
    case Passed, Partial, Failed, Pending, Error, NotRun, Check, Hint, Hidden, Grading
  }

  def createFeedbackIcon(icon: FeedbackIcon): ReactiveSvgElement[SVGSVGElement] = {
    import FeedbackIcon.*
    val circle = svg.circle(svg.cx := "12", svg.cy := "12", svg.r := "9")
    val parts: Seq[ReactiveSvgElement[? <: org.scalajs.dom.SVGElement]] = icon match {
      case Passed => Seq(circle, svg.path(svg.d := "m8 12.5 2.7 2.7L16 9.8"))
      case Partial => Seq(circle, svg.path(svg.d := "M12 3a9 9 0 0 1 0 18Z", svg.fill := "currentColor", svg.stroke := "none"))
      case Failed => Seq(circle, svg.path(svg.d := "m9 9 6 6m0-6-6 6"))
      case Pending => Seq(svg.path(svg.d := "M12 3a9 9 0 1 0 9 9", svg.cls := "feedback-icon-spin"))
      case Error => Seq(svg.path(svg.d := "M10.3 4.2 2.6 17.6A2 2 0 0 0 4.3 20.6h15.4a2 2 0 0 0 1.7-3L13.7 4.2a2 2 0 0 0-3.4 0Z"),
        svg.path(svg.d := "M12 9.5v4m0 3.2v.1"))
      case NotRun => Seq(svg.circle(svg.cx := "12", svg.cy := "12", svg.r := "9", svg.strokeDashArray := "2.6 2.9"))
      case Check => Seq(svg.path(svg.d := "M8 5.8v12.4a1 1 0 0 0 1.5.9l9.6-6.2a1 1 0 0 0 0-1.8L9.5 4.9A1 1 0 0 0 8 5.8Z"))
      case Hint => Seq(svg.path(svg.d := "M9 18h6M10 21h4M8.5 14.5a6 6 0 1 1 7 0c-.9.7-1.5 1.3-1.5 3.5h-4c0-2.2-.6-2.8-1.5-3.5Z"))
      case Hidden => Seq(svg.path(svg.d := "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z"),
        svg.circle(svg.cx := "12", svg.cy := "12", svg.r := "3"), svg.path(svg.d := "M3 3 21 21"))
      case Grading => Seq(svg.path(svg.d := "M9 4.5H7a2 2 0 0 0-2 2V19a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V6.5a2 2 0 0 0-2-2h-2"),
        svg.path(svg.d := "M9 3.5h6v3H9zM8.5 12.5l2 2 4.5-4.5M8.5 17.5h7"))
    }
    svg.svg(svg.cls := s"feedback-icon feedback-icon--${icon.toString.toLowerCase}", aria.hidden := true,
      svg.viewBox := "0 0 24 24", svg.fill := "none", svg.stroke := "currentColor", svg.strokeWidth := "1.8",
      svg.strokeLineCap := "round", svg.strokeLineJoin := "round").amend(parts *)
  }

  // Grading
  private def createGradingIcon(additionalCssStr: String, paths: Seq[ReactiveSvgElement[SVGPathElement]]): ReactiveSvgElement[SVGSVGElement] = {
    svg.svg(
      svg.cls := s"info-svg grading-info-svg $additionalCssStr",
      aria.hidden := true,
      svg.viewBox := "0 0 512 512"
    ).amend(paths *)
  }

  def createGradingAllPassed(): ReactiveSvgElement[SVGSVGElement] = createGradingIcon("grading-info-svg-fully", List(gradingThumbsUpPath))

  def createGradingNonePassed(): ReactiveSvgElement[SVGSVGElement] = createGradingIcon("grading-info-svg-fully", List(gradingThumbsDownPath))

  def createGradingSomePassed(): ReactiveSvgElement[SVGSVGElement] = createGradingIcon("grading-info-svg-fully", List(gradingNoThumbsPath))

  def createGradingLoading(): ReactiveSvgElement[SVGSVGElement] = createGradingIcon("grading-info-svg-fully", List(gradingNoThumbsPath, gradingLoadingPath))

  def createGradingTestError(): ReactiveSvgElement[SVGSVGElement] = createGradingIcon("grading-info-svg-fully", List(gradingNoThumbsPath, gradingErrorPath))

  def createGradingUnrequested(): ReactiveSvgElement[SVGSVGElement] = createGradingIcon("grading-info-svg-fully", List(gradingNoThumbsPath, gradingStartPath))

  /**
   * https://www.flaticon.com/packs/hand-gestures-131
   */

  def gradingThumbsUpPath = createSvgPath("grading-icon-thumbs-up-path", "m415.8 222.5c.2-9.3-3.4-18.1-10-24.8-6.7-6.8-15.9-10.7-25.4-10.7h-56.7c-6.3 0-14.4.9-21.3 1.8.1-.4 2.9-22.8 4.1-31.8 1.6-13.2-2.1-26.6-10.2-36.8-7.2-9-17.1-14.6-27.9-15.7-1.2-.1-2.4-.2-3.5-.2-16.5 0-25.3 12.2-25.5 24.3-.3 19.2-4.9 43-8.7 57.6-1.6 5.9-4.8 11.1-9.3 15.1-5.6 5-12.8 7.7-20.3 7.7h-4.6c-3.7-16.6-18.5-29-36.2-29h-27.1c-20.4 0-37.1 16.6-37.1 37.1v153.4c0 20.4 16.6 37.1 37.1 37.1h27.1c17.9 0 32.9-12.8 36.3-29.6h7.7c5.5 0 10.8 1 15.9 3l52.6 20.3c7.4 2.9 15.2 4.3 23.1 4.3h48.7c19.1 0 35-15.3 35.3-34.1.1-6.4-1.5-12.6-4.6-18 12.8-5.1 22-17.4 22.3-31.7.1-7.2-1.9-14-5.7-19.8 10.7-5.9 18.1-17 18.3-29.8.2-8.5-2.7-16.5-8-22.9 8.1-6.4 13.4-16.1 13.6-26.8zm-228.4 148c0 15-12.1 27.1-27.1 27.1h-27.1c-14.9 0-27.1-12.1-27.1-27.1v-153.4c0-15 12.1-27.1 27.1-27.1h27.1c14.9 0 27.1 12.1 27.1 27.1zm187.7-74.3h-38.3c-2.8 0-5 2.2-5 5s2.2 5 5 5h46c3.2 4.2 5 9.6 4.9 15.3-.3 13.6-11.7 24.3-25.3 24.3h-34.7c-2.8 0-5 2.2-5 5s2.2 5 5 5h37.3c3.2 4.2 5 9.6 4.9 15.3-.3 13.6-11.7 24.3-25.3 24.3h-48.7c-6.7 0-13.3-1.2-19.5-3.6l-52.6-20.3c-6.2-2.4-12.8-3.6-19.5-3.6h-7v-148.8h3.7c9.9 0 19.6-3.7 27-10.3 6-5.3 10.3-12.3 12.3-20.1 4.1-15.7 8.8-40.3 9.1-59.9.1-8.1 6-15.5 18-14.3 17.9 1.8 31.7 20.4 29.1 41.2-1.3 10.4-2.7 21.7-3.9 30.4-1.1 8.7-1.9 14.7-1.9 14.7.7-.2 20.8-3.9 33-3.9h56.7c13.9 0 25.6 11.4 25.4 25.3-.3 13.5-11.3 24.3-24.8 24.3h-35.2c-2.8 0-5 2.2-5 5s2.2 5 5 5h49.7c3.2 4.2 5 9.6 4.9 15.3-.3 13.7-11.7 24.4-25.3 24.4z")

  def gradingThumbsDownPath = createSvgPath("grading-icon-thumbs-down-path", "m402.4 262.8c5.4-6.4 8.2-14.5 8-22.9-.2-12.8-7.6-24-18.3-29.8 3.8-5.8 5.8-12.7 5.7-19.8-.3-14.3-9.5-26.6-22.3-31.7 3.1-5.4 4.7-11.5 4.6-18-.4-18.8-16.2-34.2-35.3-34.2h-48.8c-7.9 0-15.7 1.4-23.1 4.3l-52.6 20.3c-5.1 2-10.4 3-15.9 3h-7.7c-3.5-16.9-18.4-29.6-36.3-29.6h-27.1c-20.4 0-37.1 16.6-37.1 37.1v153.4c0 20.4 16.6 37.1 37.1 37.1h27.1c17.7 0 32.5-12.4 36.2-29h4.6c7.5 0 14.7 2.8 20.3 7.7 4.5 4 7.7 9.2 9.3 15.1 3.8 14.6 8.4 38.4 8.7 57.5.2 12.1 9 24.3 25.5 24.3 1.1 0 2.3-.1 3.5-.2 10.8-1.1 20.7-6.6 27.9-15.7 8.1-10.1 11.8-23.5 10.1-36.8-1.1-9-4-31.4-4.1-31.8 6.9 1 15 1.8 21.3 1.8h56.7c9.5 0 18.7-3.9 25.4-10.7 6.6-6.7 10.1-15.5 10-24.8-.2-10.7-5.5-20.3-13.4-26.6zm-215 32.1c0 15-12.1 27.1-27.1 27.1h-27.1c-14.9 0-27.1-12.1-27.1-27.1v-153.4c0-15 12.1-27.1 27.1-27.1h27.1c14.9 0 27.1 12.1 27.1 27.1zm213-54.8c.1 5.7-1.7 11-4.9 15.3h-49.7c-2.8 0-5 2.2-5 5s2.2 5 5 5h35.2c13.5 0 24.5 10.9 24.8 24.3.3 13.9-11.5 25.3-25.4 25.3h-56.7c-12.2 0-32.3-3.7-33-3.9 0 0 .8 6 1.9 14.7s2.6 19.9 3.9 30.4c2.6 20.8-11.2 39.5-29.1 41.2-12 1.2-17.9-6.2-18-14.3-.3-19.6-4.9-44.2-9.1-59.9-2-7.8-6.3-14.7-12.3-20.1-7.4-6.6-17-10.3-27-10.3h-3.7v-148.8h7c6.7 0 13.3-1.2 19.5-3.6l52.6-20.3c6.2-2.4 12.8-3.6 19.5-3.6h48.7c13.6 0 25 10.7 25.3 24.3.1 5.7-1.7 11-4.9 15.3h-37.3c-2.8 0-5 2.2-5 5s2.2 5 5 5h34.7c13.6 0 25 10.7 25.3 24.3.1 5.7-1.7 11-4.9 15.3h-46c-2.8 0-5 2.2-5 5s2.2 5 5 5h38.3c13.6 0 25 10.8 25.3 24.4z")

  def gradingNoThumbsPath = createSvgPath("grading-icon-hand-path", "m206.1 350.4h7.7c5.4 0 10.8 1 15.9 3l52.6 20.3c7.4 2.9 15.2 4.3 23.1 4.3h44.7c19.2 0 34.8-15.6 34.8-34.8 0-7.7-2.5-14.9-6.8-20.7 9.4-6.2 15.5-16.9 15.5-29 0-7-2.1-13.5-5.6-19 10.9-5.9 18.3-17.4 18.3-30.6 0-12.2-6.3-22.9-15.7-29.1 4.2-5.8 6.7-12.9 6.7-20.5 0-19.2-15.6-34.8-34.8-34.8h-30.6c-1.4-6.4-4.6-12.3-9.4-17.1-13.4-13.4-31-13.8-48.1-.9l-42 31.4c-7.6 5.7-16.9 8.8-26.4 8.8-3.7-16.6-18.5-29-36.2-29h-27.1c-20.4 0-37.1 16.6-37.1 37v153.3c0 20.4 16.6 37.1 37.1 37.1h27.1c17.9-.1 32.9-12.8 36.3-29.7zm74.3-201c13.6-10.1 25.4-9.7 35.1 0 5.5 5.5 7.9 12.9 7.1 20h39.9c13.7 0 24.8 11.1 24.8 24.8 0 5.6-1.8 10.7-4.9 14.8h-35.2c-2.8 0-5 2.2-5 5s2.2 5 5 5h24.4c13.6.1 24.7 11.1 24.7 24.8 0 13.7-11.1 24.8-24.8 24.8h-12.6.1-15.5c-2.8 0-5 2.2-5 5s2.2 5 5 5h35.2c3.1 4.1 4.9 9.3 4.9 14.8 0 13.7-11.1 24.8-24.8 24.8h-8.7.1-12.2c-2.8 0-5 2.2-5 5s2.2 5 5 5h31.9c3.1 4.1 4.9 9.3 4.9 14.8 0 13.7-11.1 24.8-24.8 24.8h-44.7c-6.7 0-13.3-1.2-19.5-3.6l-52.4-20.2c-6.2-2.4-12.8-3.6-19.5-3.6h-7v-148.9c11.3-.2 22.4-3.9 31.5-10.8 13.7-10.2 33.5-25 42-31.3zm-137.6 220.6c-15 0-27.1-12.1-27.1-27.1v-153.3c0-14.9 12.1-27.1 27.1-27.1h27.1c14.9 0 27.1 12.1 27.1 27.1v153.4c0 15-12.1 27.1-27.1 27.1h-27.1z")

  def gradingLoadingPath = createSvgPath("grading-loading-path", "m 505.43482,47.035983 c -2.1,-4 -5.6,-6.9 -9.9,-8.2 l -25.7,-7.8 c -0.7,-0.2 -1.4,-0.4 -2.2,-0.5 -0.8,-5.5 -3.9,-10.3 -8.6,-13.2 -12.2,-7.5999997 -26.2,-11.6999997 -40.5,-11.6999997 -11.6,0 -23.3,2.8 -33.7,7.9999997 -17.9,8.9 -31.2,24.3 -37.6,43.2 -4.5,13.4 -5.2,27.4 -2.1,40.8 -5.3,1.7 -9.5,5.899997 -11.1,11.399997 -1.1,4.2 -0.7,8.6 1.4,12.3 2.1,4 5.6,6.9 9.9,8.2 l 25.7,7.8 c 0.7,0.2 1.4,0.4 2.2,0.5 0.8,5.5 3.9,10.3 8.6,13.2 12.2,7.6 26.2,11.7 40.5,11.7 11.6,0 23.3,-2.8 33.7,-8 17.9,-9 31.2,-24.4 37.6,-43.3 4.5,-13.399997 5.2,-27.399997 2.1,-40.799997 5.3,-1.7 9.6,-5.9 11.1,-11.4 1.1,-4.1 0.6,-8.5 -1.4,-12.2 z m -131.4,80.899997 -25.7,-7.8 c -1.8,-0.6 -3.2,-1.8 -4,-3.3 -0.8,-1.5 -1,-3.3 -0.6,-5 1,-3.7 5.1,-5.7 8.8,-4.6 l 7.3,2.2 c -15.5,-31.899997 -2.7,-70.799997 29.5,-86.899997 21.1,-10.6 45.5,-8.6 64.3,3.2 5,3.1 5.6,10.2 1.3,14.2 -3,2.8 -7.5,3.2 -11,1 -13.9,-8.7 -32,-10 -47.5,-1.7 -22,11.7 -31,38.5 -21,60.999997 l 1.9,-6.099997 c 1.1,-3.5 4.8,-5.8 8.3,-4.8 3.7,1 5.8,4.9 4.7,8.5 l -7.8,25.699997 c -1.2,3.4 -4.9,5.5 -8.5,4.4 z m 24.5,-40.299997 c -2.2,-4 -5.9,-6.9 -10.3,-8.1 -1.4,-0.4 -2.8,-0.6 -4.3,-0.6 -0.8,0 -1.7,0.1 -2.5,0.2 0.7,-12.7 7.8,-24.8 19.7,-31.2 5.5,-2.9 11.3,-4.4 17.5,-4.4 7.1,0 14,2 20,5.7 2.2,1.4 4.7,2.3 7.3,2.7 l -4.8,15.8 c -1.3,4.4 -0.8,9 1.4,13 2.2,4 5.9,6.9 10.3,8.1 1.4,0.4 2.8,0.6 4.3,0.6 0.8,0 1.7,-0.1 2.5,-0.2 -0.7,12.699997 -7.8,24.799997 -19.7,31.199997 -5.4,2.9 -11.4,4.4 -17.5,4.4 -7.1,0 -14,-2 -20,-5.7 -2.2,-1.4 -4.7,-2.3 -7.3,-2.7 l 4.8,-15.8 c 1.3,-4.399997 0.8,-8.999997 -1.4,-12.999997 z m 98.6,-31 c -1,3.7 -5.1,5.7 -8.8,4.6 l -7.3,-2.2 c 15.5,31.9 2.7,70.799997 -29.5,86.899997 -21.1,10.6 -45.5,8.6 -64.3,-3.2 -5,-3.1 -5.6,-10.1 -1.3,-14.2 3,-2.8 7.5,-3.2 11,-1 13.9,8.7 32,10 47.5,1.7 22,-11.7 31,-38.499997 21,-60.999997 l -1.9,6.1 c -1.1,3.5 -4.8,5.8 -8.3,4.8 -3.7,-1 -5.8,-4.9 -4.7,-8.5 l 7.8,-25.7 c 1.1,-3.6 4.9,-5.6 8.4,-4.5 l 25.7,7.8 c 1.8,0.5 3.2,1.8 4,3.3 1,1.6 1.2,3.4 0.7,5.1 z")

  /**
   * https://www.flaticon.com/free-icon/error_545676
   */

  def gradingErrorPath = createSvgPath("grading-error-path", "M 343.586,315.302 284.284,256 343.586,196.698 c 7.81,-7.81 7.811,-20.473 10e-4,-28.284 -7.812,-7.811 -20.475,-7.81 -28.284,0 L 256,227.716 196.697,168.414 c -7.809,-7.811 -20.474,-7.811 -28.284,0 -7.81,7.811 -7.81,20.474 10e-4,28.284 L 227.716,256 168.414,315.302 c -7.811,7.811 -7.812,20.474 -10e-4,28.284 7.813,7.812 20.476,7.809 28.284,0 L 256,284.284 l 59.303,59.302 c 7.808,7.81 20.473,7.811 28.284,0 7.811,-7.811 7.81,-20.474 -10e-4,-28.284 z M 256,0 C 114.508,0 0,114.497 0,256 0,397.493 114.497,512 256,512 397.492,512 512,397.503 512,256 512,114.507 397.503,0 256,0 Z m 0,472 C 136.616,472 40,375.393 40,256 40,136.615 136.607,40 256,40 c 119.384,0 216,96.607 216,216 0,119.385 -96.607,216 -216,216 z")

  /**
   * https://www.flaticon.com/free-icon/video_9720883
   */

  def gradingStartPath = createSvgPath("grading-start-path", "m 16.430689,21.949311 c 0.136537,0.0744 0.221293,0.217206 0.221293,0.372547 0,0.155342 -0.08476,0.298147 -0.221021,0.372548 l -1.740371,0.949219 c -0.131631,0.07167 -0.291061,0.06895 -0.419967,-0.0076 -0.128634,-0.07631 -0.207667,-0.215026 -0.207667,-0.364917 V 21.37264 c 0,-0.149891 0.07903,-0.288609 0.207667,-0.364917 0.128906,-0.07658 0.288336,-0.07931 0.419967,-0.0076 z m -0.195676,0.358921 -1.740371,-0.949219 c -0.0046,-0.0027 -0.01063,-0.0027 -0.01526,2.73e-4 -0.0046,0.0027 -0.0076,0.0079 -0.0076,0.01335 v 1.898437 c 0,0.0055 0.003,0.01063 0.0076,0.01335 0.0046,0.003 0.01063,0.003 0.01553,2.73e-4 l 1.740099,-0.949219 c 0.0052,-0.0027 0.0082,-0.0079 0.0082,-0.01363 0,-0.0057 -0.003,-0.0109 -0.0082,-0.01363 z m -1.013809,-2.916061 c 1.616915,0 2.929688,1.312772 2.929688,2.929687 0,1.616915 -1.312773,2.929688 -2.929688,2.929688 -1.616915,0 -2.929687,-1.312773 -2.929687,-2.929688 0,-1.616915 1.312772,-2.929687 2.929687,-2.929687 z m 0,0.408794 c -1.39126,0 -2.520893,1.129633 -2.520893,2.520893 0,1.391261 1.129633,2.520894 2.520893,2.520894 1.391261,0 2.520894,-1.129633 2.520894,-2.520894 0,-1.39126 -1.129633,-2.520893 -2.520894,-2.520893 z")
  // <svg id="Layer_2_00000131352627137333381440000015140862894335187638_" enable-background="new 0 0 512 512" height="512" viewBox="0 0 512 512" width="512" xmlns="http://www.w3.org/2000/svg"><g id="Icon"><path id="_80" d=/></g></svg>

  // <svg id="Layer_2_00000176025417140460395820000007801817872916356492_" enable-background="new 0 0 512 512" height="512" viewBox="0 0 512 512" width="512" xmlns="http://www.w3.org/2000/svg"><g id="Icon"><path id="_77" d="/></g></svg>
  /*
  <svg id="Layer_2_00000008135294278605404760000000304245565527817621_" enable-background="new 0 0 512 512" height="512" viewBox="0 0 512 512" width="512" xmlns="http://www.w3.org/2000/svg">
  <g id="Icon">
  <path id="_64" d=</g></svg>
   */


  // Scaffolding

  private def createScaffoldingIcon(additionalCssStr: String, paths: Seq[ReactiveSvgElement[SVGPathElement]]): ReactiveSvgElement[SVGSVGElement] = {
    svg.svg(
      svg.cls := s"info-svg scaffolding-info-svg $additionalCssStr",
      aria.hidden := true,
      svg.viewBox := "0 0 512 512"
    ).amend(paths *)
  }

  def createScaffoldingNothing(): ReactiveSvgElement[SVGSVGElement] = createScaffoldingIcon("scaffolding-info-svg-fully", List(svgScaffoldingBulb))

  def createScaffoldingFinished(): ReactiveSvgElement[SVGSVGElement] = createScaffoldingIcon("scaffolding-info-svg-fully", List(svgScaffoldingBulb, svgScaffoldingLight))

  def createScaffoldingError(): ReactiveSvgElement[SVGSVGElement] = createScaffoldingIcon("scaffolding-info-svg-fully", List(svgScaffoldingBulb, svgScaffoldingCross))

  def createScaffoldingLoading(): ReactiveSvgElement[SVGSVGElement] = createScaffoldingIcon("scaffolding-info-svg-fully", List(svgScaffoldingBulb, svgScaffoldingLoading))

  /**
   * https://www.flaticon.com/free-icon/idea_12333514
   */
  def svgScaffoldingTick = createSvgPath("scaffolding-tick", "m 296.13086,197.10742 -59.02149,59.02149 -21.24023,-21.24219 -21.21289,21.21289 42.45508,42.45508 80.23242,-80.23242 z")

  def svgScaffoldingBulb = createSvgPath("scaffolding-bulb", "M 190.502,374.022 H 324.69299 M 392.587,248.587 C 392.587,173.152 331.435,112 256,112 c -75.435,0 -136.587,61.152 -136.587,136.587 0,52.025 29.089,97.253 71.888,120.316 0,15.917 0,68.097 0,68.097 h 129.398 v -68.097 c 42.799,-23.063 71.888,-68.29 71.888,-120.316 z M 215.263,441.886 v 14.378 C 215.263,478.762 233.502,497 256,497 v 0 c 22.498,0 40.736,-18.238 40.736,-40.736 v -14.378")

  def svgScaffoldingLight = createSvgPath("scaffolding-light", "M 126.221,118.756 80.259003,72.793999 M 72.464996,248.535 H 7.4650002 M 126.221,378.314 80.259003,424.276 M 385.77899,378.314 431.741,424.276 m 7.794,-175.741 h 65 M 385.77899,118.756 431.741,72.793999 M 256,65 V 0")

  def svgScaffoldingCross = createSvgPath("scaffolding-cross", "m 231.53003,221.11039 62.67334,62.67336 m -62.67334,0 62.67334,-62.67336")

  def svgScaffoldingLoading = createSvgPath("scaffolding-loading", "m 305.61006,222.63931 c -1.20713,-2.29929 -3.21901,-3.96628 -5.69074,-4.71355 l -14.77294,-4.48361 c -0.40237,-0.11497 -0.80475,-0.22993 -1.26461,-0.28741 -0.45985,-3.16153 -2.2418,-5.92067 -4.94347,-7.58766 -7.01283,-4.36865 -15.06034,-6.72542 -23.2803,-6.72542 -6.66794,0 -13.39336,1.6095 -19.37151,4.59858 -10.28932,5.11592 -17.93446,13.96818 -21.61332,24.83232 -2.5867,7.70262 -2.98908,15.75014 -1.20713,23.45275 -3.04656,0.9772 -5.46081,3.39146 -6.38053,6.55298 -0.6323,2.41425 -0.40237,4.94347 0.80475,7.07031 1.20713,2.29929 3.21901,3.96628 5.69075,4.71355 l 14.77293,4.48361 c 0.40237,0.11496 0.80475,0.22993 1.26461,0.28741 0.45986,3.16152 2.2418,5.92067 4.94347,7.58765 7.01283,4.36865 15.06034,6.72543 23.2803,6.72543 6.66794,0 13.39336,-1.60951 19.37152,-4.59858 10.28931,-5.1734 17.93445,-14.02567 21.61331,-24.88981 2.5867,-7.70262 2.98908,-15.75013 1.20713,-23.45275 3.04656,-0.9772 5.5183,-3.39145 6.38053,-6.55297 0.6323,-2.35677 0.34489,-4.88599 -0.80475,-7.01283 z m -75.53165,46.50312 -14.77294,-4.48361 c -1.03468,-0.3449 -1.83943,-1.03468 -2.29929,-1.89692 -0.45986,-0.86223 -0.57482,-1.89691 -0.34489,-2.87411 0.57482,-2.12684 2.93159,-3.27649 5.05844,-2.64418 l 4.1962,1.26461 c -8.90975,-18.33683 -1.55202,-40.69742 16.95726,-49.95206 12.12875,-6.09312 26.15441,-4.94347 36.96107,1.83943 2.87411,1.78195 3.21901,5.86319 0.74727,8.16248 -1.72447,1.6095 -4.31117,1.83943 -6.32304,0.57482 -7.99003,-5.00095 -18.39432,-5.74822 -27.30406,-0.9772 -12.6461,6.72542 -17.8195,22.13066 -12.07127,35.06416 l 1.09216,-3.50641 c 0.6323,-2.01188 2.75915,-3.33397 4.77102,-2.75915 2.12685,0.57482 3.33397,2.81663 2.70167,4.88599 l -4.48361,14.77293 c -0.68979,1.9544 -2.81663,3.16152 -4.88599,2.52922 z m 14.08314,-23.16534 c -1.26461,-2.29929 -3.39145,-3.96627 -5.92067,-4.65606 -0.80475,-0.22993 -1.6095,-0.34489 -2.47173,-0.34489 -0.45986,0 -0.9772,0.0575 -1.43706,0.11496 0.40238,-7.30024 4.48361,-14.25559 11.324,-17.93445 3.16152,-1.66699 6.49549,-2.52922 10.05939,-2.52922 4.08124,0 8.04751,1.14964 11.49645,3.27648 1.26461,0.80476 2.70166,1.3221 4.1962,1.55202 l -2.75915,9.0822 c -0.74727,2.52922 -0.45985,5.1734 0.80475,7.47269 1.26461,2.29929 3.39146,3.96627 5.92067,4.65606 0.80476,0.22993 1.60951,0.34489 2.47174,0.34489 0.45986,0 0.9772,-0.0575 1.43706,-0.11496 -0.40238,7.30024 -4.48362,14.25559 -11.324,17.93445 -3.10404,1.66699 -6.55298,2.52922 -10.05939,2.52922 -4.08124,0 -8.04752,-1.14964 -11.49645,-3.27649 -1.26461,-0.80475 -2.70167,-1.32209 -4.1962,-1.55202 l 2.75914,-9.08219 c 0.74727,-2.52922 0.45986,-5.1734 -0.80475,-7.47269 z m 56.67748,-17.81949 c -0.57482,2.12684 -2.93159,3.27649 -5.05843,2.64418 l -4.19621,-1.26461 c 8.90975,18.33684 1.55202,40.69742 -16.95725,49.95206 -12.12876,6.09312 -26.15442,4.94347 -36.96108,-1.83943 -2.87411,-1.78195 -3.219,-5.80571 -0.74727,-8.16248 1.72447,-1.6095 4.31117,-1.83943 6.32305,-0.57482 7.99003,5.00095 18.39431,5.74822 27.30406,0.9772 12.64609,-6.72542 17.81949,-22.13066 12.07127,-35.06416 l -1.09217,3.50641 c -0.6323,2.01188 -2.75914,3.33397 -4.77102,2.75915 -2.12684,-0.57482 -3.33397,-2.81663 -2.70167,-4.88599 l 4.48362,-14.77293 c 0.6323,-2.06936 2.81663,-3.21901 4.8285,-2.5867 l 14.77294,4.48361 c 1.03468,0.28741 1.83943,1.03468 2.29929,1.89692 0.57482,0.91971 0.68978,1.95439 0.40237,2.93159 z")

  def svgScaffoldingIcon = svg.svg(svg.cls := "interaction-info__hint-icon", svg.viewBox := "0 0 24 24",
    svg.fill := "none", svg.stroke := "currentColor", svg.strokeWidth := "1.7",
    svg.path(svg.d := "M9 18h6M10 21h4M8.5 14.5a6 6 0 1 1 7 0c-.9.7-1.5 1.3-1.5 3.5h-4c0-2.2-.6-2.8-1.5-3.5Z"))

}
