package it.evadid.workbook.elements.structure

import it.evadid.workbook.abstractions.ElementId

/** The dependencies between a workbook's sections, as its sections declare them (`requiredBefore`,
  * `recommendedBefore`), and their layout as a graph: the one place that decides whether a workbook needs its section
  * graph and where each section stands in it.
  */
final case class SectionDependencies(sections: Seq[WorkbookSection]) {

  import SectionDependencies.*

  private val ids: Set[ElementId] = sections.map(_.sectionId).toSet

  /** Each declared dependency between two of `sections`, a required one where a section declares both. */
  val edges: Seq[Edge] = sections.flatMap { section =>
    val required = section.metadata.sectionsRequiredBefore.map(_.sectionId).filter(ids).distinct
    val recommended = section.metadata.sectionsRecommendedBefore.map(_.sectionId).filter(ids).distinct.filterNot(required.contains)
    required.map(Edge(_, section.sectionId, required = true)) ++ recommended.map(Edge(_, section.sectionId, required = false))
  }

  /** Whether the dependencies say no more than the reading order: there are none, or each section but the first
    * requires exactly the one before it and nothing else.
    */
  val isLinear: Boolean = edges.isEmpty || edges.toSet == sections.map(_.sectionId).sliding(2).collect {
    case Seq(before, after) => Edge(before, after, required = true)
  }.toSet

  /** The sections in rows: each section one row below the lowest of the sections it depends on, the first row those
    * without any; within a row in reading order. A dependency on a later section that would close a cycle is left out
    * of the placing.
    */
  val rows: Seq[Seq[WorkbookSection]] = {
    val dependenciesOf = edges.groupMap(_.to)(_.from)
    val depths = sections.foldLeft(Map.empty[ElementId, Int]) { (placed, _) =>
      sections.foldLeft(placed) { (known, section) =>
        val before = dependenciesOf.getOrElse(section.sectionId, Nil).flatMap(known.get)
        known.updated(section.sectionId, if before.isEmpty then 0 else math.min(before.max + 1, sections.size - 1))
      }
    }
    sections.groupBy(section => depths(section.sectionId)).toSeq.sortBy(_._1).map(_._2)
  }
}

object SectionDependencies {
  /** `to` depends on `from`: required, or only recommended. */
  final case class Edge(from: ElementId, to: ElementId, required: Boolean)
}
