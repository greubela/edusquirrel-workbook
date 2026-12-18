package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{Origin, PatternInfo, PipelineLayer, PipelineLocation, PipelineMessage, StepResult}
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
  * A declaration in a typed place (a parameter, a loop variable) is rebuilt as it is: the method or loop around it
  * decides for it.
  *
  * Read module by module, the methods outside classes of the program's other modules (`elsewhere`, by name and number of
  * parameters) count as overloads too, as loose methods share one namespace ([[JavaUnsupported.looseMethods]]).
  */
private[conversion] class AdjustJavaUnsupported(elsewhere: Set[(String, Int)]) extends PhaseRewrite[JavaCompilationUnit[Normalized], JavaCompilationUnit[Adjusted]] {
  override val id = "java-adjust-unsupported"

  override val layer: PipelineLayer = PipelineLayer.Adjusted

  override val description: LanguageMap[HumanLanguage] = PipelineMessage(
    "Java without a shared form becomes an unsupported part with its reason.",
    "Java ohne gemeinsame Form wird ein nicht unterstützter Teil mit seinem Grund.", "Le Java sans forme commune devient une partie non prise en charge, avec sa raison.")

  override def patterns: Vector[PatternInfo] = Vector(AdjustJavaUnsupported.unsupportedStatement, AdjustJavaUnsupported.unsupportedExpression)

  /** Each unsupported part, reported with its reason. */
  override def rewrite(read: SourceProgram[JavaCompilationUnit[Normalized]]): StepResult[Program[JavaCompilationUnit[Adjusted]]] = {
    val overloads = JavaUnsupported.overloads(read.program, JavaLibraryClasses.isLibrary, elsewhere).map(overload => overload.method.origin -> overload).toMap
    val adjusted = read.program.map(Adjusting(overloads).unit)

    def reported(pattern: PatternInfo, origin: Origin, english: String, german: String, french: String) =
      AppliedPattern.diagnostic(pattern, PipelineMessage(s"Not supported: $english", s"Nicht unterstützt: $german", s"Non pris en charge : $french"), PipelineLocation.of(origin))

    StepResult.Succeeded(adjusted, adjusted.subtree.toVector.collect {
      case node: JavaUnsupportedStatement => overloads.get(node.original.origin).fold(reported(unsupportedStatement, node.origin, node.reason, node.reason, node.reason))(
        overload => reported(unsupportedStatement, node.origin, overload.english, overload.german, overload.french))
      case node: JavaUnsupportedExpression => reported(unsupportedExpression, node.origin, node.reason, node.reason, node.reason)
    })
  }

  private def unsupportedStatement = AdjustJavaUnsupported.unsupportedStatement

  private def unsupportedExpression = AdjustJavaUnsupported.unsupportedExpression

  /** The traversal, with the program's overloads without a shared form by their origin. */
  private final case class Adjusting(overloads: Map[Origin, JavaUnsupported.Overload]) {
    def unit(value: JavaCompilationUnit[Normalized]): JavaCompilationUnit[Adjusted] = JavaCompilationUnit(value.origin, value.statements.map(statement))

    private def block(value: JavaBlock[Normalized]): JavaBlock[Adjusted] = JavaBlock(value.origin, value.statements.map(statement))

    private def annotation(value: JavaAnnotation[Normalized]): JavaAnnotation[Adjusted] = JavaAnnotation(value.origin, value.name, value.arguments.map(expression))

    /** A declaration in a typed place, rebuilt as it is. */
    private def variable(value: JavaVariableDeclaration[Normalized]): JavaVariableDeclaration[Adjusted] =
      JavaVariableDeclaration(value.origin, value.name, value.nameSpan, value.javaType, value.value.map(expression), value.modifiers, value.annotations.map(annotation),
        value.varargs, value.bracketsAfterName)

    private def reason(value: JavaStatement[Normalized]): Option[String] = JavaUnsupported.statement(value).orElse(overloads.get(value.origin).map(_.english))

    private def statement(value: JavaStatement[Normalized]): JavaStatement[Adjusted] = reason(value) match {
      case Some(reason) => JavaUnsupportedStatement(value.origin.replacedBy(unsupportedStatement.id), reason, value)
      case None => value match {
        case JavaComment(span, text) => JavaComment(span, text)
        case JavaUnparsable(span, reason) => JavaUnparsable(span, reason)
        case JavaEmptyStatement(span) => JavaEmptyStatement(span)
        case JavaPackage(span, name) => JavaPackage(span, name)
        case JavaImport(span, name, isStatic, importAll) => JavaImport(span, name, isStatic, importAll)
        case JavaReturn(span, result) => JavaReturn(span, result.map(expression))
        case JavaIf(span, condition, thenBlock, elseBlock) => JavaIf(span, expression(condition), block(thenBlock), elseBlock.map(block))
        case JavaWhile(span, condition, body) => JavaWhile(span, expression(condition), block(body))
        case JavaFor(span, init, condition, update, body) => JavaFor(span, init.map(statement), condition.map(expression), update.map(expression), block(body))
        case JavaForEach(span, item, iterable, body) => JavaForEach(span, variable(item), expression(iterable), block(body))
        case definition: JavaClassDef[Normalized] => JavaClassDef(definition.origin, definition.name, definition.modifiers, definition.extendsTypes,
          definition.implementsTypes, block(definition.body), definition.kind, definition.typeParameters, definition.permits,
          definition.components.map(variable), definition.constants.map(constant => JavaEnumConstant(constant.origin, constant.name,
            constant.arguments.map(expression), constant.body.map(block), constant.annotations.map(annotation))), definition.annotations.map(annotation))
        case method: JavaMethodDef[Normalized] => JavaMethodDef(method.origin, method.name, method.modifiers, method.returnType,
          method.parameters.map(variable), method.body.map(block), method.signature, method.typeParameters, method.throws, method.annotations.map(annotation),
          method.bracketsAfterName, method.defaultValue.map(expression), method.compact)
        case declaration: JavaVariableDeclaration[Normalized] => variable(declaration)
        case JavaAssignment(span, target, assigned) => JavaAssignment(span, expression(target), expression(assigned))
        case JavaExpressionStatement(span, evaluated) => JavaExpressionStatement(span, expression(evaluated))
        // Constructs that never have a shared form; JavaUnsupported gives each a reason, so these are not reached.
        case other@(_: JavaThrow[?] | _: JavaYield[?] | _: JavaBreak[?] | _: JavaContinue[?] | _: JavaLabeled[?] | _: JavaAssert[?] |
                    _: JavaSynchronized[?] | _: JavaBlockStatement[?] | _: JavaVariableDeclarations[?] | _: JavaDoWhile[?] | _: JavaSwitch[?] | _: JavaTry[?]) =>
          JavaUnsupportedStatement(other.origin.replacedBy(unsupportedStatement.id), UnsupportedReason.NoSharedStatement.english, other)
      }
    }

    private def expression(value: JavaExpression[Normalized]): JavaExpression[Adjusted] = JavaUnsupported.expression(value) match {
      case Some(reason) => JavaUnsupportedExpression(value.origin.replacedBy(unsupportedExpression.id), reason, value)
      case None => value match {
        case JavaLiteral(span, kind, raw) => JavaLiteral(span, kind, raw)
        case JavaName(span, name) => JavaName(span, name)
        case JavaThis(span) => JavaThis(span)
        case JavaFieldAccess(span, receiver, name) => JavaFieldAccess(span, expression(receiver), name)
        case JavaMethodCall(span, receiver, name, arguments, callee, typeArguments) =>
          JavaMethodCall(span, receiver.map(expression), name, arguments.map(expression), callee, typeArguments)
        case JavaSubscript(span, receiver, index) => JavaSubscript(span, expression(receiver), expression(index))
        case JavaNew(span, javaType, arguments, body) => JavaNew(span, javaType, arguments.map(expression), body.map(block))
        case JavaArrayCreation(span, elementType, dimensions, initializer) => JavaArrayCreation(span, elementType, dimensions.map(expression),
          initializer.map(values => JavaArrayInitializer(values.origin, values.values.map(expression))))
        case JavaArrayInitializer(span, values) => JavaArrayInitializer(span, values.map(expression))
        case JavaAssignmentExpression(span, target, assigned) => JavaAssignmentExpression(span, expression(target), expression(assigned))
        case JavaNarrowed(span, narrowed) => JavaNarrowed(span, expression(narrowed))
        case JavaBinary(span, left, operator, right) => JavaBinary(span, expression(left), operator, expression(right))
        case JavaUnary(span, operator, operand) => JavaUnary(span, operator, expression(operand))
        case JavaCast(span, javaType, operand) => JavaCast(span, javaType, expression(operand))
        case JavaParenthesized(span, inner) => JavaParenthesized(span, expression(inner))
        // Constructs that never have a shared form; JavaUnsupported gives each a reason, so these are not reached.
        case other@(_: JavaCallOnValue[?] | _: JavaSuper[?] | _: JavaConstructorCall[?] | _: JavaClassLiteral[?] | _: JavaQualifiedThis[?] |
                    _: JavaInstanceOf[?] | _: JavaPatternLabel[?] | _: JavaLambda[?] | _: JavaSwitchExpression[?] | _: JavaMethodReference[?] |
                    _: JavaConditional[?] | _: JavaUpdate[?]) =>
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
  val unsupportedStatement: PatternInfo = PatternInfo("java-unsupported-statement", relevant = true,
    "A declaration or statement without a shared form becomes an unsupported part.",
    "Eine Deklaration oder Anweisung ohne gemeinsame Form wird ein nicht unterstützter Teil.", "Une déclaration ou instruction sans forme commune devient une partie non prise en charge.")
  val unsupportedExpression: PatternInfo = PatternInfo("java-unsupported-expression", relevant = true,
    "An expression without a shared form becomes an unsupported part.", "Ein Ausdruck ohne gemeinsame Form wird ein nicht unterstützter Teil.", "Une expression sans forme commune devient une partie non prise en charge.")

}
