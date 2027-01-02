package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Scala}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineSteps}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Java's and Scala's `isEmpty` of a text or a collection, which the shared tree writes as a comparison: `s.isEmpty()` is `s == ""`,
  * `xs.isEmpty()` is `xs.size() == 0`. A class's own method `isEmpty` is a call like any other.
  */
private[conversion] object EmptyCheck {
  /** Relevant: written back, `s.isEmpty()` reads `s.equals("")` and `xs.isEmpty()` reads `xs.size() == 0`. */
  val asComparison: Map[ProgrammingLanguage, PatternInfo] = Seq(Java, Scala).map(language =>
    language -> PatternInfo(s"${PipelineSteps.languagePrefix(language)}-empty-check-to-comparison", relevant = true)).toMap

  private def literal(text: String): BeExpression = BeUseValue(BeDataValueLiteral(text), None)

  /** The comparison a call of `isEmpty` is. */
  val resolution: TypedResolution = (language, use) => asComparison.get(language).flatMap(reported => (use match {
    case TypedUse.Method(text, "isEmpty", Nil, _) if isText(text) => CoreLibrary.operation("==", text, literal("\"\""))
    case TypedUse.Method(items, "isEmpty", Nil, _) => ListIntrinsics.counted(items).flatMap(CoreLibrary.operation("==", _, literal("0")))
    case _ => None
  }).map(Resolved.Bound(_, Some(reported))))

  private def isText(value: BeExpression): Boolean = value.staticInformationExpression.staticType == BeDataType.String

  /** `not value` where `value`, which a call was read as, is a comparison with `==`, as its opposite: `!s.isEmpty()` is `s != ""`. */
  def negated(value: BeExpression): Option[BeExpression] = value match {
    case call: BeFunctionCall if CoreLibrary.operator("==").contains(call.signature) => call.arguments match {
      case Seq(left, right) => CoreLibrary.operation("!=", left, right)
      case _ => None
    }
    case _ => None
  }
}
