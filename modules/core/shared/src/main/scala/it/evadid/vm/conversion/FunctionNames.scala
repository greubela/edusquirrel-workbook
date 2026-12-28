package it.evadid.vm.conversion

import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.intrinsics.SystemIntrinsics
import it.evadid.vm.naming.SourceNames

/** The name a function has in the shared program, as Python spells it ([[SourceNames.python]]): the name the
  * interpreter, a test's harness and the writers key a definition and its calls by. A console output is called by its
  * shared name (`print`), whatever the language wrote.
  */
object FunctionNames {
  /** The name `call` calls. */
  def called(call: BeFunctionCall): String =
    call.funcDef.intrinsic.flatMap(SystemIntrinsics.sharedName.get).getOrElse(SourceNames.python(call.funcDef.functionTypeInfo.displayName))

  /** The name `definition` defines. */
  def defined(definition: BeDefineFunction): String = SourceNames.python(definition.functionTypeInfo.displayName)
}
