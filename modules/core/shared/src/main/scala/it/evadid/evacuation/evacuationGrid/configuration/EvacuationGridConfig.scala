package it.evadid.evacuation.evacuationGrid.configuration

import it.evadid.evacuation.config.property.DiscreteConfigProperty
import it.evadid.evacuation.config.value.ConfigValue
import it.evadid.evacuation.core.datastructures.matrix.Neighbourhood
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.{ClosestGoalStrategy, MultipleGoalStrategy, ThresholdAcceptanceStrategy}
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.{EvacuationStrategy, PersonOrderSelector}
import it.evadid.evacuation.evacuationGrid.configuration.ui.ShowMovementOption

case class EvacuationGridConfig() {

  val previewInsertion: DiscreteConfigProperty[Boolean] = DiscreteConfigProperty.boolean("preview-insertion", "Preview Insertion")

  val neighbourhood: DiscreteConfigProperty[Neighbourhood] = EvacuationGridConfig.createNeighbourhoodProperty()
  val strategy: DiscreteConfigProperty[EvacuationStrategy[?, ?]] = EvacuationGridConfig.createStrategyProperty()

  val showMovementOption: DiscreteConfigProperty[Integer] = EvacuationGridConfig.createShowMovementOptionsProperty()

  val showAnimations: DiscreteConfigProperty[Boolean] = DiscreteConfigProperty.boolean("showAnimation", "Show Animations")
}

object EvacuationGridConfig {

  private def createShowMovementOptionsProperty(): DiscreteConfigProperty[Integer] = {
    DiscreteConfigProperty("movement",
      List[ConfigValue[Integer]](
        ConfigValue(ShowMovementOption.SHOW_NO_MOVEMENTS, "no", Some("Show no movements")),
        ConfigValue(ShowMovementOption.SHOW_MICRO_MOVEMENT, "micro", Some("Show micro movement")),
        ConfigValue(ShowMovementOption.SHOW_ALL_MOVEMENTS, "all", Some("Show all movements"))
      ), ShowMovementOption.SHOW_ALL_MOVEMENTS, "Movement Arrows")
  }

  private def createNeighbourhoodProperty(): DiscreteConfigProperty[Neighbourhood] = DiscreteConfigProperty("neighbourhood", List(
    ConfigValue(Neighbourhood.neumann, Neighbourhood.neumann.name, Some("Neumann (4 directions)")),
    ConfigValue(Neighbourhood.moore, Neighbourhood.moore.name, Some("Moore (8 directions)"))
  ), Neighbourhood.neumann, "Neighbourhood Function")

  private def createStrategyProperty(): DiscreteConfigProperty[EvacuationStrategy[?, ?]] = {

    val strat1: EvacuationStrategy[?, ?] = ClosestGoalStrategy(PersonOrderSelector.getRandomSelector)
    val strat2: EvacuationStrategy[?, ?] = ThresholdAcceptanceStrategy(PersonOrderSelector.getRandomSelector, 1.3)
    val strat3: EvacuationStrategy[?, ?] = ThresholdAcceptanceStrategy(PersonOrderSelector.getRandomSelector, 1.5)
    val strat4: EvacuationStrategy[?, ?] = MultipleGoalStrategy(PersonOrderSelector.getRandomSelector, 1.3)
    val strat5: EvacuationStrategy[?, ?] = MultipleGoalStrategy(PersonOrderSelector.getRandomSelector, 1.5)
    DiscreteConfigProperty[EvacuationStrategy[?, ?]]("strategy", List[ConfigValue[EvacuationStrategy[?, ?]]](
      ConfigValue[EvacuationStrategy[?, ?]](strat1, "cgro", Some("Closest Goal, Random Order")),
      ConfigValue[EvacuationStrategy[?, ?]](strat2, "taro30", Some("Threshold Acceptance (30%), Random Order")),
      ConfigValue[EvacuationStrategy[?, ?]](strat3, "raro50", Some("Threshold Acceptance (50%), Random Order")),
      ConfigValue[EvacuationStrategy[?, ?]](strat4, "mgro30", Some("Multiple Goals (30%), Random Order")),
      ConfigValue[EvacuationStrategy[?, ?]](strat5, "mgro50", Some("Multiple Goals (50%), Random Order"))
    ), strat4, "Fleeing Algorithm")
  }


}