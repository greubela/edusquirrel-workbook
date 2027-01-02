package it.evadid.vm.conversion.dependencies

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeTry}
import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeNamedFunction, BeDefineVariable, BeFunctionKind,
  BeFunctionSignature, BeReference, BeUnknownDependency
}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralExpression

/** Finds the calls a program makes into code that neither the program nor a configured dependency defines,
  * and derives the [[BeUnknownDependency]] that would let the program compile.
  *
  * Parsers bind such a call to a placeholder function named after its written path (`System.out2.println`):
  * a plain function without an intrinsic. A program definition of the same name is the user's own function.
  * An unknown attribute read (`Other.value`) or write (`Other.value = 3`) stays an unsupported expression whose
  * source starts with its dotted path; it counts when the path's root is bound nowhere in the program.
  */
object UnknownDependencies {
  /** A call of the written path `path` (e.g. `Seq("System", "out2", "println")`) with `arity` arguments. */
  final case class UnknownCall(path: Seq[String], arity: Int)

  def calls(expression: BeExpression): Seq[UnknownCall] = {
    val nodes = expression.subtree
    val defined = nodes.collect { case definition: BeNamedFunction if !definition.signature.isConstructor => definition.signature.universalName }.toSet
    nodes.collect {
      case call: BeFunctionCall if call.signature.intrinsic.isEmpty &&
        call.signature.kind.isInstanceOf[BeFunctionKind.Function] && !defined(call.signature.universalName) =>
        UnknownCall(call.signature.name.spelling().split('.').toSeq, call.arguments.size)
    }.distinct
  }

  /** A read of the attribute at the written path `path` (e.g. `Seq("Config", "screen", "title")`). */
  final case class UnknownAttribute(path: Seq[String])

  /** The dotted path `text` reads as a whole or writes by an assignment (`=`, not `==`), if it is one. */
  private def attributeSource(text: String): Option[String] = {
    val path = text.takeWhile(char => SourceNames.namePart(char) || char == '.')
    val rest = text.drop(path.length).dropWhile(_.isWhitespace)
    val segments = path.split('.').toSeq
    val assigned = text.length == path.length || (rest.startsWith("=") && !rest.startsWith("=="))
    Option.when(segments.size > 1 && !path.endsWith(".") && segments.forall(SourceNames.isName) && assigned)(path)
  }

  def attributes(expression: BeExpression): Seq[UnknownAttribute] = {
    val nodes = expression.subtree
    val bound = (nodes.collect {
      case definition: BeDefineVariable => definition.name
      case definition: BeDefineAttribute => definition.signature.name
      case assignment: BeAssignVariable => assignment.target.name
      case loop: BeFor => loop.variable.name
      case loop: BeForEach => loop.variable.name
      case definition: BeDefineClass => definition.name
    } ++ nodes.collect { case attempt: BeTry => attempt.handlers.flatMap(_.variable).map(_.name) }.flatten ++
      nodes.collect { case definition: BeNamedFunction => definition.signature.inputs.map(_.name) }.flatten)
      .map(_.universalInterpretation()).toSet ++ NeutralExpression.selfNames
    nodes.collect { case BeExpressionUnsupported(text, _, _, _) => text }.flatMap(attributeSource)
      .filterNot(path => bound(BeEntityName.fromCodeString(path.takeWhile(_ != '.')).universalInterpretation()))
      .map(path => UnknownAttribute(path.split('.').toSeq)).distinct
  }

  def of(expression: BeExpression): Option[BeUnknownDependency] = from(calls(expression), attributes(expression))

  def from(calls: Seq[UnknownCall], attributes: Seq[UnknownAttribute] = Nil): Option[BeUnknownDependency] =
    Option.when(calls.nonEmpty || attributes.nonEmpty) {
      val (free, qualified) = calls.partition(_.path.size == 1)
      // Each owner path (`System`, `System.out2`) becomes a class; its attributes lead to the next owner or hold a value.
      val owners = (qualified.map(_.path) ++ attributes.map(_.path)).flatMap(path => (1 until path.size).map(path.take)).distinct

      def owner(path: Seq[String]): BeDefineClass = {
        val reference = BeReference.OfClass(className(path))

        def member(name: String, dataType: BeDataType) = BeDefineAttribute(BeAttributeSignature(reference, BeEntityName.fromCodeString(name), dataType))

        val nested = owners.filter(other => other.size == path.size + 1 && other.startsWith(path))
        val values = attributes.map(_.path).filter(read => read.init == path && !nested.contains(read))
        val members = nested.map(other => member(other.last, BeDataType.ClassType(className(other)))) ++
          values.distinct.map(read => member(read.last, BeDataType.AnyType))
        val methods = qualified.filter(_.path.init == path).map { call =>
          val name = BeEntityName.fromCodeString(call.path.last)
          function(call, if path.size == 1 then BeFunctionKind.StaticMethod(reference, name) else BeFunctionKind.Method(reference, name))
        }
        BeDefineClass(reference.name, attributes = members.toList, methods = methods.toList)
      }

      BeUnknownDependency(owners.filter(_.size == 1).map(owner).toList, owners.filter(_.size > 1).map(owner).toList,
        free.map(call => function(call, BeFunctionKind.Function(BeEntityName.fromCodeString(call.path.head)))).toList)
    }

  private def className(path: Seq[String]): BeEntityName =
    BeEntityName.fromLiteral(if path.size == 1 then path.head else path.map(_.capitalize).mkString)

  /** With an empty body: one without is abstract, unless a library known by its intrinsics provides it. */
  private def function(call: UnknownCall, kind: BeFunctionKind): BeNamedFunction =
    BeFunctionSignature(kind, List.tabulate(call.arity)(index => BeDefineVariable(BeEntityName.fromLiteral(s"arg$index"), BeDataType.AnyType)),
      Some(BeDefineVariable(BeEntityName.fromLiteral("result"), BeDataType.AnyType))).defined()
}
