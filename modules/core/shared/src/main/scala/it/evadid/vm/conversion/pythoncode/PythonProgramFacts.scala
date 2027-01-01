package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.Phase.Adjusted

/** What [[PythonToNeutral]] looks up about the names of an Adjusted Python program: which names it reads and assigns, and in
  * which statements.
  */
private[pythoncode] object PythonProgramFacts {
  /** Names the program reads outside the `for` loops that count with them (`names`), the names its module code assigns
    * (`moduleAssigned`) and the classes it defines.
    */
  final case class ProgramNames(names: Set[String], moduleAssigned: Set[String] = Set.empty, classes: Set[String] = Set.empty, insideFunction: Boolean = false)

  private def children(node: PythonAstElement[Adjusted]): Seq[PythonAstElement[Adjusted]] = node.children.collect { case child: PythonAstElement[Adjusted] @unchecked => child }


  /** The counter of `for counter in …`. */
  def counterName(loop: PythonFor[Adjusted]): Option[String] = loop.target match {
    case PythonName(_, name) => Some(name)
    case _ => None
  }

  /** The name a target assigns, also through one subscript: `items` of `items[0]`. */

  /** The name an assignment rebinds; assigning one of its items (`liste[i] = …`) rebinds nothing. */
  private def assignedName(target: PythonExpression[Adjusted]): Option[String] = target match {
    case PythonName(_, name) => Some(name)
    case _ => None
  }

  /** Names a node reads, its parameters and the names it imports, except loop counters read only by their loops: a
    * counter outside this set is read at most inside its own loops, so a loop whose body does not read it can be a
    * fixed repetition even though Python keeps the counter after it.
    */
  def usedNames(node: PythonAstElement[Adjusted]): Set[String] = node match {
    case loop: PythonFor[Adjusted] => children(loop).filterNot(_ eq loop.target).flatMap(usedNames).toSet -- counterName(loop)
    case PythonName(_, name) => Set(name)
    case parameter: PythonParameter[Adjusted] => parameter.default.toSet.flatMap(usedNames) + parameter.name
    case PythonImportFrom(_, _, names, _, _, _) => names.map(_.takeWhile(_ != '.')).toSet
    case other => children(other).flatMap(usedNames).toSet
  }

  /** `values` and the statements of their nested blocks, but not of nested definitions. */
  private def nested(values: Seq[PythonStatement[Adjusted]]): Seq[PythonStatement[Adjusted]] =
    values.flatMap(value => value +: nested(blocks(value).flatMap(_.statements)))

  private def blocks(statement: PythonStatement[Adjusted]): Seq[PythonBlock[Adjusted]] = statement match {
    case PythonIf(_, _, thenBlock, elseBlock) => thenBlock +: elseBlock.toSeq
    case PythonWhile(_, _, body, elseBlock) => body +: elseBlock.toSeq
    case loop: PythonFor[Adjusted] => loop.body +: loop.elseBlock.toSeq
    case PythonTry(_, body, handlers, elseBlock, finallyBlock) => (body +: handlers.map(_.body)) ++ elseBlock ++ finallyBlock
    case _ => Nil
  }

  /** Names assigned or declared by statements, including in nested blocks but not in nested definitions; a handler's
    * variable, which ends with its handler, is none.
    */
  def assignedNames(values: Seq[PythonStatement[Adjusted]]): Set[String] = nested(values).flatMap {
    case PythonAssignment(_, target, _, _) => assignedName(target)
    case loop: PythonFor[Adjusted] => counterName(loop)
    case _ => Nil
  }.toSet

  /** Names declared `global` in statements, including in nested blocks but not in nested definitions. */
  def declaredGlobals(values: Seq[PythonStatement[Adjusted]]): Set[String] = nested(values).flatMap {
    case PythonGlobal(_, names) => names
    case _ => Nil
  }.toSet

  /** Whether `name` is assigned anywhere in `node`: by assignments, loops or parameters. */
  def assigns(node: PythonAstElement[Adjusted], name: String): Boolean = node match {
    case PythonAssignment(_, target, _, _) if assignedName(target).contains(name) => true
    case loop: PythonFor[Adjusted] if counterName(loop).contains(name) => true
    case parameter: PythonParameter[Adjusted] if parameter.name == name => true
    case other => children(other).exists(assigns(_, name))
  }

  /** The assignments `self.field = …` of a method body, including in nested blocks. */
  def selfAssignments(values: Seq[PythonStatement[Adjusted]]): Seq[PythonAssignment[Adjusted]] = nested(values).collect {
    case assignment@PythonAssignment(_, PythonAttribute(_, PythonName(_, "self"), _), _, _) => assignment
  }
}
