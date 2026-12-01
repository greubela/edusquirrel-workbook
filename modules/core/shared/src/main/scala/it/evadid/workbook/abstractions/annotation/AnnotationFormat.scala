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
  def empty: A
  def append(current: A, part: A): A
}

object AnnotationFormat {
  sealed abstract class Typed[S, A](val name: String)(using rw: ReadWriter[A]) extends AnnotationFormat[S, A] {
    final def codec: ReadWriter[A] = rw
  }

  /** The console log of a run of the program: output, errors and traced calls. Parts are the entries logged since the
    * previous part.
    */
  case object ProgramTraceFormat extends Typed[ProgrammingState, ProgramTrace]("ProgramTrace") {
    def empty: ProgramTrace = ProgramTrace.empty
    def append(current: ProgramTrace, part: ProgramTrace): ProgramTrace = current.followedBy(part)
  }

  /** What reading the program into the shared tree changes (the patterns it applies), located in the program's text. It
    * arrives whole.
    */
  case object ProgramTransformationsFormat
      extends Typed[ProgrammingState, it.evadid.workbook.interactions.programming.ProgramTransformations]("ProgramTransformations") {
    def empty: it.evadid.workbook.interactions.programming.ProgramTransformations =
      it.evadid.workbook.interactions.programming.ProgramTransformations(Vector.empty)
    def append(current: it.evadid.workbook.interactions.programming.ProgramTransformations,
        part: it.evadid.workbook.interactions.programming.ProgramTransformations): it.evadid.workbook.interactions.programming.ProgramTransformations =
      current.copy(transformations = current.transformations ++ part.transformations)
  }

  lazy val knownFormats: Seq[AnnotationFormat[?, ?]] = List(ProgramTraceFormat, ProgramTransformationsFormat)

  def fromName(name: String): AnnotationFormat[?, ?] =
    knownFormats.find(_.name == name).getOrElse(throw new IllegalArgumentException(s"Unknown annotation format '$name'"))

  given ReadWriter[AnnotationFormat[?, ?]] = readwriter[String].bimap(_.name, fromName)
}
