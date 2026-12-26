package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineLayer, PipelineLocation, Messages, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.{Origin, PhaseRewrite}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.layer.AppliedPattern

/** The normalizing step for Java: a Java tree as Parsed in its canonical form, with unchanged behaviour. Compound
  * assignments are Parsed only: `x op= y` becomes `x = x op y`, except `x /= y` and `x %= y`, whose implicit narrowing
  * depends on the operands' widths: they become `x = narrowed(x op y)` ([[JavaNarrowed]]). An increment `i++` or `--i`
  * as a statement or a loop's update becomes `i = i + 1`; inside other expressions it stays (and has no shared form).
  * Array brackets after a declared name belong to its type: `int a[]` (a field, local or parameter) is `int[] a`, and
  * `int values()[]` returns `int[]`. The other normalizing patterns run on the Normalized tree ([[JavaTreePattern]], [[MoveMainMethodsToGlobalCode]]).
  */
private[conversion] object NormalizeJava extends PhaseRewrite[JavaCompilationUnit[Parsed], JavaCompilationUnit[Normalized]] {
  override val id = "java-normalize"

  override val layer: PipelineLayer = PipelineLayer.Normalized


  /** Relevant: written back, `x += y` reads `x = x + y`. */
  val compoundAssignment: PatternInfo = PatternInfo("java-compound-assignment", relevant = true)
  /** Relevant: written back, `i++` reads `i = i + 1`. */
  val increment: PatternInfo = PatternInfo("java-increment", relevant = true)

  /** Relevant: written back, `int a[]` reads `int[] a`. */
  val bracketsAfterName: PatternInfo = PatternInfo("java-array-brackets-after-name", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(compoundAssignment, increment, bracketsAfterName)

  override def rewrite(read: SourceProgram[JavaCompilationUnit[Parsed]]): StepResult[Program[JavaCompilationUnit[Normalized]]] =
    StepResult.Succeeded(read.program.map(unit), read.program.subtree.toVector.flatMap {
      case node: JavaCompoundAssignment => Some(AppliedPattern.diagnostic(compoundAssignment, PipelineLocation.of(node.origin)))
      case node: JavaCompoundAssignmentExpression => Some(AppliedPattern.diagnostic(compoundAssignment, PipelineLocation.of(node.origin)))
      case statement@JavaExpressionStatement(_, update: JavaUpdate[?]) if assignable(update.operand) =>
        Some(AppliedPattern.diagnostic(increment, PipelineLocation.of(statement.origin)))
      case loop: JavaFor[?] => loop.update.collect { case update: JavaUpdate[?] if assignable(update.operand) =>
        AppliedPattern.diagnostic(increment, PipelineLocation.of(update.origin))
      }
      case node: JavaVariableDeclaration[?] if node.bracketsAfterName > 0 => Some(AppliedPattern.diagnostic(bracketsAfterName, PipelineLocation.of(node.origin)))
      case node: JavaMethodDef[?] if node.bracketsAfterName > 0 => Some(AppliedPattern.diagnostic(bracketsAfterName, PipelineLocation(Some(node.origin.module), node.signature)))
      case _ => None
    })

  def unit(value: JavaCompilationUnit[Parsed]): JavaCompilationUnit[Normalized] = Normalizing.carried(value)

  /** A target `i++` can assign to. */
  private def assignable(target: JavaExpression[?]): Boolean = target match {
    case _: JavaName[?] | _: JavaFieldAccess[?] | _: JavaSubscript[?] => true
    case _ => false
  }

  /** `target op value`, narrowed to the target's type for `/` and `%`. */
  private def compound(origin: Origin, target: JavaExpression[Parsed], operator: JavaBinaryOperator, value: JavaExpression[Parsed]): JavaExpression[Normalized] = {
    val binary = JavaBinary[Normalized](origin.replacedBy(compoundAssignment.id), expression(target), operator, expression(value))
    if operator == JavaBinaryOperator.Divide || operator == JavaBinaryOperator.Remainder then JavaNarrowed(origin.replacedBy(compoundAssignment.id), binary) else binary
  }

  /** `operand ± 1` */
  private def changed(update: JavaUpdate[Parsed]): JavaExpression[Normalized] =
    JavaBinary(update.origin.replacedBy(increment.id), expression(update.operand), if update.increment then JavaBinaryOperator.Plus else JavaBinaryOperator.Minus,
      JavaLiteral(update.origin.replacedBy(increment.id), JavaLiteralKind.Integer, "1"))

  /** The origin of a declaration with `brackets` after its name, which moves them to its type. */
  private def declared(origin: Origin, brackets: Int): Origin = if brackets > 0 then origin.replacedBy(bracketsAfterName.id) else origin

  private object Normalizing extends JavaPhaseChange[Parsed, Normalized] {
    override def variable(value: JavaVariableDeclaration[Parsed]): JavaVariableDeclaration[Normalized] =
      carried(value).copy(origin = declared(value.origin, value.bracketsAfterName), javaType = JavaType.arrayOf(value.javaType, value.bracketsAfterName),
        bracketsAfterName = 0)

    override def statement(value: JavaStatement[Parsed]): JavaStatement[Normalized] = NormalizeJava.statement(value)

    override def expression(value: JavaExpression[Parsed]): JavaExpression[Normalized] = NormalizeJava.expression(value)
  }

  def variable(value: JavaVariableDeclaration[Parsed]): JavaVariableDeclaration[Normalized] = Normalizing.variable(value)

  def statement(value: JavaStatement[Parsed]): JavaStatement[Normalized] = value match {
    case loop: JavaFor[Parsed] => Normalizing.carried(loop).copy(update = loop.update.map {
      case increment: JavaUpdate[Parsed] if assignable(increment.operand) =>
        JavaAssignmentExpression(increment.origin.replacedBy(NormalizeJava.increment.id), expression(increment.operand), changed(increment))
      case other => expression(other)
    })
    case method: JavaMethodDef[Parsed] => Normalizing.carried(method).copy(origin = declared(method.origin, method.bracketsAfterName),
      returnType = method.returnType.map(JavaType.arrayOf(_, method.bracketsAfterName)), bracketsAfterName = 0)
    case declaration: JavaVariableDeclaration[Parsed] => variable(declaration)
    case JavaCompoundAssignment(origin, target, operator, assigned) =>
      JavaAssignment(origin.replacedBy(compoundAssignment.id), expression(target), compound(origin, target, operator, assigned))
    case JavaExpressionStatement(origin, increment: JavaUpdate[Parsed]) if assignable(increment.operand) =>
      JavaAssignment(origin.replacedBy(NormalizeJava.increment.id), expression(increment.operand), changed(increment))
    case shared: JavaInEveryPhase[Parsed @unchecked] => Normalizing.carriedStatement(shared)
    case kept: JavaUpToNormalizedNode[Parsed @unchecked] => Normalizing.carriedStatement(kept)
  }

  def expression(value: JavaExpression[Parsed]): JavaExpression[Normalized] = value match {
    case JavaCompoundAssignmentExpression(origin, target, operator, assigned) =>
      JavaAssignmentExpression(origin.replacedBy(compoundAssignment.id), expression(target), compound(origin, target, operator, assigned))
    case shared: JavaInEveryPhase[Parsed @unchecked] => Normalizing.carriedExpression(shared)
    case kept: JavaUpToNormalizedNode[Parsed @unchecked] => Normalizing.carriedExpression(kept)
  }
}
