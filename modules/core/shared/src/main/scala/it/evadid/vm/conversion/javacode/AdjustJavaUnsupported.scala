package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.MessageText

import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{Origin, PatternInfo, PipelineLayer, PipelineLocation, Messages, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.PhaseRewrite
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}
import it.evadid.vm.conversion.layer.AppliedPattern

/** The adjusting step for Java: a Normalized tree with every declaration, statement and expression without a shared
  * form ([[JavaUnsupported]]) replaced by [[JavaUnsupportedStatement]] or [[JavaUnsupportedExpression]] with its reason,
  * top-down, so the lowering reads only what the shared tree can represent. The nodes that exist up to Normalized
  * cannot reach the Adjusted tree: each of them has a reason. Overloads with as many parameters as another
  * ([[JavaUnsupported.overloads]]) become unsupported statements too, reported with their reason in each language.
  *
  * A declaration in a typed place (a parameter, a loop variable) is carried over as it is: the method or loop around
  * it decides for it.
  *
  * Read module by module, the methods outside classes of the program's other modules (`elsewhere`, by name and number of
  * parameters) count as overloads too, as loose methods share one namespace ([[JavaUnsupported.looseMethods]]).
  */
private[conversion] class AdjustJavaUnsupported(elsewhere: Set[(String, Int)]) extends PhaseRewrite[JavaCompilationUnit[Normalized], JavaCompilationUnit[Adjusted]] {
  override val id = "java-adjust-unsupported"

  override val layer: PipelineLayer = PipelineLayer.Adjusted


  override def patterns: Vector[PatternInfo] = Vector(AdjustJavaUnsupported.unsupportedStatement, AdjustJavaUnsupported.unsupportedExpression)

  /** Each unsupported part, reported with its reason. */
  override def rewrite(read: SourceProgram[JavaCompilationUnit[Normalized]]): StepResult[Program[JavaCompilationUnit[Adjusted]]] = {
    val overloads = JavaUnsupported.overloads(read.program, JavaLibraryClasses.isLibrary, elsewhere).map(overload => overload.method.origin -> overload).toMap
    val adjusted = read.program.map(Adjusting(overloads).unit)

    def reported(pattern: PatternInfo, origin: Origin, reason: MessageText) =
      AppliedPattern.diagnostic(pattern, Messages.notSupported(reason), PipelineLocation.of(origin))

    StepResult.Succeeded(adjusted, adjusted.subtree.toVector.collect {
      case node: JavaUnsupportedStatement => overloads.get(node.original.origin).fold(reported(unsupportedStatement, node.origin, UnsupportedReason.text(node.reason)))(
        overload => reported(unsupportedStatement, node.origin, overload.text))
      case node: JavaUnsupportedExpression => reported(unsupportedExpression, node.origin, UnsupportedReason.text(node.reason))
    })
  }

  private def unsupportedStatement = AdjustJavaUnsupported.unsupportedStatement

  private def unsupportedExpression = AdjustJavaUnsupported.unsupportedExpression

  /** The traversal, with the program's overloads without a shared form by their origin. */
  private final case class Adjusting(overloads: Map[Origin, JavaUnsupported.Overload]) extends JavaPhaseChange[Normalized, Adjusted] {
    def unit(value: JavaCompilationUnit[Normalized]): JavaCompilationUnit[Adjusted] = carried(value)

    private def reason(value: JavaStatement[Normalized]): Option[String] = JavaUnsupported.statement(value).orElse(overloads.get(value.origin).map(_.english))

    override def statement(value: JavaStatement[Normalized]): JavaStatement[Adjusted] = reason(value) match {
      case Some(reason) => JavaUnsupportedStatement(value.origin.replacedBy(unsupportedStatement.id), reason, value)
      case None => value match {
        case shared: JavaInEveryPhase[Normalized @unchecked] => carriedStatement(shared)
        // Constructs that never have a shared form; JavaUnsupported gives each a reason, so these are not reached.
        case other: JavaUpToNormalizedNode[?] =>
          JavaUnsupportedStatement(other.origin.replacedBy(unsupportedStatement.id), UnsupportedReason.NoSharedStatement.english, other)
      }
    }

    override def expression(value: JavaExpression[Normalized]): JavaExpression[Adjusted] = JavaUnsupported.expression(value) match {
      case Some(reason) => JavaUnsupportedExpression(value.origin.replacedBy(unsupportedExpression.id), reason, value)
      case None => value match {
        case JavaNarrowed(span, narrowed) => JavaNarrowed(span, expression(narrowed))
        case shared: JavaInEveryPhase[Normalized @unchecked] => carriedExpression(shared)
        // Constructs that never have a shared form; JavaUnsupported gives each a reason, so these are not reached.
        case other: JavaUpToNormalizedNode[?] =>
          JavaUnsupportedExpression(other.origin.replacedBy(unsupportedExpression.id), UnsupportedReason.NoSharedExpression.english, other)
      }
    }
  }
}

/** The adjusting step of a whole program, or of a module that reads alone. */
private[conversion] object AdjustJavaUnsupported extends AdjustJavaUnsupported(Set.empty) {
  /** Relevant, as [[unsupportedExpression]]: only Java keeps the part, as its text; other languages, blocks and diagrams
    * lose it.
    */
  val unsupportedStatement: PatternInfo = PatternInfo("java-unsupported-statement", relevant = true)
  val unsupportedExpression: PatternInfo = PatternInfo("java-unsupported-expression", relevant = true)

}
