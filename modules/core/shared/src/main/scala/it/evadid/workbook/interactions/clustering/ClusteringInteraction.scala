package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.ClusteringInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

/** A clustering in the cluster lab: the data set, the centres (the clustering itself; k is their number) and the rule
  * by which points belong to the nearest centre. Which point belongs to which cluster, the WCSS and the elbow curve are
  * derived ([[KMeans]]); a step of k-means is a change of the centres like moving one by hand.
  */
final case class ClusteringAnswer(dataset: ClusterDataset, centers: Seq[Point[Double]] = Nil,
    distance: DistanceRule = DistanceRule.Euclidean) derives ReadWriter {
  /** The answer with the points `data`, a data set of its own. */
  def withData(data: ClusterData): ClusteringAnswer = copy(dataset = ClusterDataset.Own(data))

  /** The answer with one axis of `data` (its points) scaled to run from 0 to 1, and the centres with it, so that they
    * keep their place among the points; unchanged without points or when they all lie on one line across that axis.
    */
  def normalized(data: ClusterData, axis: ClusteringAnswer.Axis): ClusteringAnswer = data.bounds.fold(this) { (low, high) =>
    val (from, to) = axis match {
      case ClusteringAnswer.Axis.X => (low.x, high.x)
      case ClusteringAnswer.Axis.Y => (low.y, high.y)
    }
    if to <= from then this else {
      def scaled(p: Point[Double]): Point[Double] = axis match {
        case ClusteringAnswer.Axis.X => Point((p.x - from) / (to - from), p.y)
        case ClusteringAnswer.Axis.Y => Point(p.x, (p.y - from) / (to - from))
      }
      ClusteringAnswer(ClusterDataset.Own(data.copy(points = data.points.map(scaled))), centers.map(scaled), distance)
    }
  }
}

object ClusteringAnswer {
  enum Axis {
    case X, Y
  }

  val empty: ClusteringAnswer = ClusteringAnswer(ClusterDataset.Own(ClusterData.empty))

  def isValid(answer: ClusteringAnswer): Boolean =
    answer.centers.size <= KMeans.maxK && answer.centers.forall(p => p.x.isFinite && p.y.isFinite) && (answer.dataset match {
      case ClusterDataset.Example(_) => true
      case ClusterDataset.Own(data) => ClusterData.isValid(data)
    })
}

/** The cluster lab's exercise ([[ClusteringAnswer]]), starting from `initial`. It has no grader yet. */
final case class ClusteringInteraction(elementId: ElementId, initial: ClusteringAnswer = ClusteringAnswer.empty)
  extends WorkbookInteractionElement[ClusteringInteractionFormat.type] {

  require(ClusteringAnswer.isValid(initial), "A clustering has at most 10 centres and its own data set at most 2000 finite points")

  override val defaultValue = initial
  override lazy val childrenOfThisElement = Nil
  override val associatedFactory = ClusteringInteraction.factory

  override def validateState(value: ClusteringAnswer): Unit =
    require(ClusteringAnswer.isValid(value), "A clustering has at most 10 centres and its own data set at most 2000 finite points")
}

object ClusteringInteraction {
  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[ClusteringInteraction] {
    override protected val constructorFieldOrder = List("elementId", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: ClusteringInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, ClusteringInteraction] =
      for {
        initial <- e.getElementAs[ClusteringAnswer]("initial")
      } yield ClusteringInteraction(e.elementId, initial)
  }
}
