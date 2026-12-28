package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.cfamily.WholeNumberModel
import it.evadid.vm.conversion.layer.BehaviorDifference

/** Where Java's whole numbers compute otherwise in the shared tree ([[WholeNumberModel]]); [[JavaToNeutral]] reports it. */
private[conversion] object JavaNumberModel extends WholeNumberModel(
  BehaviorDifference("java-int-division-overflow", silent = true),
  BehaviorDifference("java-int-without-overflow", silent = true),
  BehaviorDifference("java-long-as-python-number", silent = false))
