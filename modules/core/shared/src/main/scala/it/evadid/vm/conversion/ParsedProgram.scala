package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{ParsedAstElement, Phase, SourceProgram, SourceSpan, TextFrontend}

/** A program of a text language at the Parsed layer: the trees of its frontend's parse step together with the module
  * texts they were read from (nodes keep only spans). It keeps its frontend's node family, so no reader downcasts; what
  * differs per language its frontend's [[it.evadid.vm.conversion.layer.ParsedReading]] answers. The trees stay inside
  * `conversion`, whose members read them ([[SourceView]], [[ProgrammingStateConverter]]).
  */
final class ParsedProgram private[conversion] (private[conversion] val frontend: TextFrontend)(
    private[conversion] val read: SourceProgram[frontend.Node[Phase.Parsed]]) {
  def language: ProgrammingLanguage = frontend.language

  /** The trees in the view every language shares. */
  private[conversion] def source: SourceProgram[ParsedAstElement] = read

  /** The trees as `reader`'s node family, if `reader` read them: for a rule of that one language. */
  private[conversion] def of(reader: TextFrontend): Option[SourceProgram[reader.Node[Phase.Parsed]]] =
    Option.when(reader eq frontend)(read.asInstanceOf[SourceProgram[reader.Node[Phase.Parsed]]])

  /** The top-level classes as written, by name and span in their module's text, in source order
    * ([[it.evadid.vm.conversion.layer.ParsedReading.classes]]): what the structure editors split a text into
    * ([[it.evadid.vm.editing.text.ProgramOwners]]).
    */
  def classes: Vector[(String, SourceSpan)] = frontend.trees.classes(read)

  /** Whether what a module defines depends on where it is defined ([[it.evadid.vm.conversion.layer.ParsedReading.ordersDefinitions]]). */
  private[vm] def ordersDefinitions: Boolean = frontend.trees.ordersDefinitions

  /** The top-level statements in [[DefinitionOrder]]'s order, each by its span with the comments before it; `None` for a
    * language whose definitions do not depend on their order and for a module with a line the grammar cannot read.
    */
  private[vm] def definitionOrder: Option[DefinitionOrder.Ordered[SourceSpan]] = definitionStatements.map(DefinitionOrder.of)

  /** The top-level statements as [[DefinitionOrder]] reads them, in source order; `None` as for [[definitionOrder]]. */
  private[vm] def definitionStatements: Option[Vector[DefinitionOrder.Statement[SourceSpan]]] = frontend.trees.definitionStatements(read)
}
