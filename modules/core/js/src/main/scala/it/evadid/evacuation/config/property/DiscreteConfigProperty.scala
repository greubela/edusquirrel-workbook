package it.evadid.evacuation.config.property

import it.evadid.core.datastructures.state.State
import it.evadid.evacuation.config.value.ConfigValue

/** A setting that takes one of several named values. The chosen value lives in [[state]]. */
case class DiscreteConfigProperty[T](name: String, possibleValues: List[ConfigValue[T]], defaultValue: T, description: Option[String]) {
  require(possibleValues.map(_.name).distinct.size == possibleValues.size, "names of possible values must be unique!")
  require(possibleValues.map(_.value).distinct.size == possibleValues.size, "values of possible values must be unique!")

  val state: State[ConfigValue[T]] = State(option(defaultValue))

  def selected: ConfigValue[T] = state.now()

  def value: T = selected.value

  def set(newValue: T): Unit = state.set(option(newValue))

  private def option(value: T): ConfigValue[T] = possibleValues.find(_.value == value)
    .getOrElse(throw new IllegalArgumentException("Value '" + value + "' is not allowed for " + name))
}

object DiscreteConfigProperty {

  def apply[T](name: String, possibleValues: List[ConfigValue[T]], defaultValue: T, description: String): DiscreteConfigProperty[T] =
    DiscreteConfigProperty(name, possibleValues, defaultValue, Some(description))

  def boolean(name: String, description: String, defaultValue: Boolean = false): DiscreteConfigProperty[Boolean] =
    DiscreteConfigProperty(name, List(true, false).map(value => ConfigValue(value, value.toString, Some(value.toString))), defaultValue, Some(description))

}
