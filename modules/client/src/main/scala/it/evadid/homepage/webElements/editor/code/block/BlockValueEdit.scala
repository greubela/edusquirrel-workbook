package it.evadid.homepage.webElements.editor.code.block

import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.editing.tree.BeNodePath

/** The value [[BlockValueEditor]] edits, its draft text and where the popup is placed in the workspace. */
private[block] final case class BlockValueEdit(path: BeNodePath, draft: String, anchor: Point[Double])
