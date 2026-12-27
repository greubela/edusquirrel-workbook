package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.layer.{PatternInfo, PipelineLayer, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.{Origin, PhaseRewrite}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.layer.AppliedPattern

/** The normalizing step for Arduino C: a tree as Parsed in its canonical form, with unchanged behaviour, one pattern per
  * kind of change, as Java's ([[it.evadid.vm.conversion.javacode.NormalizeJava]]):
  *
  *  - a compound assignment `x op= y` becomes `x = x op y`;
  *  - an increment `i++` or `--i` as a statement or a loop's update becomes `i = i + 1`; inside other expressions it
  *    stays (and has no shared form);
  *  - a declaration of several variables `int a, b = 2;` becomes one declaration each.
  */
private[conversion] object NormalizeArduino extends PhaseRewrite[ArduinoSketch[Parsed], ArduinoSketch[Normalized]] {
  override val id = "arduino-normalize"

  override val layer: PipelineLayer = PipelineLayer.Normalized

  /** Relevant: written back, `x += y` reads `x = x + y`. */
  val compoundAssignment: PatternInfo = PatternInfo("arduino-compound-assignment", relevant = true)
  /** Relevant: written back, `i++` reads `i = i + 1`. */
  val increment: PatternInfo = PatternInfo("arduino-increment", relevant = true)
  /** Relevant: written back, `int a, b;` reads `int a;` and `int b;`. */
  val splitDeclarations: PatternInfo = PatternInfo("arduino-split-declarations", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(compoundAssignment, increment, splitDeclarations)

  override def rewrite(read: SourceProgram[ArduinoSketch[Parsed]]): StepResult[Program[ArduinoSketch[Normalized]]] =
    StepResult.Succeeded(read.program.map(sketch), read.program.subtree.toVector.flatMap {
      case node: ArduinoCompoundAssignment => Some(AppliedPattern.diagnostic(compoundAssignment, node.origin.location))
      case node: ArduinoCompoundAssignmentExpression => Some(AppliedPattern.diagnostic(compoundAssignment, node.origin.location))
      case statement@ArduinoExpressionStatement(_, update: ArduinoUpdate[?]) if assignable(update.operand) =>
        Some(AppliedPattern.diagnostic(increment, statement.origin.location))
      case loop: ArduinoFor[?] => loop.update.collect { case update: ArduinoUpdate[?] if assignable(update.operand) =>
        AppliedPattern.diagnostic(increment, update.origin.location)
      }
      case node: ArduinoVariableDeclarations => Some(AppliedPattern.diagnostic(splitDeclarations, node.origin.location))
      case _ => None
    })

  def sketch(value: ArduinoSketch[Parsed]): ArduinoSketch[Normalized] = ArduinoSketch(value.origin, value.statements.flatMap(statements))

  /** A target `i++` can assign to. */
  private def assignable(target: ArduinoExpression[?]): Boolean = target match {
    case _: ArduinoName[?] | _: ArduinoMember[?] | _: ArduinoSubscript[?] => true
    case _ => false
  }

  private def compound(origin: Origin, target: ArduinoExpression[Parsed], operator: ArduinoBinaryOperator, value: ArduinoExpression[Parsed]): ArduinoExpression[Normalized] =
    ArduinoBinary[Normalized](origin.replacedBy(compoundAssignment.id), expression(target), operator, expression(value))

  /** `operand ± 1` */
  private def changed(update: ArduinoUpdate[Parsed]): ArduinoExpression[Normalized] =
    ArduinoBinary(update.origin.replacedBy(increment.id), expression(update.operand), if update.increment then ArduinoBinaryOperator.Plus else ArduinoBinaryOperator.Minus,
      ArduinoLiteral(update.origin.replacedBy(increment.id), ArduinoLiteralKind.Integer, "1"))

  private object Normalizing extends ArduinoPhaseChange[Parsed, Normalized] {
    override def statement(value: ArduinoStatement[Parsed]): ArduinoStatement[Normalized] = NormalizeArduino.statement(value)

    override def expression(value: ArduinoExpression[Parsed]): ArduinoExpression[Normalized] = NormalizeArduino.expression(value)

    override def part(value: ArduinoAstElement[Parsed]): ArduinoAstElement[Normalized] = value match {
      case block: ArduinoBlock[Parsed] => ArduinoBlock(block.origin, block.statements.flatMap(statements))
      case other => super.part(other)
    }
  }

  /** A statement as the statements it normalizes to: one each, a declaration of several variables one per variable. */
  private def statements(value: ArduinoStatement[Parsed]): Vector[ArduinoStatement[Normalized]] = value match {
    case ArduinoVariableDeclarations(origin, declarations) =>
      declarations.map(declaration => Normalizing.carried(declaration).copy(origin = declaration.origin.replacedBy(splitDeclarations.id)))
    case other => Vector(statement(other))
  }

  def statement(value: ArduinoStatement[Parsed]): ArduinoStatement[Normalized] = value match {
    case loop: ArduinoFor[Parsed] => Normalizing.carried(loop).copy(init = loop.init.flatMap(statements), update = loop.update.map {
      case update: ArduinoUpdate[Parsed] if assignable(update.operand) =>
        ArduinoAssignmentExpression(update.origin.replacedBy(increment.id), expression(update.operand), changed(update))
      case other => expression(other)
    })
    case ArduinoCompoundAssignment(origin, target, operator, assigned) =>
      ArduinoAssignment(origin.replacedBy(compoundAssignment.id), expression(target), compound(origin, target, operator, assigned))
    case ArduinoExpressionStatement(origin, update: ArduinoUpdate[Parsed]) if assignable(update.operand) =>
      ArduinoAssignment(origin.replacedBy(increment.id), expression(update.operand), changed(update))
    // A declaration of several variables in a single-statement body: a block of them.
    case declarations: ArduinoVariableDeclarations =>
      ArduinoBlockStatement(declarations.origin, ArduinoBlock(declarations.origin, statements(declarations)))
    case shared: ArduinoInEveryPhase[Parsed @unchecked] => Normalizing.carriedStatement(shared)
    case kept: ArduinoUpToNormalizedNode[Parsed @unchecked] => Normalizing.carriedStatement(kept)
  }

  def expression(value: ArduinoExpression[Parsed]): ArduinoExpression[Normalized] = value match {
    case ArduinoCompoundAssignmentExpression(origin, target, operator, assigned) =>
      ArduinoAssignmentExpression(origin.replacedBy(compoundAssignment.id), expression(target), compound(origin, target, operator, assigned))
    case shared: ArduinoInEveryPhase[Parsed @unchecked] => Normalizing.carriedExpression(shared)
    case kept: ArduinoUpToNormalizedNode[Parsed @unchecked] => Normalizing.carriedExpression(kept)
  }
}
