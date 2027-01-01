package it.evadid.workbook.elements.structure

import it.evadid.core.datastructures.graph.LayeredLayout
import it.evadid.workbook.abstractions.ElementId

/** The dependencies between a workbook's sections, as its sections declare them (`requiredBefore`,
  * `recommendedBefore`), and their layout as a graph: the one place that decides whether a workbook needs its section
  * graph and where each section stands in it.
  */
final case class SectionDependencies(sections: Seq[WorkbookSection]) {

  import SectionDependencies.*

  private val byId: Map[ElementId, WorkbookSection] = sections.map(section => section.sectionId -> section).toMap

  /** Each declared dependency between two of `sections`, a required one where a section declares both. */
  val edges: Seq[Edge] = sections.flatMap { section =>
    val required = section.metadata.sectionsRequiredBefore.map(_.sectionId).filter(byId.contains).distinct
    val recommended = section.metadata.sectionsRecommendedBefore.map(_.sectionId).filter(byId.contains).distinct.filterNot(required.contains)
    required.map(Edge(_, section.sectionId, required = true)) ++ recommended.map(Edge(_, section.sectionId, required = false))
  }

  /** Whether the dependencies say no more than the reading order: there are none, or each section but the first
    * requires exactly the one before it and nothing else.
    */
  val isLinear: Boolean = edges.isEmpty || edges.toSet == sections.map(_.sectionId).sliding(2).collect {
    case Seq(before, after) => Edge(before, after, required = true)
  }.toSet

  /** The sections in the rows of their graph ([[LayeredLayout.layers]]). */
  lazy val rows: Seq[Seq[WorkbookSection]] = LayeredLayout.layers(sections.map(_.sectionId), edges.map(edge => edge.from -> edge.to)).map(_.map(byId))
}

object SectionDependencies {
  /** `to` depends on `from`: required, or only recommended. */
  final case class Edge(from: ElementId, to: ElementId, required: Boolean)
}
