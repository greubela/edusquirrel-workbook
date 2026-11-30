package it.evadid.core.datastructures.uml

final case class UmlMemberKey(kind: UmlEntityKind, name: String, occurrence: Int) derives upickle.default.ReadWriter
