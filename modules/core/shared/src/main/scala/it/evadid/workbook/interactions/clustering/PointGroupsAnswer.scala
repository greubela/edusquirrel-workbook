package it.evadid.workbook.interactions.clustering

import upickle.default.ReadWriter

/** A learner's division of points into groups: how many groups there are (`count`) and, in the order of the points, the
  * group each was last put in, if any (`groups`). A smaller `count` keeps the numbers of the groups it drops, so that a
  * larger one brings them back; which group a point is in says [[assigned]].
  */
case class PointGroupsAnswer(count: Int, groups: Seq[Option[Int]]) derives ReadWriter {

  /** The group each point is in: a number that is no group, from 0 below `count`, counts as none. */
  def assigned: Seq[Option[Int]] = groups.map(_.filter(exists))

  private def exists(group: Int): Boolean = 0 until count contains group

  /** With `count` groups, at least one and at most [[ClusterAlgorithm.maxK]]. */
  def withCount(count: Int): PointGroupsAnswer = copy(count = count.max(1).min(ClusterAlgorithm.maxK))

  /** With the point at `index` in `group`, or in none; unchanged where there is no such point or group. */
  def put(index: Int, group: Option[Int]): PointGroupsAnswer =
    if groups.indices.contains(index) && group.forall(exists) then copy(groups = groups.updated(index, group)) else this

  /** The numbers of the points in each group. */
  def members: Seq[Seq[Int]] = (0 until count).map(group => assigned.indices.filter(assigned(_).contains(group)))

  def withoutGroup: Int = assigned.count(_.isEmpty)
}

object PointGroupsAnswer {
  /** All `points` points in no group yet; one group, which tells nothing about the solution. */
  def start(points: Int): PointGroupsAnswer = PointGroupsAnswer(1, Seq.fill(points)(None))
}
