package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.editing.tree.BeNodePath

/** What a pointer press picked up: a library template, a statement of the program, or a variable block that a
  * dialog completes after the drop (`statement` is only its stand-in for accepting slots).
  */
enum DragSource {
  case Template(statement: BeExpression)
  case Moving(path: BeNodePath, statement: BeExpression)
  case Declaring(kind: VariableBlock, statement: BeExpression)

  def statement: BeExpression
}
