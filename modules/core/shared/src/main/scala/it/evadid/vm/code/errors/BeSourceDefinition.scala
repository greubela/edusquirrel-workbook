package it.evadid.vm.code.errors

import it.evadid.vm.naming.BeEntityName
import upickle.default.ReadWriter
import upickle.implicits.key

/** An opaque declaration retains its place in a program, without interpreting its source again in a writer. */
enum BeSourceDefinitionKind derives ReadWriter {
  @key("Class") case Class
  @key("Function") case Function
}

final case class BeSourceDefinition(name: BeEntityName, kind: BeSourceDefinitionKind) derives ReadWriter
