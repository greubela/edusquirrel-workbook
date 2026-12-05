package it.evadid.workbook.abstractions.annotation

import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.*

/** What an annotation of answers of type `S` is and how it is saved: a workbook-independent singleton with a stable
  * name and the codec of its value `A`. Annotations arrive in parts: `append` adds a part to what arrived so far,
  * starting from `empty`. Generating one is the work of a [[WorkbookInteractionAnnotator]].
  */
sealed trait AnnotationFormat[-S, A] {
  /** The stable name saved annotations are tagged with; independent of the object's name. */
  def name: String
  def codec: ReadWriter[A]
  /** The annotation of `state` that `request` asks for before any part arrived, which a generation records also when
    * it stops or fails before its first part.
    */
  def empty(state: S, request: AnnotationRequest): A
  def append(current: A, part: A): A

  /** Whether `value`, recorded for `state`, is what `request` asks for, so the request reuses it. */
  def answers(state: S, value: A, request: AnnotationRequest): Boolean

  /** Whether two values recorded for one answer answer the same requests ([[answers]]), so that a completed one
    * supersedes the other when it stopped or failed; by default every value answers every request alike.
    */
  def sameRequest(first: A, second: A): Boolean = true
}

object AnnotationFormat {
  sealed abstract class Typed[S, A](val name: String)(using rw: ReadWriter[A]) extends AnnotationFormat[S, A] {
    final def codec: ReadWriter[A] = rw
  }

  /** The console log of a run of the program: output, errors and traced calls. Parts are the entries logged since the
    * previous part.
    */
  case object ProgramTraceFormat extends Typed[ProgrammingState, ProgramTrace]("ProgramTrace") {
    /** A run names the main method it starts at from its start, so that a run stopped or failed before its first entry
      * also answers its request; none where it cannot start at the requested one.
      */
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramTrace =
      ProgramTrace.empty.copy(main = it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.mainToRun(state, request).toOption.flatten)
    def append(current: ProgramTrace, part: ProgramTrace): ProgramTrace = current.followedBy(part)

    /** A run answers a request that starts the program at the main method it ran
      * ([[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.mainToRun]]).
      */
    def answers(state: ProgrammingState, value: ProgramTrace, request: AnnotationRequest): Boolean =
      it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.mainToRun(state, request).contains(value.main)

    /** Runs of the same main method. */
    override def sameRequest(first: ProgramTrace, second: ProgramTrace): Boolean = first.main == second.main
  }

  lazy val knownFormats: Seq[AnnotationFormat[?, ?]] = List(ProgramTraceFormat)

  def fromName(name: String): AnnotationFormat[?, ?] =
    knownFormats.find(_.name == name).getOrElse(throw new IllegalArgumentException(s"Unknown annotation format '$name'"))

  given ReadWriter[AnnotationFormat[?, ?]] = readwriter[String].bimap(_.name, fromName)
}
