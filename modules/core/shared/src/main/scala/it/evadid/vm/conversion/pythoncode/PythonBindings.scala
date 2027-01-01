package it.evadid.vm.conversion.pythoncode

/** The names Python code binds, in any phase: what hides a built-in's or a library's name. */
private[pythoncode] object PythonBindings {
  private type Node[P] = PythonAstElement[P]

  private def children[P](node: Node[P]): Seq[Node[P]] = node.children.collect { case child: PythonAstElement[P] @unchecked => child }

  /** The names an assignment to `target` binds: those of a tuple or list; an item or attribute binds none. */
  private def targets[P](target: PythonExpression[P]): Seq[String] = target match {
    case PythonName(_, name) => Seq(name)
    case _: PythonAttribute[?] | _: PythonSubscript[?] => Nil
    case other => children(other).collect { case part: PythonExpression[P] @unchecked => part }.flatMap(targets)
  }

  /** The names `node` itself binds in the scope it stands in. */
  private def own[P](node: Node[P]): Seq[String] = node match {
    case function: PythonFunctionDef[P] => Seq(function.name)
    case owner: PythonClassDef[P] => Seq(owner.name)
    case assignment: PythonAssignment[P] => targets(assignment.target)
    case assignment: PythonChainedAssignment[?] => assignment.targets.flatMap(targets(_))
    case loop: PythonFor[P] => targets(loop.target)
    case item: PythonWithItem[?] => item.target.toSeq.flatMap(targets(_))
    case handler: PythonExceptHandler[?] => handler.name.toSeq
    case branch: PythonMatchCase[?] => branch.alias.toSeq
    case value: PythonNamedExpression[?] => Seq(value.name)
    case alias: PythonTypeAlias[?] => Seq(alias.name)
    case PythonImport(_, module, alias, others) => ((module -> alias) +: others).map((name, as) => as.getOrElse(name.takeWhile(_ != '.')))
    case statement: PythonImportFrom[P] => statement.written.map(_._1)
    case _ => Nil
  }

  /** The names `nodes` bind in the scope they stand in, not those bound in the functions, classes, lambdas and
    * comprehensions among them, which have a scope of their own.
    */
  def inScope[P](nodes: Seq[Node[P]]): Set[String] = nodes.flatMap(node => own(node) ++ (node match {
    case _: PythonFunctionDef[?] | _: PythonClassDef[?] | _: PythonLambda[?] | _: PythonComprehension[?] => Nil
    case other => inScope(children(other))
  })).toSet

  /** The names the clauses of a comprehension bind. */
  def inClauses[P](comprehension: PythonComprehension[P]): Set[String] = comprehension.clauses.flatMap(clause => targets(clause.target)).toSet

  /** The names functions within `nodes` declare `global`, which their assignments bind in the module. */
  def global[P](nodes: Seq[Node[P]]): Set[String] = nodes.flatMap {
    case PythonGlobal(_, names) => names
    case other => global(children(other)).toSeq
  }.toSet

  /** Every name bound anywhere in `node`, whatever its scope. */
  def anywhere[P](node: Node[P]): Set[String] = (own(node) ++ (node match {
    case parameter: PythonParameter[P] => Seq(parameter.name)
    case comprehension: PythonComprehension[P] => inClauses(comprehension).toSeq
    case _ => Nil
  }) ++ children(node).flatMap(anywhere)).toSet
}
