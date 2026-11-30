package it.evadid.homepage.webElements.editor.code.uml.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.JavaFieldStructured

/** The open dialog of [[JavaStructureDialog]] with its draft. */
private[JavaEditor] enum JavaStructureRequest {
  case Field(className: BeEntityName, previous: Option[JavaFieldStructured], fields: Var[JavaFieldFields])
  case Constructor(className: BeEntityName, parameters: Var[String], assign: Var[Boolean])
  case AddClass(name: Var[String])
  case AddFunction(className: BeEntityName, fields: Var[JavaMethodFields])
}
