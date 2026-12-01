package it.evadid.vm.pipeline.pythoncode

/** What [[PythonToNeutral]] looks up about the names of a Python program: which names it reads and assigns, and in
  * which statements.
  */
private[pythoncode] object PythonProgramFacts {
  /** Names the program reads outside the `for` loops that count with them (`names`), the names its module code assigns
    * (`moduleAssigned`) and the classes it defines.
    */
  final case class ProgramNames(names: Set[String], moduleAssigned: Set[String] = Set.empty, classes: Set[String] = Set.empty)

  private def children(node: PythonAstElement): Seq[PythonAstElement] = node.children.collect { case child: PythonAstElement => child }

  /** Functions the program defines anywhere, which shadow built-ins such as `pow`. */
  def definedFunctions(module: PythonAstElement): Set[String] = module.subtree.collect { case function: PythonFunctionDef => function.name }.toSet

  /** The counter of `for counter in …`. */
  def counterName(loop: PythonFor): Option[String] = loop.target match {
    case PythonName(_, name) => Some(name)
    case _ => None
  }

  /** The name a target assigns, also through one subscript: `items` of `items[0]`. */
  private def assignedName(target: PythonExpression): Option[String] = target match {
    case PythonName(_, name) => Some(name)
    case PythonSubscript(_, PythonName(_, name), _) => Some(name)
    case _ => None
  }

  /** Names a node reads, its parameters and the names it imports, except loop counters read only by their loops: a
    * counter outside this set is read at most inside its own loops, so a loop whose body does not read it can be a
    * fixed repetition even though Python keeps the counter after it.
    */
  def usedNames(node: PythonAstElement): Set[String] = node match {
    case loop: PythonFor => children(loop).filterNot(_ eq loop.target).flatMap(usedNames).toSet -- counterName(loop)
    case PythonName(_, name) => Set(name)
    case parameter: PythonParameter => parameter.default.toSet.flatMap(usedNames) + parameter.name
    case PythonImportFrom(_, _, names, _) => names.map(_.takeWhile(_ != '.')).toSet
    case other => children(other).flatMap(usedNames).toSet
  }

  /** Names assigned or declared by statements, including in nested blocks but not in nested definitions. */
  def assignedNames(values: Seq[PythonStatement]): Set[String] = values.flatMap {
    case PythonAssignment(_, PythonName(_, name), _, _) => Set(name)
    case PythonAugmentedAssignment(_, PythonName(_, name), _, _) => Set(name)
    case loop: PythonFor => counterName(loop).toSet ++ assignedNames(loop.body.statements)
    case PythonIf(_, _, thenBlock, elseBlock) => assignedNames(thenBlock.statements) ++ elseBlock.toSeq.flatMap(block => assignedNames(block.statements))
    case PythonWhile(_, _, body, _) => assignedNames(body.statements)
    case _ => Set.empty
  }.toSet

  /** Names declared `global` in statements, including in nested blocks but not in nested definitions. */
  def declaredGlobals(values: Seq[PythonStatement]): Set[String] = values.flatMap {
    case PythonGlobal(_, names) => names
    case loop: PythonFor => declaredGlobals(loop.body.statements)
    case PythonIf(_, _, thenBlock, elseBlock) => declaredGlobals(thenBlock.statements) ++ elseBlock.toSeq.flatMap(block => declaredGlobals(block.statements))
    case PythonWhile(_, _, body, _) => declaredGlobals(body.statements)
    case _ => Nil
  }.toSet

  /** Whether `name` is assigned anywhere in `node`: by assignments, loops or parameters. */
  def assigns(node: PythonAstElement, name: String): Boolean = node match {
    case PythonAssignment(_, target, _, _) if assignedName(target).contains(name) => true
    case PythonAugmentedAssignment(_, target, _, _) if assignedName(target).contains(name) => true
    case loop: PythonFor if counterName(loop).contains(name) => true
    case parameter: PythonParameter if parameter.name == name => true
    case other => children(other).exists(assigns(_, name))
  }

  /** The assignments `self.field = …` of a method body, including in nested blocks. */
  def selfAssignments(values: Seq[PythonStatement]): Seq[PythonAssignment] = values.flatMap {
    case assignment @ PythonAssignment(_, PythonAttribute(_, PythonName(_, "self"), _), _, _) => Seq(assignment)
    case PythonIf(_, _, thenBlock, elseBlock) => selfAssignments(thenBlock.statements) ++ elseBlock.toSeq.flatMap(block => selfAssignments(block.statements))
    case PythonWhile(_, _, body, _) => selfAssignments(body.statements)
    case loop: PythonFor => selfAssignments(loop.body.statements)
    case _ => Nil
  }
}
