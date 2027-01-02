package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.Phase.Adjusted

/** What [[PythonToNeutral]] looks up about the names of an Adjusted Python program: which names it reads and assigns, and in
  * which statements.
  */
private[pythoncode] object PythonProgramFacts {
  /** Names the program reads outside the `for` loops that count with them (`names`), the variables of its module code
    * (`moduleAssigned`, [[PythonBindings.variables]]) and the classes it defines.
    */
  final case class ProgramNames(names: Set[String], moduleAssigned: Set[String] = Set.empty, classes: Set[String] = Set.empty, insideFunction: Boolean = false)

  private def children(node: PythonAstElement[Adjusted]): Seq[PythonAstElement[Adjusted]] = node.children.collect { case child: PythonAstElement[Adjusted] @unchecked => child }

  /** The counter of `for counter in …`. */
  def counterName(loop: PythonFor[Adjusted]): Option[String] = loop.target match {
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

  /** The assignments `self.field = …` of a method body, including in nested blocks. */
  def selfAssignments(values: Seq[PythonStatement[Adjusted]]): Seq[PythonAssignment[Adjusted]] = PythonBindings.scope(values).collect {
    case assignment@PythonAssignment(_, PythonAttribute(_, PythonName(_, "self"), _), _, _) => assignment
  }
}
