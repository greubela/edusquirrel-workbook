package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.cfamily.WholeNumberModel
import it.evadid.vm.conversion.layer.BehaviorDifference

/** Where Arduino C's whole numbers compute otherwise in the shared tree ([[WholeNumberModel]]); [[ArduinoToNeutral]]
  * reports it.
  */
private[conversion] object ArduinoNumberModel extends WholeNumberModel(
  BehaviorDifference("arduino-int-division-overflow", silent = true),
  BehaviorDifference("arduino-int-without-overflow", silent = true),
  BehaviorDifference("arduino-long-as-python-number", silent = false))
