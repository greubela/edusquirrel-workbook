package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.editing.tree.{BeFreeScripts, BeProgramEditing, BeSequenceSlot}

/** Where a statement completed after its drop goes: into a slot, or into a new free script. */
enum Placement {
  case At(slot: BeSequenceSlot)
  case Free

  /** Puts `statement` there; free scripts that became empty disappear. */
  def place(program: BeProgram, statement: BeExpression): Either[String, BeProgram] = (this match {
    case At(slot) => BeProgramEditing.insert(program, slot, statement)
    case Free => BeFreeScripts.add(program, statement)
  }).map(BeFreeScripts.tidy)
}

object Placement {
  /** Where a drop decision puts a statement; staying puts it nowhere. */
  def of(decision: DropDecision): Option[Placement] = decision match {
    case DropDecision.Insert(slot) => Some(At(slot))
    case DropDecision.Detach => Some(Free)
    case DropDecision.Stay => None
  }
}
