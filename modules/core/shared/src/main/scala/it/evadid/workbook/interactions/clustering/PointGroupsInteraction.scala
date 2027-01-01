package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.PointGroupsInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** Learners say how many groups the drawn points form and colour each point in the colour of its group. `groups` holds
  * the points by their group, the solution a [[PointGroupsGrader]] checks; the coordinates are those of a picture, so y
  * runs downwards.
  */
case class PointGroupsInteraction(override val elementId: ElementId, groups: Seq[Seq[Point[Double]]])
  extends WorkbookInteractionElement[PointGroupsInteractionFormat.type] {
  require(groups.size <= ClusterAlgorithm.maxK, s"There are only colours for ${ClusterAlgorithm.maxK} groups")

  override val associatedFactory = PointGroupsInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil

  /** All points, which the answer names by their index here. */
  val points: Seq[Point[Double]] = groups.flatten

  override val defaultValue: PointGroupsAnswer = PointGroupsAnswer.start(points.size)
  override val gradingElements = Seq(PointGroupsGrader(groups.zipWithIndex.flatMap((members, group) => members.map(_ => group))))

  override def validateState(answer: PointGroupsAnswer): Unit = {
    require(answer.groups.size == points.size, "Stored groups are of other points")
    require(answer == answer.withCount(answer.count), "Stored points lie in groups that do not exist")
  }
}

object PointGroupsInteraction {
  val factory: SimpleWorkbookElementFactory[PointGroupsInteraction] = new SimpleWorkbookElementFactory[PointGroupsInteraction] {
    override protected val constructorFieldOrder = List("elementId", "groups")

    override def finishSerialization(base: WorkbookElementSerializable, e: PointGroupsInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("groups", e.groups)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, PointGroupsInteraction] =
      e.getElementAs[Seq[Seq[Point[Double]]]]("groups").map(PointGroupsInteraction(e.elementId, _))
  }
}
