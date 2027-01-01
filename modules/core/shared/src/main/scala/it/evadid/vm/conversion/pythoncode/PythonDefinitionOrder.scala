package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.DefinitionOrder.{Kind, Statement}
import it.evadid.vm.conversion.layer.{GenericAstElement, Phase, SourceSpan}

/** A Python module's top-level statements as [[DefinitionOrder]] reads them, from its Parsed tree: each with its span,
  * which starts at the comments before it. Definitions are imports, `def`, `class` and assignments to a name whose value
  * calls nothing (a declaration without a value binds nothing); their definition-time names are those of bases,
  * decorators, default values, annotations and, in class bodies, of what runs there; a script statement's are all names
  * it uses or binds.
  */
private[conversion] object PythonDefinitionOrder {
  private type Node = PythonStatement[Phase.Parsed]

  /** `None` when the module holds a line the grammar cannot read, which might bind any name. */
  def statements(module: PythonModule[Phase.Parsed]): Option[Vector[Statement[SourceSpan]]] =
    Option.when(!module.statements.exists(_.isInstanceOf[PythonUnparsable[?]])) {
      val (found, comments) = module.statements.foldLeft((Vector.empty[Statement[SourceSpan]], Option.empty[SourceSpan])) {
        // A comment on the line a statement ends on is that statement's; others belong to the statement after them.
        case ((done, None), comment: PythonComment[?]) if done.lastOption.exists(_.value.endLine == comment.span.startLine) =>
          (done.init :+ done.last.copy(value = joined(done.last.value, comment.span)), None)
        case ((done, comments), comment: PythonComment[?]) => (done, Some(comments.fold(comment.span)(first => joined(first, comment.span))))
        case ((done, comments), statement) =>
          val span = comments.fold(statement.span)(joined(_, statement.span))
          (done :+ read(statement).copy(value = span), None)
      }
      comments.fold(found)(span => found :+ Statement(span, Kind.Script, Set.empty, Set.empty))
    }

  private def joined(first: SourceSpan, last: SourceSpan): SourceSpan = SourceSpan(first.start, last.end, first.startLine, last.endLine)

  private def read(statement: Node): Statement[SourceSpan] = {
    val span = statement.span
    statement match {
      case _: PythonImport[?] | _: PythonImportFrom[?] => Statement(span, Kind.Import, Set.empty, bound(statement))
      case function: PythonFunctionDef[Phase.Parsed] =>
        val time = signature(function)
        Statement(span, Kind.Definition, time.names, Set(function.name), time.calls, time.opaque)
      case owner: PythonClassDef[Phase.Parsed] =>
        val time = classTime(owner)
        Statement(span, Kind.Definition, time.names, Set(owner.name), time.calls, time.opaque)
      case PythonAssignment(_, PythonName(_, name), hint, value) if !value.exists(calls(_).nonEmpty) =>
        val time = Time(value.toSeq.flatMap(names).toSet) ++ hint.fold(Time())(hinted)
        Statement(span, Kind.Definition, time.names, value.fold(Set.empty)(_ => Set(name)), time.calls, time.opaque)
      case other =>
        val binds = bound(other)
        Statement(span, Kind.Script, names(other) ++ binds, binds)
    }
  }

  /** What a definition's definition-time code uses: names, the names it calls, and whether some of it is unreadable. */
  private final case class Time(names: Set[String] = Set.empty, calls: Set[String] = Set.empty, opaque: Boolean = false) {
    def ++(other: Time): Time = Time(names ++ other.names, calls ++ other.calls, opaque || other.opaque)
  }

  private def of(element: GenericAstElement): Time = Time(names(element), calls(element))

  private def names(element: GenericAstElement): Set[String] = element.subtree.collect { case PythonName(_, name) => name }.toSet

  /** The names a script statement or an import binds, also inside its blocks: what it assigns, loops over, defines or imports. */
  private def bound(statement: Node): Set[String] = statement.subtree.flatMap {
    case PythonAssignment(_, target, _, _) => targets(target)
    case PythonAugmentedAssignment(_, target, _, _) => targets(target)
    case PythonChainedAssignment(_, assigned, _) => assigned.flatMap(targets)
    case PythonNamedExpression(_, name, _) => Seq(name)
    case PythonFor(_, target, _, _, _, _) => targets(target)
    case PythonWithItem(_, _, target) => target.toSeq.flatMap(targets)
    case PythonImport(_, module, alias, others) => ((module, alias) +: others).map((name, as) => as.getOrElse(name.takeWhile(_ != '.')))
    case PythonImportFrom(_, _, names, _, _, aliases) => names.zipWithIndex.map((name, index) => aliases.lift(index).flatten.getOrElse(name))
    case other => other.asDefinition.map(_.identifierGiven)
  }.toSet

  /** The names assigning to `target` binds; an item or attribute binds none. */
  private def targets(target: GenericAstElement): Seq[String] = target match {
    case PythonName(_, name) => Seq(name)
    case _: PythonAttribute[?] | _: PythonSubscript[?] => Nil
    case other => other.children.flatMap(targets)
  }

  private def calls(element: GenericAstElement): Set[String] = element.subtree.collect { case call: PythonCall[?] => head(call.callee) }.flatten.toSet

  /** The name a callee starts with: `f` of `f`, `turtle` of `turtle.forward`, `make` of `make()`. */
  private def head(callee: PythonExpression[?]): Option[String] = callee match {
    case PythonName(_, name) => Some(name)
    case PythonAttribute(_, receiver, _) => head(receiver)
    case PythonCall(_, inner, _) => head(inner)
    case PythonSubscript(_, receiver, _) => head(receiver)
    case PythonParenthesized(_, inner) => head(inner)
    case _ => None
  }

  /** A decorator's text (without `@`): a dotted name is called; one with arguments is unreadable here. */
  private def decorated(decorators: Vector[String]): Time = decorators.map { text =>
    val name = text.trim.takeWhile(char => char.isUnicodeIdentifierPart).trim
    val dotted = text.trim.forall(char => char.isUnicodeIdentifierPart || char == '.')
    Time(Set(name).filter(_.nonEmpty), Set(name).filter(_.nonEmpty), opaque = name.isEmpty || !dotted)
  }.foldLeft(Time())(_ ++ _)

  private def hinted(hint: PythonTypeHint): Time = hint match {
    case builtin: PythonTypeHint.Builtin => Time(Set(builtin.spelling))
    case PythonTypeHint.ListOf(element) => hinted(element)
    case PythonTypeHint.ClassVar(element) => Time(Set("ClassVar")) ++ hinted(element)
    case PythonTypeHint.ArrayOf(element) => hinted(element)
    case PythonTypeHint.SetOf(element) => hinted(element)
    case PythonTypeHint.DictOf(key, value) => hinted(key) ++ hinted(value)
    case PythonTypeHint.Union(left, right) => hinted(left) ++ hinted(right)
    case PythonTypeHint.Named(name) => Time(Set(name.takeWhile(_ != '.')))
    case PythonTypeHint.Other(_) => Time(opaque = true)
  }

  /** A function's definition-time code: decorators, default values and annotations. */
  private def signature(function: PythonFunctionDef[Phase.Parsed]): Time =
    function.parameters.map(parameter => parameter.default.fold(Time())(of) ++ parameter.typeHint.fold(Time())(hinted))
      .foldLeft(decorated(function.decorators) ++ function.returnType.fold(Time())(hinted))(_ ++ _)

  /** A class's definition-time code: bases, decorators and its body, of which methods count by their signatures. */
  private def classTime(owner: PythonClassDef[Phase.Parsed]): Time =
    owner.members.map {
      case function: PythonFunctionDef[Phase.Parsed] => signature(function)
      case nested: PythonClassDef[Phase.Parsed] => classTime(nested)
      case PythonAssignment(_, target, hint, value) =>
        val attribute = target match {
          case _: PythonName[?] => Time()
          case other => of(other)
        }
        attribute ++ value.fold(Time())(of) ++ hint.fold(Time())(hinted)
      case _: PythonComment[?] | _: PythonPass[?] => Time()
      case other => of(other)
    }.foldLeft(owner.bases.map(of).foldLeft(decorated(owner.decorators))(_ ++ _))(_ ++ _)
}
