package it.evadid.homepage.webElements.editor.code.block

import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.types.BeDataType

/** The open popup of [[BlockVariableDialog]] with its draft and where it is placed in the workspace. */
private[block] enum BlockVariableRequest {
  case Create(placement: Placement, anchor: Point[Double], name: String, dataType: BeDataType)
  case Choose(target: BlockVariableTarget, anchor: Point[Double], chosen: Option[BeDefineVariable])

  def anchor: Point[Double]
}
