package it.evadid.vm.static

import it.evadid.vm.types.*

trait BeExpressionStaticInformation {

  def staticType: BeDataType = BeDataType.Unit

  def staticValue: Option[BeDataValue] = None

  def syntaxErrors: Seq[BeInfo] = List()

  def hasSideEffects: Boolean = false
}

object BeExpressionStaticInformation {

  /** Nothing known beyond the defaults. */
  val empty: BeExpressionStaticInformation = new BeExpressionStaticInformation() {}

}
