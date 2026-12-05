package it.evadid.core.datastructures.vectorShapes.renderer

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter

/** Charts Java for a [[FlowchartGutter]]: each method is its own graph. The chart stays empty unless it describes the
  * source exactly: the source parses, has no unsupported statements (try, break, continue, unparsable syntax) and no two
  * charted statements share a line. Its statements come from [[ProgrammingStateConverter.controlFlow]], which decides
  * support by Java's syntax alone, so a program's dependencies do not change it; library definitions are not charted.
  */
object JavaFlowchartGutter {
  /** A chart of a program of classes, of one class, or of class members on their own (one method). */
  def fromJava(source: String): FlowchartGutter.Chart = FlowchartGutter.chart(ProgrammingStateConverter.controlFlow(source, AppLanguage.Java))
}
