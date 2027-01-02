package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Scala's locals and where they are in scope: a variable of a block after its declaration until the block's end, a loop's or
  * handler's within it, a function's parameters in the function, a class's in the class.
  */
private[conversion] object ScalaLocals {
  /** A local declared at `span`, with its type where it has one. */
  final case class Local(name: String, span: SourceSpan, scalaType: Option[ScalaType])

  private type Scope = Vector[Local]

  /** A node with the locals in scope within it, and those it declares for its parts. */
  private final case class Note(node: ScalaAstElement[Parsed], scope: Scope, declared: Scope)

  private def parameters(values: Seq[ScalaParameter[Parsed]]): Scope = values.map(value => Local(value.name, value.nameSpan, Some(value.scalaType))).toVector

  private def parts(node: ScalaAstElement[Parsed]): Vector[ScalaAstElement[Parsed]] =
    node.children.toVector.collect { case child: ScalaAstElement[Parsed] @unchecked => child }

  private def notes(node: ScalaAstElement[Parsed], scope: Scope): Vector[Note] = {
    def within(declared: Scope, inner: Seq[ScalaAstElement[Parsed]]) = Note(node, scope, declared) +: inner.toVector.flatMap(notes(_, scope ++ declared))

    node match {
      case function: ScalaFunctionDef[Parsed] => within(parameters(function.parameters), function.body.toSeq)
      case owner: ScalaClassDef[Parsed] =>
        // A class's own variables are its attributes.
        val own = parameters(owner.parameters)
        Note(node, scope, own) +: (owner.parents ++ owner.members).flatMap {
          case variable: ScalaVariableDef[Parsed] => Note(variable, own, Vector.empty) +: variable.value.toVector.flatMap(notes(_, own))
          case member: ScalaAstElement[Parsed] => notes(member, own)
        }
      case loop: ScalaFor[Parsed] =>
        val (inner, found) = loop.generators.foldLeft((scope, Vector.empty[Note])) { case ((known, done), generator) =>
          val variable = Local(generator.variable, generator.nameSpan, None)
          (known :+ variable, done ++ notes(generator.collection, known) ++ generator.guards.flatMap(notes(_, known :+ variable)))
        }
        (Note(loop, scope, inner.drop(scope.size)) +: found) ++ notes(loop.body, inner)
      case clause: ScalaCatch[Parsed] => within(clause.variable.map(Local(_, clause.span, clause.scalaType)).toVector, Seq(clause.body))
      case block: ScalaBlock[Parsed] => Note(block, scope, Vector.empty) +: block.statements.foldLeft((scope, Vector.empty[Note])) { case ((known, done), statement) =>
        statement match {
          case variable: ScalaVariableDef[Parsed] =>
            val local = Local(variable.name, variable.nameSpan, variable.scalaType)
            (known :+ local, (done :+ Note(variable, known, Vector(local))) ++ variable.value.toVector.flatMap(notes(_, known)))
          case other => (known, done ++ notes(other, known))
        }
      }._2
      case other => within(Vector.empty, parts(other))
    }
  }

  /** The module's own variables are no locals. */
  private def notes(unit: ScalaUnit[Parsed]): Vector[Note] = unit.statements.flatMap(notes(_, Vector.empty))

  /** The locals in scope at `offset`, innermost last. */
  def inScope(unit: ScalaUnit[Parsed], offset: Int): Vector[Local] = notes(unit).filter(note => note.node.span.start < offset && offset <= note.node.span.end).lastOption
    .toVector.flatMap(note => note.scope ++ (if note.node.isInstanceOf[ScalaVariableDef[?]] then Vector.empty else note.declared)).reverse.distinctBy(_.name).reverse

  /** The locals declared while one of their name is in scope, which the shared tree's functions, as Python's, have once:
    * with the span of the name, in source order.
    */
  def redeclared(unit: ScalaUnit[Parsed]): Vector[(String, SourceSpan)] = {
    def isLocal(note: Note) = note.node match {
      case _: ScalaVariableDef[?] | _: ScalaFor[?] | _: ScalaCatch[?] => true
      case _ => false
    }

    notes(unit).filter(isLocal).flatMap(note => note.declared.filter(local => note.scope.exists(_.name == local.name)).map(local => local.name -> local.span))
  }
}
