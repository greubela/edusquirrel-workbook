package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.vm.conversion.layer.PipelineSteps.step
import it.evadid.vm.conversion.snapcode.{SnapDocumentStep, SnapSourceStructured}
import it.evadid.vm.conversion.snapcode.SyntaxFailure
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** The steps that read Snap's XML as written, beside the reading route ([[Pipelines]], whose text readings read Java
  * and Python as written: [[Pipelines.TextReading]]). Snap's reader ([[snapcode.SourceParsing]]) runs them.
  */
private[conversion] object SourceSteps {
  /** Step 1 for Snap: the XML text's lexical structure ([[SnapSourceStructured]]). */
  val snapStructure: SyncPipeline[String, SnapSourceStructured] =
    step("snap-structure", PipelineLayer.Parsed, "Find the Snap XML structure", "Snap-XML-Struktur finden", "Trouver la structure XML de Snap")(SnapSourceStructured.lex)

  /** Step 2 for Snap: the document's XML nodes, or where the XML is broken. */
  val snapDocument: SyncPipeline[SnapSourceStructured, Either[SyntaxFailure, Vector[SnapScalaModel.Node]]] =
    step("snap-document", PipelineLayer.Parsed, "Read the Snap XML", "Snap-XML lesen", "Lire le XML de Snap")(SnapDocumentStep(_))
}
