package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.cfamily.WholeNumberModel
import it.evadid.vm.conversion.layer.BehaviorDifference

/** Where Scala's whole numbers compute otherwise in the shared tree ([[WholeNumberModel]]); [[ScalaToNeutral]]
  * reports it.
  */
private[conversion] object ScalaNumberModel extends WholeNumberModel(
  BehaviorDifference("scala-int-division-overflow", silent = true),
  BehaviorDifference("scala-int-without-overflow", silent = true),
  BehaviorDifference("scala-long-as-python-number", silent = false))
