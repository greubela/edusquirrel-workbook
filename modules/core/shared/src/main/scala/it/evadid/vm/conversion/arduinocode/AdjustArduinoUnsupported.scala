package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.{Messages, Origin, PatternInfo, PipelineLayer, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.PhaseRewrite
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}
import it.evadid.vm.conversion.layer.AppliedPattern

/** The adjusting step for Arduino C: a Normalized tree with only what the shared tree can represent, one pattern per
  * kind of change:
  *
  *  - pointers to structs and arrays as references (decision C1b): `&s` and `*p` as the value itself, `p->f` as `p.f`
  *    ([[ArduinoTypes]]);
  *  - function prototypes left out, as every function of a sketch is known before it runs;
  *  - every declaration, statement and expression without a shared form ([[ArduinoUnsupported]]) replaced by
  *    [[ArduinoUnsupportedStatement]] or [[ArduinoUnsupportedExpression]] with its reason, top-down.
  */
private[conversion] object AdjustArduinoUnsupported extends PhaseRewrite[ArduinoSketch[Normalized], ArduinoSketch[Adjusted]] {
  override val id = "arduino-adjust-unsupported"

  override val layer: PipelineLayer = PipelineLayer.Adjusted

  /** Relevant: written back, `p->pin` reads `p.pin` and `&plant` reads `plant`. */
  val pointerAsReference: PatternInfo = PatternInfo("arduino-pointer-as-reference", relevant = true)
  /** Relevant: written back, the prototype is gone. */
  val prototypeLeftOut: PatternInfo = PatternInfo("arduino-prototype-left-out", relevant = true)
  /** Relevant, as [[unsupportedExpression]]: only Arduino C keeps the part, as its text. */
  val unsupportedStatement: PatternInfo = PatternInfo("arduino-unsupported-statement", relevant = true)
  val unsupportedExpression: PatternInfo = PatternInfo("arduino-unsupported-expression", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(pointerAsReference, prototypeLeftOut, unsupportedStatement, unsupportedExpression)

  override def rewrite(read: SourceProgram[ArduinoSketch[Normalized]]): StepResult[Program[ArduinoSketch[Adjusted]]] = {
    val adjusted = read.program.map(sketch)
    val prototypes = read.program.subtree.toVector.collect { case function: ArduinoFunctionDef[Normalized] @unchecked if function.body.isEmpty =>
      AppliedPattern.diagnostic(prototypeLeftOut, function.origin.location)
    }

    def reported(pattern: PatternInfo, origin: Origin, reason: UnsupportedReason) =
      AppliedPattern.diagnostic(pattern, Messages.notSupported(reason.text), origin.location)

    StepResult.Succeeded(adjusted, prototypes ++ adjusted.subtree.toVector.flatMap {
      case node: ArduinoUnsupportedStatement => Some(reported(unsupportedStatement, node.origin, node.reason))
      case node: ArduinoUnsupportedExpression => Some(reported(unsupportedExpression, node.origin, node.reason))
      case node: ArduinoAstElement[?] => node.origin match {
        case Origin.Replaced(pointerAsReference.id, of) => Some(AppliedPattern.diagnostic(pointerAsReference, of.location))
        case _ => None
      }
      case _ => None
    })
  }

  def sketch(value: ArduinoSketch[Normalized]): ArduinoSketch[Adjusted] = {
    val globals = ArduinoTypes.globals(value)
    ArduinoSketch(value.origin, value.statements.filterNot(isPrototype).map(Adjusting(globals).statement))
  }

  private def isPrototype(statement: ArduinoStatement[Normalized]): Boolean = statement match {
    case function: ArduinoFunctionDef[Normalized] => function.body.isEmpty
    case _ => false
  }

  /** The traversal with the declared types in scope. */
  private final case class Adjusting(types: ArduinoTypes) extends ArduinoPhaseChange[Normalized, Adjusted] {
    private def unsupported(value: ArduinoStatement[Normalized], reason: UnsupportedReason): ArduinoStatement[Adjusted] =
      ArduinoUnsupportedStatement(value.origin.replacedBy(unsupportedStatement.id), reason, value)

    private def unsupported(value: ArduinoExpression[Normalized], reason: UnsupportedReason): ArduinoExpression[Adjusted] =
      ArduinoUnsupportedExpression(value.origin.replacedBy(unsupportedExpression.id), reason, value)

    override def statement(value: ArduinoStatement[Normalized]): ArduinoStatement[Adjusted] = ArduinoUnsupported.statement(value) match {
      case Some(reason) => unsupported(value, reason)
      case None => value match {
        case function: ArduinoFunctionDef[Normalized] => Adjusting(types ++ ArduinoTypes.within(function)).carried(function)
        case shared: ArduinoInEveryPhase[Normalized @unchecked] => carriedStatement(shared)
        // Constructs that never have a shared form; ArduinoUnsupported gives each a reason, so these are not reached.
        case other: ArduinoUpToNormalizedNode[?] => unsupported(other, UnsupportedReason.NoSharedStatement)
      }
    }

    override def expression(value: ArduinoExpression[Normalized]): ArduinoExpression[Adjusted] = ArduinoUnsupported.expression(value) match {
      case Some(reason) => unsupported(value, reason)
      case None => value match {
        case ArduinoAddressOf(origin, operand@ArduinoName(_, name)) if types.referable(name) => referenced(origin, operand)
        case ArduinoDereference(origin, operand@ArduinoName(_, name)) if types.pointsToStruct(name) => referenced(origin, operand)
        case _: ArduinoAddressOf[?] => unsupported(value, UnsupportedReason.Construct("&"))
        case _: ArduinoDereference[?] => unsupported(value, UnsupportedReason.Construct("*"))
        case ArduinoMember(origin, receiver, name, true) =>
          ArduinoMember(origin.replacedBy(pointerAsReference.id), expression(receiver), name)
        case shared: ArduinoInEveryPhase[Normalized @unchecked] => carriedExpression(shared)
        // Constructs that never have a shared form; ArduinoUnsupported gives each a reason, so these are not reached.
        case other: ArduinoUpToNormalizedNode[?] => unsupported(other, UnsupportedReason.NoSharedExpression)
      }
    }

    /** `&name` or `*name` as `name`. */
    private def referenced(origin: Origin, operand: ArduinoName[Normalized]): ArduinoExpression[Adjusted] =
      ArduinoName(origin.replacedBy(pointerAsReference.id), operand.name)
  }
}
