package it.evadid.workbook.interactions.evacuation

import it.evadid.core.datastructures.file.FileDescription
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import upickle.default.ReadWriter

/** An image drawn below the graph, such as a floor plan to place routers on: a `data:image/…` URL, shown with the
  * opacity `alpha` (0 to 255).
  */
case class EvacuationFlowBackground(dataUrl: String, alpha: Int = EvacuationFlowBackground.defaultAlpha) derives ReadWriter

object EvacuationFlowBackground {
  val defaultAlpha = 50
  /** Images are saved with every answer, so they stay small. */
  val maxDataUrlLength = 700000

  def isValid(background: EvacuationFlowBackground): Boolean =
    FileDescription.dataUrlMediaType(background.dataUrl).exists(_.startsWith("image/")) && background.dataUrl.length <= maxDataUrlLength &&
      background.alpha >= 0 && background.alpha <= 255
}

/** A flow evacuation scenario as the student builds it: the graph, the size of the area it is drawn in (canvas pixels)
  * and an optional background image. How it evacuates is not part of it: each simulation is an annotation
  * ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.EvacuationFlowResultFormat]]).
  */
case class EvacuationFlowScenario(graph: EvaGraphModel, width: Int = EvacuationFlowScenario.defaultWidth,
    height: Int = EvacuationFlowScenario.defaultHeight, background: Option[EvacuationFlowBackground] = None) derives ReadWriter {

  def withGraph(changed: EvaGraphModel): EvacuationFlowScenario = copy(graph = changed)
}

object EvacuationFlowScenario {
  val defaultWidth = 800
  val defaultHeight = 600
  val minSize = 200
  val maxWidth = 1600
  val maxHeight = 1200
}
