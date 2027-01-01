package it.evadid.workbook.interactions.clustering

import upickle.default.ReadWriter

/** A learner's division of points into groups: how many groups there are (`count`) and, in the order of the points, the
  * group each is in, from 0 below `count`, if any.
  */
case class PointGroupsAnswer(count: Int, groups: Seq[Option[Int]]) derives ReadWriter {

  /** With `count` groups, at least one and at most [[ClusterAlgorithm.maxK]]; the points of groups dropped have none. */
  def withCount(count: Int): PointGroupsAnswer = {
    val kept = count.max(1).min(ClusterAlgorithm.maxK)
    PointGroupsAnswer(kept, groups.map(_.filter(0 until kept contains _)))
  }

  /** With the point at `index` in `group`, or in none; unchanged where there is no such point or group. */
  def put(index: Int, group: Option[Int]): PointGroupsAnswer =
    if groups.indices.contains(index) && group.forall(0 until count contains _) then copy(groups = groups.updated(index, group)) else this

  /** The numbers of the points in each group. */
  def members: Seq[Seq[Int]] = (0 until count).map(group => groups.indices.filter(groups(_).contains(group)))

  def withoutGroup: Int = groups.count(_.isEmpty)
}

object PointGroupsAnswer {
  /** All `points` points in no group yet; one group, which tells nothing about the solution. */
  def start(points: Int): PointGroupsAnswer = PointGroupsAnswer(1, Seq.fill(points)(None))
}
