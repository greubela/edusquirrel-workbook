package it.evadid.vm.code.defining

import upickle.default.ReadWriter

/** Who may use a class member: every language reads and writes it ([[BeDefineFunction.visibility]],
  * [[BeDefineVariable.visibility]]). Java spells it with modifiers (no modifier is [[Package]]), Python with name
  * prefixes (`__name` private, `_name` protected); what a language cannot show, its state's meta information keeps.
  * Visibility is not enforced when a program runs; using a private member outside its class is warned about.
  */
enum BeVisibility derives ReadWriter {
  @upickle.implicits.key("Public")
  case Public
  @upickle.implicits.key("Protected")
  case Protected
  @upickle.implicits.key("Package")
  case Package
  @upickle.implicits.key("Private")
  case Private
}
