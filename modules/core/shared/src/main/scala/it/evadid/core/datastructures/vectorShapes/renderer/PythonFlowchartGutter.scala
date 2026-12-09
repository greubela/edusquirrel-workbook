package it.evadid.core.datastructures.vectorShapes.renderer

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter

/** Charts Python for a [[FlowchartGutter]], read through [[ProgrammingStateConverter.controlFlow]]: reading to the
  * shared tree decides support, so the source is read with its program's dependencies (a library's typed results make
  * calls on them supported); the Parsed tree supplies the statements, their lines and their code as written (comments
  * aside). The chart stays empty unless it describes the source exactly: every statement is supported and no two
  * charted statements share a line. Library definitions are blanked before parsing, so they are not charted.
  */
object PythonFlowchartGutter {
  /** The chart of `source`, a program depending on `dependencies`; empty while it is incomplete or unsupported. */
  def fromPython(source: String, dependencies: Set[BeDependency] = Set.empty): FlowchartGutter.Chart =
    FlowchartGutter.chart(ProgrammingStateConverter.controlFlow(source, AppLanguage.Python, dependencies))
}
