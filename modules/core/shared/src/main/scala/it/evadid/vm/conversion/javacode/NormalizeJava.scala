package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineLayer, PipelineLocation, PipelineMessage, StepResult}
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

  override val description: LanguageMap[HumanLanguage] = PipelineMessage(
    "Java's shorthand assignments and array brackets after names become their plain forms.",
    "Javas Kurzformen von Zuweisungen und Array-Klammern nach Namen werden ihre einfachen Formen.", "Les affectations abrégées de Java et les crochets de tableau après les noms prennent leur forme simple.")

  /** Relevant: written back, `x += y` reads `x = x + y`. */
  val compoundAssignment: PatternInfo = PatternInfo("java-compound-assignment", relevant = true,
    "A compound assignment x op= y becomes x = x op y.", "Eine Zuweisung x op= y wird x = x op y.", "Une affectation composée x op= y devient x = x op y.")
  /** Relevant: written back, `i++` reads `i = i + 1`. */
  val increment: PatternInfo = PatternInfo("java-increment", relevant = true, "An increment i++ becomes i = i + 1.",
    "Ein Inkrement i++ wird i = i + 1.", "Une incrémentation i++ devient i = i + 1.")

  /** Relevant: written back, `int a[]` reads `int[] a`. */
  val bracketsAfterName: PatternInfo = PatternInfo("java-array-brackets-after-name", relevant = true,
    "Array brackets after a name, int a[], move to the type: int[] a.", "Array-Klammern nach einem Namen, int a[], gehören zum Typ: int[] a.", "Les crochets de tableau après un nom, int a[], passent au type : int[] a.")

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

  def unit(value: JavaCompilationUnit[Parsed]): JavaCompilationUnit[Normalized] = JavaCompilationUnit(value.origin, value.statements.map(statement))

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

  private def block(value: JavaBlock[Parsed]): JavaBlock[Normalized] = JavaBlock(value.origin, value.statements.map(statement))

  private def annotation(value: JavaAnnotation[Parsed]): JavaAnnotation[Normalized] = JavaAnnotation(value.origin, value.name, value.arguments.map(expression))

  /** `javaType` with `brackets` array dimensions more. */

  /** The origin of a declaration with `brackets` after its name, which moves them to its type. */
  private def declared(origin: Origin, brackets: Int): Origin = if brackets > 0 then origin.replacedBy(bracketsAfterName.id) else origin

  def variable(value: JavaVariableDeclaration[Parsed]): JavaVariableDeclaration[Normalized] =
    JavaVariableDeclaration(declared(value.origin, value.bracketsAfterName), value.name, value.nameSpan, JavaType.arrayOf(value.javaType, value.bracketsAfterName),
      value.value.map(expression), value.modifiers, value.annotations.map(annotation), value.varargs)

  private def switchCase(value: JavaSwitchCase[Parsed]): JavaSwitchCase[Normalized] =
    JavaSwitchCase(value.origin, value.labels.map(expression), block(value.body))

  private def pattern(value: JavaPattern[Parsed]): JavaPattern[Normalized] = value match {
    case JavaTypePattern(span, javaType, name) => JavaTypePattern(span, javaType, name)
    case JavaRecordPattern(span, javaType, components) => JavaRecordPattern(span, javaType, components.map(pattern))
  }

  def statement(value: JavaStatement[Parsed]): JavaStatement[Normalized] = value match {
    case JavaComment(span, text) => JavaComment(span, text)
    case JavaUnparsable(span, reason) => JavaUnparsable(span, reason)
    case JavaEmptyStatement(span) => JavaEmptyStatement(span)
    case JavaPackage(span, name) => JavaPackage(span, name)
    case JavaImport(span, name, isStatic, importAll) => JavaImport(span, name, isStatic, importAll)
    case JavaReturn(span, result) => JavaReturn(span, result.map(expression))
    case JavaThrow(span, thrown) => JavaThrow(span, expression(thrown))
    case JavaYield(span, result) => JavaYield(span, expression(result))
    case JavaBreak(span, label) => JavaBreak(span, label)
    case JavaContinue(span, label) => JavaContinue(span, label)
    case JavaLabeled(span, label, inner) => JavaLabeled(span, label, statement(inner))
    case JavaAssert(span, condition, message) => JavaAssert(span, expression(condition), message.map(expression))
    case JavaSynchronized(span, lock, body) => JavaSynchronized(span, expression(lock), block(body))
    case JavaBlockStatement(span, isStatic, body) => JavaBlockStatement(span, isStatic, block(body))
    case JavaVariableDeclarations(span, declarations) => JavaVariableDeclarations(span, declarations.map(variable))
    case JavaIf(span, condition, thenBlock, elseBlock) => JavaIf(span, expression(condition), block(thenBlock), elseBlock.map(block))
    case JavaWhile(span, condition, body) => JavaWhile(span, expression(condition), block(body))
    case JavaDoWhile(span, body, condition) => JavaDoWhile(span, block(body), expression(condition))
    case JavaFor(span, init, condition, update, body) => JavaFor(span, init.map(statement), condition.map(expression), update.map {
      case increment: JavaUpdate[Parsed] if assignable(increment.operand) =>
        JavaAssignmentExpression(increment.origin.replacedBy(NormalizeJava.increment.id), expression(increment.operand), changed(increment))
      case other => expression(other)
    }, block(body))
    case JavaForEach(span, item, iterable, body) => JavaForEach(span, variable(item), expression(iterable), block(body))
    case JavaSwitch(span, selector, cases) => JavaSwitch(span, expression(selector), cases.map(switchCase))
    case JavaTry(span, body, catches, finallyBlock, resources) => JavaTry(span, block(body), catches.map(clause =>
      JavaCatchClause(clause.origin, variable(clause.parameter), block(clause.body), clause.otherTypes)), finallyBlock.map(block), resources.map(statement))
    case definition: JavaClassDef[Parsed] => JavaClassDef(definition.origin, definition.name, definition.modifiers, definition.extendsTypes,
      definition.implementsTypes, block(definition.body), definition.kind, definition.typeParameters, definition.permits,
      definition.components.map(variable), definition.constants.map(constant => JavaEnumConstant(constant.origin, constant.name,
        constant.arguments.map(expression), constant.body.map(block), constant.annotations.map(annotation))), definition.annotations.map(annotation))
    case method: JavaMethodDef[Parsed] => JavaMethodDef(declared(method.origin, method.bracketsAfterName), method.name, method.modifiers,
      method.returnType.map(JavaType.arrayOf(_, method.bracketsAfterName)), method.parameters.map(variable), method.body.map(block), method.signature,
      method.typeParameters, method.throws, method.annotations.map(annotation), defaultValue = method.defaultValue.map(expression), compact = method.compact)
    case declaration: JavaVariableDeclaration[Parsed] => variable(declaration)
    case JavaAssignment(span, target, assigned) => JavaAssignment(span, expression(target), expression(assigned))
    case JavaCompoundAssignment(origin, target, operator, assigned) =>
      JavaAssignment(origin.replacedBy(compoundAssignment.id), expression(target), compound(origin, target, operator, assigned))
    case JavaExpressionStatement(origin, increment: JavaUpdate[Parsed]) if assignable(increment.operand) =>
      JavaAssignment(origin.replacedBy(NormalizeJava.increment.id), expression(increment.operand), changed(increment))
    case JavaExpressionStatement(span, evaluated) => JavaExpressionStatement(span, expression(evaluated))
  }

  def expression(value: JavaExpression[Parsed]): JavaExpression[Normalized] = value match {
    case JavaLiteral(span, kind, raw) => JavaLiteral(span, kind, raw)
    case JavaName(span, name) => JavaName(span, name)
    case JavaThis(span) => JavaThis(span)
    case JavaFieldAccess(span, receiver, name) => JavaFieldAccess(span, expression(receiver), name)
    case JavaMethodCall(span, receiver, name, arguments, callee, typeArguments) =>
      JavaMethodCall(span, receiver.map(expression), name, arguments.map(expression), callee, typeArguments)
    case JavaCallOnValue(span, callee, arguments) => JavaCallOnValue(span, expression(callee), arguments.map(expression))
    case JavaSubscript(span, receiver, index) => JavaSubscript(span, expression(receiver), expression(index))
    case JavaNew(span, javaType, arguments, body) => JavaNew(span, javaType, arguments.map(expression), body.map(block))
    case JavaSuper(span) => JavaSuper(span)
    case JavaConstructorCall(span, ofSuperclass, arguments) => JavaConstructorCall(span, ofSuperclass, arguments.map(expression))
    case JavaClassLiteral(span, javaType) => JavaClassLiteral(span, javaType)
    case JavaQualifiedThis(span, qualifier) => JavaQualifiedThis(span, qualifier)
    case JavaInstanceOf(span, tested, tested2) => JavaInstanceOf(span, expression(tested), pattern(tested2))
    case JavaPatternLabel(span, labelPattern, guard) => JavaPatternLabel(span, labelPattern.map(pattern), guard.map(expression))
    case JavaArrayCreation(span, elementType, dimensions, initializer) =>
      JavaArrayCreation(span, elementType, dimensions.map(expression), initializer.map(values => JavaArrayInitializer(values.origin, values.values.map(expression))))
    case JavaArrayInitializer(span, values) => JavaArrayInitializer(span, values.map(expression))
    case JavaAssignmentExpression(span, target, assigned) => JavaAssignmentExpression(span, expression(target), expression(assigned))
    case JavaCompoundAssignmentExpression(origin, target, operator, assigned) =>
      JavaAssignmentExpression(origin.replacedBy(compoundAssignment.id), expression(target), compound(origin, target, operator, assigned))
    case JavaLambda(span, parameters, body) => JavaLambda(span, parameters, block(body))
    case JavaSwitchExpression(span, selector, cases) => JavaSwitchExpression(span, expression(selector), cases.map(switchCase))
    case JavaMethodReference(span, receiver, name) => JavaMethodReference(span, receiver.map(expression), name)
    case JavaConditional(span, condition, whenTrue, whenFalse) => JavaConditional(span, expression(condition), expression(whenTrue), expression(whenFalse))
    case JavaBinary(span, left, operator, right) => JavaBinary(span, expression(left), operator, expression(right))
    case JavaUnary(span, operator, operand) => JavaUnary(span, operator, expression(operand))
    case JavaUpdate(span, operand, increment, prefix) => JavaUpdate(span, expression(operand), increment, prefix)
    case JavaCast(span, javaType, operand) => JavaCast(span, javaType, expression(operand))
    case JavaParenthesized(span, inner) => JavaParenthesized(span, expression(inner))
  }
}
