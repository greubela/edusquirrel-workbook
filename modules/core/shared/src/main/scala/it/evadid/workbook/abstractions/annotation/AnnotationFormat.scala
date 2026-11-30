package it.evadid.workbook.abstractions.annotation

import it.evadid.core.datastructures.uml.UmlClassDiagram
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

  /** The program's class diagram, derived from its shared BeExpression. It arrives as one part, which replaces any
    * earlier one.
    */
  case object ClassDiagramFormat extends Typed[ProgrammingState, UmlClassDiagram]("ClassDiagram") {
    def empty: UmlClassDiagram = UmlClassDiagram(Nil)
    def append(current: UmlClassDiagram, part: UmlClassDiagram): UmlClassDiagram = part
  }

  lazy val knownFormats: Seq[AnnotationFormat[?, ?]] = List(ProgramTraceFormat, ClassDiagramFormat)

  def fromName(name: String): AnnotationFormat[?, ?] =
    knownFormats.find(_.name == name).getOrElse(throw new IllegalArgumentException(s"Unknown annotation format '$name'"))

  given ReadWriter[AnnotationFormat[?, ?]] = readwriter[String].bimap(_.name, fromName)
}
