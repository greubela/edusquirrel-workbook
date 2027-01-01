package it.evadid.vm.uml

import it.evadid.vm.code.defining.SharedFunction

/** What a library's box lists of its members: `listed`, and the number of `unused` ones to show or hide together. */
final case class LibraryMembers(listed: Seq[UmlMember], unused: Int) {
  /** Whether the unused members are worth a row that shows and hides them: hiding a single one would save no row. */
  def canHide: Boolean = LibraryMembers.canHide(unused)
}

object LibraryMembers {
  private def canHide(unused: Int): Boolean = unused >= 2

  /** `members` as the box of a program calling `used` lists them: all of them with `showUnused` or where hiding does
    * not pay ([[LibraryMembers.canHide]]), else those the program uses.
    */
  def of(members: Seq[UmlMember], used: Set[SharedFunction], showUnused: Boolean): LibraryMembers = {
    val (called, unused) = members.partition(_.isUsed(used))
    LibraryMembers(if showUnused || !canHide(unused.size) then members else called, unused.size)
  }
}
