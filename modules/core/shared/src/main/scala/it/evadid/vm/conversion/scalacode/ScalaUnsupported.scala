package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.intrinsics.OperatorIntrinsics
import it.evadid.vm.conversion.layer.{Origin, Program}
import it.evadid.vm.diagnostics.UnsupportedReason as Reason

/** Which valid Scala has no shared form, and why, as far as a node tells on its own; the scope is Java's
  * ([[it.evadid.vm.conversion.javacode.JavaUnsupported]]). The adjusting step ([[AdjustScalaUnsupported]]) asks here.
  * The lowering ([[ScalaToNeutral]]) adds the reasons that need more: what names and types a value has.
  */
private[conversion] object ScalaUnsupported {
  private val sharedModifiers = Set(ScalaModifier.Private, ScalaModifier.Protected, ScalaModifier.Override, ScalaModifier.Final)

  private def unsupportedType(value: ScalaType): Option[Reason] = ScalaTypeLowering.unsupported(value)

  private def marks(modifiers: Vector[ScalaModifier], annotations: Vector[ScalaAnnotation]): Option[Reason] =
    Option.when(annotations.nonEmpty)(Reason.Annotations).orElse(modifiers.find(!sharedModifiers(_)).map(modifier => Reason.Modifier(modifier.word)))

  private def parameters[P](owner: String, lists: Vector[Vector[ScalaParameter[P]]]): Option[Reason] = {
    val all = lists.flatten
    Option.when(lists.size > 1)(Reason.Construct(s"$owner(...)(...)"))
      .orElse(Option.when(all.exists(_.repeated))(Reason.VariableArguments))
      .orElse(Option.when(all.exists(_.default.nonEmpty))(Reason.DefaultParameters(owner)))
      .orElse(all.flatMap(parameter => unsupportedType(parameter.scalaType).orElse(marks(parameter.modifiers, Vector.empty))).headOption)
  }

  private def classDefinition[P](definition: ScalaClassDef[P]): Option[Reason] = (definition.kind match {
    case ScalaClassKind.Trait => Some(Reason.Construct("trait"))
    case ScalaClassKind.Enum => Some(Reason.Enums)
    case ScalaClassKind.Object if definition.parents.nonEmpty => Some(Reason.Construct("object ... extends ..."))
    case ScalaClassKind.Class | ScalaClassKind.Object => None
  }).orElse(Option.when(definition.modifiers.contains(ScalaModifier.Case))(Reason.Construct(s"case ${definition.kind.word}")))
    .orElse(Option.when(definition.modifiers.contains(ScalaModifier.Abstract))(Reason.AbstractClass))
    .orElse(Option.when(definition.typeParameters.nonEmpty)(Reason.GenericClasses))
    .orElse(Option.when(definition.parents.size > 1)(Reason.OneSuperclass))
    .orElse(definition.parents.flatMap(parent => unsupportedType(parent.scalaType)).headOption)
    .orElse(parameters(definition.name, definition.lists))
    .orElse(marks(definition.modifiers, definition.annotations))
    .orElse(classBody(definition))

  /** A class with members no class of the shared tree has; its other statements are its constructor's. */
  private def classBody[P](definition: ScalaClassDef[P]): Option[Reason] = {
    val methods = definition.members.collect { case method: ScalaFunctionDef[P] => method }
    Option.when(definition.members.exists(_.isInstanceOf[ScalaClassDef[?]]))(Reason.ClassMember)
      .orElse(Option.when(definition.kind == ScalaClassKind.Object && definition.members.exists {
        case _: ScalaVariableDef[?] | _: ScalaFunctionDef[?] | _: ScalaComment[?] | _: ScalaUnparsable[?] => false
        case member => statement(member).isEmpty
      })(Reason.StaticInitializers))
      .orElse(Option.when(methods.exists(method => Set("toString", "equals", "hashCode")(method.name)))(Reason.ObjectMethods))
  }

  private def function[P](function: ScalaFunctionDef[P]): Option[Reason] = {
    val starts = function.annotations.contains(ScalaAnnotation.Main)
    Option.when(function.name == "this")(Reason.OverloadedConstructor(signature(function)))
      .orElse(Option.when(function.typeParameters.nonEmpty)(Reason.GenericMethods))
      .orElse(Option.when(starts && function.parameters.nonEmpty)(Reason.ProgramArguments))
      .orElse(Option.when(function.body.isEmpty)(Reason.MethodsWithoutBody))
      .orElse(parameters(function.name, function.lists))
      .orElse(function.returnType.flatMap(unsupportedType))
      .orElse(marks(function.modifiers, function.annotations.filterNot(_ == ScalaAnnotation.Main)))
  }

  /** Why a statement or definition has no shared form. */
  def statement[P](statement: ScalaStatement[P]): Option[Reason] = statement match {
    case ScalaOtherStatement(_, reason) => Some(reason)
    case definition: ScalaClassDef[P] => classDefinition(definition)
    case definition: ScalaFunctionDef[P] => function(definition)
    case variable: ScalaVariableDef[P] => variable.scalaType.flatMap(unsupportedType).orElse(marks(variable.modifiers, variable.annotations))
    case attempt: ScalaTry[P] => Option.when(attempt.finallyBlock.nonEmpty)(Reason.Construct("finally")).orElse(attempt.catches.flatMap(clause => clause.scalaType match {
      case None => Some(Reason.CatchWithoutClass)
      case Some(_: ScalaType.Other) => Some(Reason.MultiCatch)
      case Some(caught) => unsupportedType(caught)
    }).headOption)
    case _ => None
  }

  /** Why an expression has no shared form. */
  def expression[P](expression: ScalaExpression[P]): Option[Reason] = expression match {
    case ScalaOtherExpression(_, reason) => Some(reason)
    case ScalaStatementValue(_, _: ScalaIf[?]) => Some(Reason.ConditionalExpressions)
    case ScalaStatementValue(_, _: ScalaTry[?]) => Some(Reason.Construct("try"))
    case ScalaStatementValue(_, _) => Some(Reason.NestedBlocks)
    case ScalaNamedArgument(_, name, _) => Some(Reason.Construct(s"$name = ..."))
    case ScalaLiteral(_, ScalaLiteralKind.OtherNumber, raw) => ScalaNumberLiteral.read(raw).left.toOption
    case ScalaUnary(_, operator, _) if OperatorIntrinsics.read(AppLanguage.Scala, operator).isEmpty => Some(Reason.Operator(operator))
    // An entry of a dictionary, `"a" -> 1`, is the lowering's.
    case ScalaBinary(_, _, operator, _) if operator != "->" && OperatorIntrinsics.read(AppLanguage.Scala, operator).isEmpty => Some(Reason.Operator(operator))
    case _ => None
  }

  private def signature(function: ScalaFunctionDef[?]): String = s"${function.name}(${function.parameters.map(_.scalaType.spelling).mkString(", ")})"

  /** The functions and methods of `program` that overload another with as many parameters, by their origin: the shared
    * form tells functions of one name apart by their number of parameters. A class and its companion are one.
    */
  def overloads[P](program: Program[ScalaUnit[P]]): Map[Origin, Reason] = {
    def functions(statements: Seq[ScalaStatement[P]]) = statements.collect { case function: ScalaFunctionDef[P] if function.name != "this" => function }

    val top = program.globalCode.flatMap(_.statements)
    val owners = top.collect { case owner: ScalaClassDef[P] => owner }.groupMap(_.name)(owner => functions(owner.members)).values.map(_.flatten)
    (functions(top) +: owners.toVector).flatMap(scope => scope.groupBy(function => function.name -> function.parameters.size).values.filter(_.size > 1).flatten)
      .map(function => function.origin -> Reason.OverloadedMethod(signature(function))).toMap
  }
}
