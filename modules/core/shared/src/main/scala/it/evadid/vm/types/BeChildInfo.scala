package it.evadid.vm.types

case class BeChildInfo(myRoleInParent: BeChildRole, myScope: BeScope) {

  override val toString: String = myRoleInParent.toString

}
