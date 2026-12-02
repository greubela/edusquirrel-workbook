package it.evadid.vm.editing.commits

/** How big a change of a program's source is, for committing an editor's view to the answer: `Easy` changes commit
  * after a pause in typing, `Unreadable` ones when the student switches language, runs or leaves, `Impossible` ones
  * stay uncommitted.
  */
enum CommitSize {
  /** The changed definition reads completely. */
  case Easy
  /** The changed definition holds text the grammar cannot read; it stays in place as an unreadable statement. */
  case Unreadable
  /** The changed method alone changes how the rest of its owner reads (e.g. an unclosed brace swallowing the next one). */
  case Impossible
}
