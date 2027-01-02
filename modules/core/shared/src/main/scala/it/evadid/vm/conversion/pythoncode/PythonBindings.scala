package it.evadid.vm.conversion.pythoncode

/** The names Python code binds, in any phase: what hides a built-in's or a library's name. */
private[conversion] object PythonBindings {
  private type Node[P] = PythonAstElement[P]

  private def children[P](node: Node[P]): Seq[Node[P]] = node.children.collect { case child: PythonAstElement[P] @unchecked => child }

  /** The names an assignment to `target` binds, or a `case` with that pattern: those of a tuple or list, in a pattern
    * also those of a class's values; an item or attribute binds none.
    */
  private def targets[P](target: PythonExpression[P]): Seq[PythonName[P]] = target match {
    case name: PythonName[P] => Seq(name)
    case _: PythonAttribute[?] | _: PythonSubscript[?] => Nil
    case PythonCall(_, _, values) => values.flatMap(targets)
    case other => children(other).collect { case part: PythonExpression[P] @unchecked => part }.flatMap(targets)
  }

  /** The names `node` writes as the targets it gives a value, in the scope it stands in. */
  private def written[P](node: Node[P]): Seq[PythonName[?]] = node match {
    case assignment: PythonAssignment[P] => targets(assignment.target)
    case assignment: PythonChainedAssignment[?] => assignment.targets.flatMap(targets(_))
    case loop: PythonFor[P] => targets(loop.target)
    case item: PythonWithItem[?] => item.target.toSeq.flatMap(targets(_))
    case branch: PythonMatchCase[?] => targets(branch.pattern).filter(_.name != "_")
    case _ => Nil
  }

  /** The variables `node` itself sets in the scope it stands in. */
  private def assigned[P](node: Node[P]): Seq[String] = written(node).map(_.name) ++ (node match {
    case assignment: PythonAugmentedAssignment => targets(assignment.target).map(_.name)
    case branch: PythonMatchCase[?] => branch.alias.toSeq
    case value: PythonNamedExpression[?] => Seq(value.name)
    case _ => Nil
  })

  /** The names `node` itself defines in the scope it stands in, those it imports ([[imported]]) apart. */
  private def defined[P](node: Node[P]): Seq[String] = node match {
    case function: PythonFunctionDef[P] => Seq(function.name)
    case owner: PythonClassDef[P] => Seq(owner.name)
    case handler: PythonExceptHandler[?] => handler.name.toSeq
    case alias: PythonTypeAlias[?] => Seq(alias.name)
    case other => assigned(other)
  }

  /** The names the import `node` gives the program, each with the module it comes from. */
  private def names[P](node: Node[P]): Seq[(String, String)] = node match {
    case PythonImport(_, module, alias, others) => ((module -> alias) +: others).map((name, as) => as.getOrElse(name.takeWhile(_ != '.')) -> name)
    case statement: PythonImportFrom[P] => statement.written.map((name, _) => name -> statement.module)
    case _ => Nil
  }

  /** The names the imports anywhere in `node` give the program, of the modules `from` holds for. */
  def imported[P](node: Node[P], from: String => Boolean = _ => true): Set[String] =
    (names(node).collect { case (name, module) if from(module) => name } ++ children(node).flatMap(imported(_, from))).toSet

  /** `nodes` and the nodes in them, in order, down to the functions, classes, lambdas and comprehensions among them, which
    * have a scope of their own.
    */
  def scope[P](nodes: Seq[Node[P]]): Seq[Node[P]] = nodes.flatMap(node => node +: (node match {
    case _: PythonFunctionDef[?] | _: PythonClassDef[?] | _: PythonLambda[?] | _: PythonComprehension[?] => Nil
    case other => scope(children(other))
  }))

  /** The names `nodes` bind in the scope they stand in ([[scope]]). */
  def inScope[P](nodes: Seq[Node[P]]): Set[String] = scope(nodes).flatMap(node => defined(node) ++ names(node).map(_._1)).toSet

  /** The variables `nodes` set in the scope they stand in; a handler's, which ends with its handler, is none. */
  def variables[P](nodes: Seq[Node[P]]): Set[String] = scope(nodes).flatMap(assigned).toSet

  /** The names the clauses of a comprehension bind. */
  def inClauses[P](comprehension: PythonComprehension[P]): Set[String] = comprehension.clauses.flatMap(clause => targets(clause.target).map(_.name)).toSet

  /** The names a function, lambda or comprehension binds for what is in it; none for another node. */
  def local[P](node: Node[P]): Set[String] = node match {
    case function: PythonFunctionDef[P] =>
      val body = function.body.statements
      function.parameters.map(_.name).toSet ++ (inScope(body) -- global(body))
    case lambda: PythonLambda[?] => lambda.parameters.map(_.name).toSet
    case comprehension: PythonComprehension[P] => inClauses(comprehension)
    case _ => Set.empty
  }

  /** The names used in `nodes` that are not `hidden` there by a name bound around them, each with the names hidden at its
    * place.
    */
  def free[P](nodes: Seq[Node[P]], hidden: Set[String]): Seq[(PythonName[P], Set[String])] =
    withHidden(nodes, hidden).collect { case (name: PythonName[P] @unchecked, hidden) if !hidden(name.name) => name -> hidden }

  /** `nodes` and every node in them, each with the names bound around it, those of `hidden` included. */
  def withHidden[P](nodes: Seq[Node[P]], hidden: Set[String]): Seq[(Node[P], Set[String])] = nodes.flatMap(node => (node -> hidden) +: (node match {
    case function: PythonFunctionDef[P] => withHidden(function.parameters, hidden) ++ withHidden(Seq(function.body), hidden ++ local(function))
    case owner: PythonClassDef[P] =>
      // A method does not see the names of its class.
      val (methods, others) = owner.members.partition(_.isInstanceOf[PythonFunctionDef[?]])
      withHidden(owner.bases ++ methods, hidden) ++ withHidden(others, hidden ++ inScope(owner.members))
    case other => withHidden(children(other), hidden ++ local(other))
  }))

  /** The names `nodes` use before they bind them, one node run after the other; what a function uses counts where it is
    * defined.
    */
  def usedFirst[P](nodes: Seq[Node[P]]): Set[String] = {
    val events = nodes.flatMap(uses)
    events.groupBy(_._1).collect { case (name, Seq((_, true), _*)) => name }.toSet
  }

  /** The names `node` uses (`true`) and binds in the scope it stands in, in the order they happen. */
  private def uses[P](node: Node[P]): Seq[(String, Boolean)] = {
    val bound = written(node).toSet
    val binds = defined(node).map(_ -> false)

    def used(nodes: Seq[Node[P]]): Seq[(String, Boolean)] = nodes.flatMap {
      case name: PythonName[?] if bound(name) => Nil
      case other if bound.nonEmpty && other.isInstanceOf[PythonExpression[?]] => free(Seq(other), Set.empty).collect { case (name, _) if !bound(name) => name.name -> true }
      case other => uses(other)
    }

    node match {
      case PythonName(_, name) => Seq(name -> true)
      case _: PythonFunctionDef[?] | _: PythonClassDef[?] | _: PythonLambda[?] | _: PythonComprehension[?] =>
        free(Seq(node), Set.empty).map((name, _) => name.name -> true) ++ binds
      case other if binds.nonEmpty =>
        val (blocks, before) = children(other).partition(_.isInstanceOf[PythonBlock[?]])
        used(before) ++ binds ++ used(blocks)
      case other => used(children(other))
    }
  }

  /** The names `nodes` declare `global` in the scope they stand in. */
  def global[P](nodes: Seq[Node[P]]): Set[String] = scope(nodes).collect { case PythonGlobal(_, names) => names }.flatten.toSet

  /** The names the functions anywhere in `nodes` declare `global`, which their assignments bind in the module. */
  def globalAnywhere[P](nodes: Seq[Node[P]]): Set[String] = nodes.flatMap {
    case PythonGlobal(_, names) => names
    case other => globalAnywhere(children(other)).toSeq
  }.toSet

  /** Every name defined anywhere in `node`, whatever its scope. */
  def anywhere[P](node: Node[P]): Set[String] = within(node)(_ => true)

  /** The names `statement` defines itself, with its parameters and in its expressions, not those of the statements in it. */
  def byItself[P](statement: PythonStatement[P]): Set[String] = within(statement) {
    case _: PythonStatement[?] | _: PythonBlock[?] => false
    case _ => true
  }

  private def within[P](node: Node[P])(reached: Node[P] => Boolean): Set[String] = (defined(node) ++ (node match {
    case parameter: PythonParameter[P] => Seq(parameter.name)
    case comprehension: PythonComprehension[P] => inClauses(comprehension).toSeq
    case _ => Nil
  }) ++ children(node).filter(reached).flatMap(within(_)(reached))).toSet
}
