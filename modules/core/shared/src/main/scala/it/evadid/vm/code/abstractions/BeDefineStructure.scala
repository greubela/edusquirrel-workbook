package it.evadid.vm.code.abstractions

import it.evadid.vm.code.defining.*

trait BeDefineStructure extends BeExpression {

  def definedClasses: List[BeDefineClass] = List()

  def definedFunctions: List[BeDefineFunction] = List()

  def definedVariables: List[BeDefineVariable] = List()

  def allDefinedStructures: List[BeDefineStructure] = definedClasses ++ definedFunctions ++ definedVariables

}

object BeDefineStructure {

}