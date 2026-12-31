package it.evadid.vm.live

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.execution.python.{StepInstance, StepVariable}
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.uml.UmlClass

/** The state a [[LiveProgram]]'s run ended in: the module's variables, those holding an object of one of the program's
  * classes as `objects` (the object bench), the others as `values`, and all
  * `names` in use, also of classes, functions, imports and Python's built-ins ([[it.evadid.vm.execution.python.ProgramStep.names]]).
  */
final case class LiveState(objects: Vector[LiveState.LiveObject], values: Vector[StepVariable], names: Set[String]) {
  /** The name of a new variable the learner wishes to call `wished`: with a number where the name is in use; none for a
    * name Python does not allow.
    */
  def freeName(wished: String): Option[String] = Option.when(SourceNames.validName(wished, Python))(LiveState.numbered(wished, names))

  /** The name the live mode suggests for a new object of `umlClass`: `point1`, as BlueJ does. */
  def suggestedName(umlClass: UmlClass): String =
    LiveState.numbered(umlClass.name.take(1).toLowerCase + umlClass.name.drop(1) + "1", names)

  /** The object `name` holds, none for another variable. */
  def objectNamed(name: String): Option[LiveState.LiveObject] = objects.find(_.name == name)

  /** The first variable holding the object of `variable`: where a reader finds what a field refers to; none for a value
    * and for an object no variable holds.
    */
  def holderOf(variable: StepVariable): Option[LiveState.LiveObject] =
    variable.instance.flatMap(instance => objects.find(_.instance.identity == instance.identity))
}

object LiveState {
  /** The variable `name` holding the object `instance` with its `attributes`. */
  final case class LiveObject(name: String, instance: StepInstance, attributes: Vector[StepVariable])

  val empty: LiveState = LiveState(Vector.empty, Vector.empty, Set.empty)

  /** The final state `run` recorded; empty for a run without one. */
  def of(run: ProgramRunRecord): LiveState = run match {
    case stepped: ProgramRunRecord.Stepped =>
      val end = stepped.steps.lastOption.filter(_.ended)
      val variables = end.flatMap(_.frames.find(_.function.isEmpty)).fold(Vector.empty[StepVariable])(_.variables)
      LiveState(variables.flatMap(variable => variable.instance.map(LiveObject(variable.name, _, variable.items))), variables.filter(_.instance.isEmpty),
        end.fold(Set.empty)(_.names.toSet))
    case _ => empty
  }

  /** `wished`, or its first numbering no name of `taken` has: `abc2` after `abc`, `point2` after `point1`. */
  private[live] def numbered(wished: String, taken: Set[String]): String =
    if !taken(wished) then wished
    else {
      val stem = wished.reverse.dropWhile(_.isDigit).reverse
      Iterator.from(2).map(number => s"$stem$number").dropWhile(taken).next()
    }
}
