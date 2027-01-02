package it.evadid.workbook.elements.structure

import it.evadid.workbook.abstractions.ElementId

/** The dependencies between a workbook's sections, as its sections declare them (`requiredBefore`,
  * `recommendedBefore`): the one place that decides whether a workbook needs its section graph.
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
}

object SectionDependencies {
  /** `to` depends on `from`: required, or only recommended. */
  final case class Edge(from: ElementId, to: ElementId, required: Boolean)
}
