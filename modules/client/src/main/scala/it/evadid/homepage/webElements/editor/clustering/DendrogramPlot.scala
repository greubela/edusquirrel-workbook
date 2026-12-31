package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.workbook.interactions.clustering.{Clustering, Dendrogram}

/** The merges of a hierarchical clustering as a tree: the points side by side at the bottom, each merge as high as the
  * two clusters are apart. The branches of a cluster of `shown` have its colour, the merges above them none.
  */
object DendrogramPlot {
  private val Width = 300.0
  private val Height = 200.0
  private val Margin = 8.0

  /** Where a cluster's branch goes on upwards. */
  private final case class Top(x: Double, y: Double)

  def apply(dendrogram: Dendrogram, shown: Clustering): SvgElement = {
    val place = dendrogram.order.zipWithIndex.toMap
    val highest = dendrogram.merges.map(_.distance).maxOption.filter(_ > 0).getOrElse(1.0)
    def y(distance: Double): Double = Height - Margin - distance / highest * (Height - 2 * Margin)
    val leaves = Vector.tabulate(dendrogram.leaves)(leaf =>
      Top(Margin + place(leaf).toDouble / (dendrogram.leaves - 1).max(1) * (Width - 2 * Margin), y(0)))
    val tops = dendrogram.merges.foldLeft(leaves)((all, merge) => all :+ Top((all(merge.left).x + all(merge.right).x) / 2, y(merge.distance)))
    // The cluster of every branch: a point's own, a merge's while it is not above the cut.
    val below = dendrogram.leaves - shown.centers.size
    val clusters = dendrogram.merges.zipWithIndex.foldLeft(shown.clusters.toVector) { case (all, (merge, i)) =>
      all :+ (if i < below then all(merge.left) else None)
    }
    svg.svg(svg.viewBox := s"0 0 $Width $Height", svg.cls := "cluster-dendrogram",
      dendrogram.merges.zipWithIndex.map { (merge, i) =>
        val (left, right, top) = (tops(merge.left), tops(merge.right), y(merge.distance))
        svg.path(svg.cls := s"cluster-dendrogram__branch ${clusters(dendrogram.leaves + i).fold("")(cluster => s"cluster-color-$cluster")}",
          svg.d := s"M${left.x} ${left.y}V${top}H${right.x}V${right.y}")
      })
  }
}
