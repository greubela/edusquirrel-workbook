package it.evadid.vm.live

import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.execution.python.{StepInstance, StepVariable}

/** The state a [[LiveProgram]]'s run ended in: the module's variables, those holding an object of one of the program's
  * classes as `objects` (the object bench), the others as `values`.
  */
final case class LiveState(objects: Vector[LiveState.LiveObject], values: Vector[StepVariable]) {
  /** The names of all variables. */
  def names: Set[String] = objects.map(_.name).toSet ++ values.map(_.name)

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

  val empty: LiveState = LiveState(Vector.empty, Vector.empty)

  /** The final state `run` recorded; empty for a run without one. */
  def of(run: ProgramRunRecord): LiveState = run match {
    case stepped: ProgramRunRecord.Stepped =>
      val variables = stepped.steps.lastOption.filter(_.ended).flatMap(_.frames.find(_.function.isEmpty)).fold(Vector.empty[StepVariable])(_.variables)
      LiveState(variables.flatMap(variable => variable.instance.map(LiveObject(variable.name, _, variable.items))), variables.filter(_.instance.isEmpty))
    case _ => empty
  }
}
