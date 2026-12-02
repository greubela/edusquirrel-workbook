package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.editing.tree.BeSequenceSlot

/** What releasing a drag at the pointer does. */
enum DropDecision {
  /** Insert or move the statement into the slot. */
  case Insert(slot: BeSequenceSlot)
  /** Make the statement a free script in the workspace. */
  case Detach
  /** Leave the program as it is: the pointer is still near where the statement came from. */
  case Stay
}
