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

  /** Names assigned or declared by statements, including in nested blocks but not in nested definitions. */
  def assignedNames(values: Seq[PythonStatement[Adjusted]]): Set[String] = values.flatMap {
    case PythonAssignment(_, PythonName(_, name), _, _) => Set(name)
    case loop: PythonFor[Adjusted] => counterName(loop).toSet ++ assignedNames(loop.body.statements)
    case PythonIf(_, _, thenBlock, elseBlock) => assignedNames(thenBlock.statements) ++ elseBlock.toSeq.flatMap(block => assignedNames(block.statements))
    case PythonWhile(_, _, body, _) => assignedNames(body.statements)
    case _ => Set.empty
  }.toSet

  /** Names declared `global` in statements, including in nested blocks but not in nested definitions. */
  def declaredGlobals(values: Seq[PythonStatement[Adjusted]]): Set[String] = values.flatMap {
    case PythonGlobal(_, names) => names
    case loop: PythonFor[Adjusted] => declaredGlobals(loop.body.statements)
    case PythonIf(_, _, thenBlock, elseBlock) => declaredGlobals(thenBlock.statements) ++ elseBlock.toSeq.flatMap(block => declaredGlobals(block.statements))
    case PythonWhile(_, _, body, _) => declaredGlobals(body.statements)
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
  def selfAssignments(values: Seq[PythonStatement[Adjusted]]): Seq[PythonAssignment[Adjusted]] = values.flatMap {
    case assignment @ PythonAssignment(_, PythonAttribute(_, PythonName(_, "self"), _), _, _) => Seq(assignment)
    case PythonIf(_, _, thenBlock, elseBlock) => selfAssignments(thenBlock.statements) ++ elseBlock.toSeq.flatMap(block => selfAssignments(block.statements))
    case PythonWhile(_, _, body, _) => selfAssignments(body.statements)
    case loop: PythonFor[Adjusted] => selfAssignments(loop.body.statements)
    case _ => Nil
  }
}
