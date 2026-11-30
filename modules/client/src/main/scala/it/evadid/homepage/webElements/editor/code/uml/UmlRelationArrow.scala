package it.evadid.homepage.webElements.editor.code.uml

import it.evadid.core.datastructures.uml.UmlRelation

/** The routed path of a relation between two boxes and where its label goes. */
final case class UmlRelationArrow(relation: UmlRelation, path: String, labelX: Double, labelY: Double)
