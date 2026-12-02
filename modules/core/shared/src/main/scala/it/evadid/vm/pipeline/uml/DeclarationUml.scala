package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.uml.UmlVisibility
import it.evadid.vm.code.defining.BeVisibility

private[uml] object DeclarationUml {
  def visibility(value: BeVisibility): UmlVisibility = value match {
    case BeVisibility.Public => UmlVisibility.Public
    case BeVisibility.Protected => UmlVisibility.Protected
    case BeVisibility.Package => UmlVisibility.Package
    case BeVisibility.Private => UmlVisibility.Private
  }
}
