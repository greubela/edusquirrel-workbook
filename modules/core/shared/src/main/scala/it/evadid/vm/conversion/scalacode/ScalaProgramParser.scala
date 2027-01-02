package it.evadid.vm.conversion.scalacode

import fastparse.Parsed
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.cfamily.CFamilyInputLimits
import it.evadid.vm.conversion.cfamily.CFamilyInputLimits.Limit
import it.evadid.vm.conversion.layer.{Origin, Phase, PipelineLayer, PipelineStepInfo, ProgramParser, SourceLines}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.diagnostics.UnsupportedReason

/** Reads Scala modules: their tokens ([[ScalaTokens]]), the blocks and statements their lines make ([[ScalaBlocks]]) and the
  * tree of both ([[ScalaGrammar]]). A module beyond the input limits that keep parsing bounded is one unparsable
  * statement; the limits are the C family's ([[CFamilyInputLimits]]), and [[maxDepth]] bounds its blocks.
  */
private[conversion] object ScalaProgramParser extends ProgramParser[ScalaUnit[Phase.Parsed]] {
  override val language: ProgrammingLanguage = AppLanguage.Scala

  override protected val moduleStepInfo: PipelineStepInfo = PipelineStepInfo("scala-parse-module", PipelineLayer.Parsed)

  /** How deeply brackets and blocks may nest: an indented block has no bracket the other limit counts. */
  private val maxDepth = 32

  override def parseModule(module: ModuleId, text: String): ScalaUnit[Phase.Parsed] = {
    val lines = SourceLines(text)
    val whole = Origin.Source(module, lines.span(0, text.length))

    def unreadable(reason: UnsupportedReason, origin: Origin) = ScalaUnit(whole, Vector(ScalaUnparsable[Phase.Parsed](origin, reason)))

    val scanned = ScalaTokens.scan(text)
    val layout = ScalaBlocks.read(text, scanned._1)
    val limited = CFamilyInputLimits.check(text, _ => scanned)(token => layout.startsStatement(token.start))
      .filterOrElse(_ => layout.deepest <= maxDepth, Limit(UnsupportedReason.NestingDepth(maxDepth), 0))
    limited match {
      case Left(limit) => unreadable(limit.reason, Origin.Source(module, lines.span(limit.offset, (limit.offset + 1).min(text.length))))
      case Right(_) => fastparse.parse(text, context => new ScalaGrammar(text, module, layout).unit(using context)) match {
        case Parsed.Success(unit, _) => unit
        case failure: Parsed.Failure => unreadable(UnsupportedReason.ParserFailure(failure.msg), whole)
      }
    }
  }
}
