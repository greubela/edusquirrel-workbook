package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.layer.{PipelineLocation, PipelineMessage, Program, SameTypePattern}
import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Where Java widens a whole number to a decimal by itself: a `double` variable's value and a `double` method's result.
  * The shared tree converts such a value explicitly (`float(n)`), as other languages need; Java writes it there as Java
  * is usually written, without the cast (`double x = n`, [[widened]]), so a cast in that place is not written back
  * ([[WideningCastsLeftOut]]).
  */
private[conversion] object JavaImplicitWidening {
  /** The whole number that `value`, in a place that takes a `wanted` value, is or converts to a decimal: Java writes it
    * there as the whole number, without a cast. A whole-number literal is written as a decimal instead (`3.0`).
    */
  def widened(value: BeExpression, wanted: BeDataType): Option[BeExpression] = {
    def whole(expression: BeExpression) = expression.staticInformationExpression.staticType == BeDataType.Int
    (value, wanted) match {
      case (BeUseValue(_: BeDataValueLiteral, _), _) => None
      case (call: BeFunctionCall, BeDataType.Numeric) if call.funcDef.intrinsic.contains(BeIntrinsic.ToNumber) && call.arguments.size == 1 &&
          whole(call.arguments.head) => widened(call.arguments.head, wanted).orElse(call.arguments.headOption)
      case (other, BeDataType.Numeric) if whole(other) => Some(other)
      case _ => None
    }
  }
}

/** Reports the casts to `double` that Java writes back without the cast ([[JavaImplicitWidening]]): a `double`
  * variable's value or a `double` method's result cast with `(double)`. Relevant: written back, `double x = (double) n`
  * reads `double x = n`. The tree stays as it is. The operand's type is not known here: a cast of a decimal, which is
  * written back, is reported too.
  */
private[conversion] object WideningCastsLeftOut extends SameTypePattern[Program[JavaCompilationUnit[Normalized]]] {
  override val id = "java-widening-cast-left-out"
  override val relevant = true
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "Java widens a whole number to a decimal by itself in a double variable or result: double x = (double) n is written back as double x = n.",
    "Java macht eine ganze Zahl in einer double-Variable oder einem double-Ergebnis selbst zur Dezimalzahl: double x = (double) n wird als double x = n zurückgeschrieben.")

  private def widening(value: Option[JavaExpression[Normalized]]): Option[JavaCast[Normalized]] = value.collect {
    case cast @ JavaCast(_, JavaType.Primitive.Double, _) => cast
  }

  private def casts(ast: Program[JavaCompilationUnit[Normalized]]): Seq[JavaCast[Normalized]] = ast.subtree.toSeq.flatMap {
    case JavaVariableDeclaration(_, _, _, JavaType.Primitive.Double, value, _, _, _, _) => widening(value.map(_.asInstanceOf[JavaExpression[Normalized]]))
    case JavaAssignment(_, _: JavaName[?], value) => widening(Some(value.asInstanceOf[JavaExpression[Normalized]]))
    case method: JavaMethodDef[?] if method.returnType.contains(JavaType.Primitive.Double) => method.body.toSeq.flatMap(_.subtree.collect {
      case JavaReturn(_, value) => widening(value.map(_.asInstanceOf[JavaExpression[Normalized]]))
    }.flatten)
    case _ => None
  }

  override def matchesPattern(ast: Program[JavaCompilationUnit[Normalized]]): Boolean = casts(ast).nonEmpty

  override protected def astWithReplacement(in: Program[JavaCompilationUnit[Normalized]]): Program[JavaCompilationUnit[Normalized]] = in

  override def replacedLocations(ast: Program[JavaCompilationUnit[Normalized]]): Seq[PipelineLocation] =
    casts(ast).map(cast => PipelineLocation.of(cast.origin))
}
