package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.uml.UmlVisibility
import it.evadid.vm.code.defining.BeVisibility

private[views] object DeclarationUml {
  def visibility(value: BeVisibility): UmlVisibility = value match {
    case BeVisibility.Public => UmlVisibility.Public
    case BeVisibility.Protected => UmlVisibility.Protected
    case BeVisibility.Package => UmlVisibility.Package
    case BeVisibility.Private => UmlVisibility.Private
  }
}
