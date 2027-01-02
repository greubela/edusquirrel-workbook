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

  /** The names `nodes` mention in the parts kept as text ([[PythonKeptText]]) that are not `hidden` there; `text` is their
    * module's source.
    */
  def mentioned[P](text: String, nodes: Seq[Node[P]], hidden: Set[String]): Set[String] =
    withHidden(nodes, hidden).flatMap((node, hidden) => PythonKeptText.names(text, node).filterNot(hidden)).toSet

  /** `nodes` and every node in them, each with the names bound around it, those of `hidden` included. */
  private def withHidden[P](nodes: Seq[Node[P]], hidden: Set[String]): Seq[(Node[P], Set[String])] = nodes.flatMap(node => (node -> hidden) +: (node match {
    case function: PythonFunctionDef[P] => withHidden(function.parameters, hidden) ++ withHidden(Seq(function.body), hidden ++ local(function))
    case owner: PythonClassDef[P] =>
      // A method does not see the names of its class.
      val (methods, others) = owner.members.partition(_.isInstanceOf[PythonFunctionDef[?]])
      withHidden(owner.bases ++ methods, hidden) ++ withHidden(others, hidden ++ inScope(owner.members))
    case other => withHidden(children(other), hidden ++ local(other))
  }))

  /** The names `nodes` may use before they bind them, those they mention in the parts kept as text included; `text` is
    * their module's source. What a function uses counts where it is defined, and a name that only some of the ways
    * through a statement bind is not bound after it.
    */
  def usedFirst[P](text: String, nodes: Seq[Node[P]]): Set[String] = nodes.foldLeft(Names())(_.after(text, _)).used

  /** The names `used` before they were `bound`, as far as the nodes run so far tell; the names written as `targets` are no
    * use.
    */
  private final case class Names(used: Set[String] = Set.empty, bound: Set[String] = Set.empty, targets: Set[PythonName[?]] = Set.empty) {
    private def using(names: Iterable[String]): Names = copy(used = used ++ (names.toSet -- bound))

    private def binding(names: Iterable[String]): Names = copy(bound = bound ++ names)

    def after[P](text: String, node: Node[P]): Names = node match {
      case name: PythonName[?] => if targets(name) then this else using(Seq(name.name))
      case _: PythonFunctionDef[?] | _: PythonClassDef[?] | _: PythonLambda[?] | _: PythonComprehension[?] =>
        using(free(Seq(node), Set.empty).map(_._1.name) ++ mentioned(text, Seq(node), Set.empty)).binding(defined(node))
      case branch: PythonMatchCase[P @unchecked] =>
        (branch.guard.toSeq :+ branch.body).foldLeft(inTargets(text, node, Seq(branch.pattern)).binding(defined(node)))(_.after(text, _))
      // What stands behind `and` or `or`, and the values of a conditional, may not run.
      case PythonBinary(_, left, PythonBinaryOperator.And | PythonBinaryOperator.Or, right) => after(text, left).perhaps(text, Seq(right))
      case value: PythonConditional[P @unchecked] => after(text, value.condition).perhaps(text, Seq(value.whenTrue, value.whenFalse))
      case _ =>
        val (ways, before) = children(node).partition {
          case _: PythonBlock[?] | _: PythonExceptHandler[?] | _: PythonMatchCase[?] => true
          case _ => false
        }
        val start = inTargets(text, node, before).using(PythonKeptText.names(text, node))
        val inside = start.binding(node match {
          // A variable with a type only has no value yet.
          case PythonAssignment(_, _, _, None) => Nil
          case _ => defined(node) ++ names(node).map(_._1)
        })

        node match {
          case value: PythonTry[P] =>
            val whole = value.elseBlock.foldLeft(inside.through(text, value.body))(_.through(text, _))
            val done = inside.oneOf(whole +: value.handlers.map(inside.after(text, _)))
            // The last block runs also where one before it stopped.
            value.finallyBlock.map(inside.through(text, _)).fold(done)(last => done.using(last.used).binding(last.bound))
          case _: PythonWith[?] | _: PythonExceptHandler[?] => ways.foldLeft(inside)(_.through(text, _))
          case PythonIf(_, _, _, Some(_)) => inside.oneOf(ways.map(inside.through(text, _)))
          case PythonMatch(_, _, cases) if cases.exists(branch => branch.guard.isEmpty && branch.pattern.isInstanceOf[PythonName[?]]) =>
            inside.oneOf(ways.map(inside.through(text, _)))
          // Without a value the loop binds nothing.
          case _: PythonFor[?] => inside.perhaps(text, ways).copy(bound = start.bound)
          case _ => inside.perhaps(text, ways)
        }
    }

    /** After `way`, a block or a node with one. */
    private def through[P](text: String, way: Node[P]): Names = way match {
      case block: PythonBlock[P] => block.statements.foldLeft(this)(_.after(text, _))
      case other => after(text, other)
    }

    /** After exactly one of `ends`, each the end of a way from here. */
    private def oneOf(ends: Seq[Names]): Names =
      copy(used = used ++ ends.flatMap(_.used), bound = ends.map(_.bound).reduceOption(_ intersect _).getOrElse(bound))

    /** After one of `ways` or none. */
    private def perhaps[P](text: String, ways: Seq[Node[P]]): Names = oneOf(this +: ways.map(through(text, _)))

    /** After `parts` of `node`, whose names may be its targets. */
    private def inTargets[P](text: String, node: Node[P], parts: Seq[Node[P]]): Names =
      parts.foldLeft(copy(targets = targets ++ written(node)))(_.after(text, _)).copy(targets = targets)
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
