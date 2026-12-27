package it.evadid.vm.conversion

import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}

/** A state read to the shared tree ([[ProgrammingStateConverter.reading]]); a text state with its reading and itself,
  * whose module texts place the parts of the tree. What derives from one reading (the tree a run starts at, where its
  * parts come from) takes it from one value: the readings are cached, and the places of a tree's parts are keyed by the
  * identity of its nodes, so a second reading after an eviction would not place the first one's tree.
  */
final case class ReadState(program: ProgrammingStateBeExpression, reading: Option[ReadProgram] = None,
    source: Option[ProgrammingStateTextBased] = None)
