package it.evadid.vm.analysis

import it.evadid.vm.parsing.python.clean.model.PyAST
import it.evadid.vm.parsing.python.clean.model.PyAST.*
import it.evadid.vm.parsing.source.PythonSource

object PythonSourceWarnings {
  def of(source: PythonSource, paths: Set[Seq[String]]): Seq[SourceWarning] = {
    val uses = source.syntax.toOption.toSeq.flatMap { syntax =>
      def children(node: PyAST) = node.getChildren().collect { case child: PyAST => child }
      def path(node: PyAST): Option[Seq[String]] = node match {
        case target: PyTarget => Some(target.locationString :+ target.identifier)
        case PyAttributeAccess(receiver, name) => path(receiver).map(_ :+ name)
        case _ => None
      }
      def visit(node: PyAST): Seq[SourceWarning] = {
        val use = node match {
          case PyFunctionCall(callee, arguments) => Some((callee, arguments))
          case PyCallExpression(callee, arguments) => Some((callee, arguments))
          case PySimpleAssignment(target, value) => Some((target, value.toSeq))
          case access: PyAttributeAccess => Some((access, Seq.empty[PyAST]))
          case _ => None
        }
        val unknown = for {
          (callee, rest) <- use
          names <- path(callee) if paths(names)
          span <- syntax.sourceMap.rangeOf(callee)
        } yield ParsedSourceWarnings.at(source.source, SourceWarning.Kind.UnknownDependency, names.mkString("."), span) +: rest.flatMap(visit)
        unknown.getOrElse(children(node).flatMap(visit))
      }
      visit(syntax.program)
    }
    val known = (uses ++ ParsedSourceWarnings.of(source.source, source.neutral)).distinct
    val parsed = source.parsed()
    known ++ ParsedSourceWarnings.bound(source.source, parsed.details.sourceOrigins, known) ++ privateUses(source, parsed.program.fullProgram)
  }

  /** Uses of the members [[PrivateMemberUses]] finds outside their class, placed at each access or call of their name
    * (Python's prefixed name) outside the owner's class.
    */
  private def privateUses(source: PythonSource, program: it.evadid.vm.code.abstractions.BeExpression): Seq[SourceWarning] = {
    val members = PrivateMemberUses.of(program)
    if members.isEmpty then Nil else source.syntax.toOption.toSeq.flatMap { syntax =>
      def universal(name: String) = it.evadid.vm.naming.BeEntityName.fromCodeString(
        it.evadid.vm.conversion.pythonexpression.PythonToExpression.memberVisibility(name).fold(name)(_._1)).universalInterpretation()
      def children(node: PyAST) = node.getChildren().collect { case child: PyAST => child }
      def visit(node: PyAST, inside: Set[String]): Seq[SourceWarning] = {
        val classes = node match {
          case owner: PyClassDef => inside + universal(owner.name)
          case _ => inside
        }
        val used = node match {
          case PyAttributeAccess(_, name) => Some(name)
          case target: PyTarget if target.locationString.nonEmpty => Some(target.identifier)
          case _ => None
        }
        val warning = for {
          name <- used
          (owner, member) <- members.find((owner, member) => member == universal(name) && !classes(owner))
          span <- syntax.sourceMap.rangeOf(node)
        } yield ParsedSourceWarnings.at(source.source, SourceWarning.Kind.PrivateAccess, s"$owner.$member", span)
        warning.toSeq ++ children(node).flatMap(visit(_, classes))
      }
      visit(syntax.program, Set.empty).distinct
    }
  }
}
