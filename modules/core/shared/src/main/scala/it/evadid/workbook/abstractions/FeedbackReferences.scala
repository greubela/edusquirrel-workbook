package it.evadid.workbook.abstractions

import it.evadid.core.util.io.Serializer
import upickle.default.ReadWriter

/** Identifies a grader by its content key in saved feedback, so results do not copy their grader. Saved as
  * `GraderReference(<key>)`, distinct from other identifiers.
  */
final case class GraderReference(key: String)

object GraderReference {
  given ReadWriter[GraderReference] = Serializer.wrapped[GraderReference]("GraderReference")(_.key)(GraderReference(_))
    .uPickleReadWrite
}

/** Identifies a scaffolder by its content key in saved hints, as [[GraderReference]] does a grader. Saved as
  * `ScaffolderReference(<key>)`.
  */
final case class ScaffolderReference(key: String)

object ScaffolderReference {
  given ReadWriter[ScaffolderReference] = Serializer.wrapped[ScaffolderReference]("ScaffolderReference")(_.key)(ScaffolderReference(_))
    .uPickleReadWrite
}

/** Identifies an answer by the fingerprint its [[InteractionFormat]] derives, so feedback does not repeat the answer.
  * Saved as `StateReference(<fingerprint>)`; equal answers of one format have equal references.
  */
final case class StateReference(fingerprint: String)

object StateReference {
  given ReadWriter[StateReference] = Serializer.wrapped[StateReference]("StateReference")(_.fingerprint)(StateReference(_))
    .uPickleReadWrite
}
