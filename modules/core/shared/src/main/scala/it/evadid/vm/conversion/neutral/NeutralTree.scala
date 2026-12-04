package it.evadid.vm.conversion.neutral

import it.evadid.vm.code.defining.BeVisibility

import it.evadid.vm.conversion.layer.GenericAstElement
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S

/** Structure of the neutral layer: its children, its nested statement bodies and the names it uses. */
private[conversion] object NeutralTree {
  def children(node: NeutralElement): Seq[GenericAstElement] = node match {
    case program: NeutralProgram => program.statements
    case definition: S.ClassDef => definition.fields.flatMap(field => field.initial.toSeq ++ field.assigned.map(_._1)) ++ definition.methods
    case definition: S.FunctionDef => definition.body
    case S.Declare(_, _, initial, _) => initial.toSeq
    case S.Assign(_, _, value, _) => Seq(value)
    case S.AssignMember(receiver, _, value, _) => Seq(receiver, value)
    case S.AssignIndex(receiver, index, value, _, _) => Seq(receiver, index, value)
    case S.DeleteIndex(receiver, index, _) => Seq(receiver, index)
    case S.If(condition, thenBody, elseBody, _) => (condition +: thenBody) ++ elseBody
    case S.While(condition, body, _) => condition +: body
    case S.Repeat(times, body, _) => times +: body
    case S.For(_, start, end, body, _, _, _) => Seq(start, end) ++ body
    case S.ForEach(_, collection, body, _) => collection +: body
    case S.Return(value, _) => value.toSeq
    case S.Evaluate(value, _) => Seq(value)
    case _: S.Global | _: S.Comment | S.Pass | _: S.Unsupported => Nil
    case E.Unary(_, operand) => Seq(operand)
    case E.Binary(_, left, right) => Seq(left, right)
    case E.Call(_, arguments) => arguments
    case E.MethodCall(receiver, _, arguments) => receiver +: arguments
    case E.Member(receiver, _) => Seq(receiver)
    case E.Construct(_, arguments) => arguments
    case E.ListOf(items, _) => items
    case E.ListFilled(length, value, _) => Seq(length, value)
    case E.Index(receiver, index, _, _) => Seq(receiver, index)
    case E.ListOperation(_, list, arguments) => list +: arguments
    case E.SetOf(items, _) => items
    case E.DictOf(entries, _) => entries.flatMap((key, value) => Seq(key, value))
    case E.CollectionOperation(_, collection, arguments) => collection +: arguments
    case _: E.Literal | E.NoneValue | _: E.Name | E.Self | _: E.Unsupported => Nil
  }

  /** `statement` with each nested statement body (of branches, loops and functions) replaced by `update` of it. */
  def withBodies(statement: NeutralStatement)(update: Seq[NeutralStatement] => Seq[NeutralStatement]): NeutralStatement = statement match {
    case branch: S.If => branch.copy(thenBody = update(branch.thenBody), elseBody = update(branch.elseBody))
    case loop: S.While => loop.copy(body = update(loop.body))
    case loop: S.Repeat => loop.copy(body = update(loop.body))
    case loop: S.For => loop.copy(body = update(loop.body))
    case loop: S.ForEach => loop.copy(body = update(loop.body))
    case definition: S.FunctionDef => definition.copy(body = update(definition.body))
    case definition: S.ClassDef => definition.copy(methods = definition.methods.map(method => method.copy(body = update(method.body))))
    case other => other
  }

  /** The variable names `node` reads, assigns or declares, nested functions included. */
  def names(node: NeutralElement): Set[String] = {
    val own: Set[String] = node match {
      case E.Name(name) => Set(name)
      case S.Declare(name, _, _, _) => Set(name)
      case S.Assign(name, _, _, _) => Set(name)
      case S.For(variable, _, _, _, _, _, _) => Set(variable)
      case S.ForEach(variable, _, _, _) => Set(variable)
      case S.Global(globals) => globals.toSet
      case definition: S.FunctionDef => definition.parameters.map(_.name).toSet
      case _ => Set.empty
    }
    own ++ node.children.collect { case child: NeutralElement => child }.flatMap(names)
  }

  /** How often `node` names the variable `name` (reads, assignments, declarations, loop counters, parameters). */
  def occurrences(node: NeutralElement, name: String): Int = {
    val own = node match {
      case E.Name(`name`) | S.Declare(`name`, _, _, _) | S.Assign(`name`, _, _, _) => 1
      case S.For(`name`, _, _, _, _, _, _) => 1
      case S.ForEach(`name`, _, _, _) => 1
      case S.Global(globals) => globals.count(_ == name)
      case definition: S.FunctionDef => definition.parameters.count(_.name == name)
      case _ => 0
    }
    own + node.children.collect { case child: NeutralElement => occurrences(child, name) }.sum
  }

  /** `program` with every expression rewritten bottom-up: an expression's parts are rewritten before `rewrite` sees it. */
  def rewriteExpressions(program: NeutralProgram)(rewrite: PartialFunction[NeutralExpression, NeutralExpression]): NeutralProgram = {
    def expression(value: NeutralExpression): NeutralExpression = {
      val rebuilt = value match {
        case E.Unary(operator, operand) => E.Unary(operator, expression(operand))
        case E.Binary(operator, left, right) => E.Binary(operator, expression(left), expression(right))
        case E.Call(path, arguments) => E.Call(path, arguments.map(expression))
        case E.MethodCall(receiver, name, arguments) => E.MethodCall(expression(receiver), name, arguments.map(expression))
        case E.Member(receiver, name) => E.Member(expression(receiver), name)
        case E.Construct(name, arguments) => E.Construct(name, arguments.map(expression))
        case E.ListOf(items, element) => E.ListOf(items.map(expression), element)
        case E.ListFilled(length, item, element) => E.ListFilled(expression(length), expression(item), element)
        case index: E.Index => index.copy(receiver = expression(index.receiver), index = expression(index.index))
        case E.ListOperation(operation, list, arguments) => E.ListOperation(operation, expression(list), arguments.map(expression))
        case E.SetOf(items, element) => E.SetOf(items.map(expression), element)
        case E.DictOf(entries, types) => E.DictOf(entries.map((key, value) => (expression(key), expression(value))), types)
        case E.CollectionOperation(operation, collection, arguments) => E.CollectionOperation(operation, expression(collection), arguments.map(expression))
        case other @ (_: E.Literal | E.NoneValue | _: E.Name | E.Self | _: E.Unsupported) => other
      }
      rewrite.applyOrElse(rebuilt, identity)
    }
    def statement(value: NeutralStatement): NeutralStatement = withBodies(value match {
      case definition: S.ClassDef => definition.copy(fields = definition.fields.map(field =>
        field.copy(initial = field.initial.map(expression), assigned = field.assigned.map((value, parameters) => (expression(value), parameters)))))
      case declaration: S.Declare => declaration.copy(initial = declaration.initial.map(expression))
      case assignment: S.Assign => assignment.copy(value = expression(assignment.value))
      case assignment: S.AssignMember => assignment.copy(receiver = expression(assignment.receiver), value = expression(assignment.value))
      case assignment: S.AssignIndex => assignment.copy(receiver = expression(assignment.receiver), index = expression(assignment.index),
        value = expression(assignment.value))
      case deletion: S.DeleteIndex => deletion.copy(receiver = expression(deletion.receiver), index = expression(deletion.index))
      case branch: S.If => branch.copy(condition = expression(branch.condition))
      case loop: S.While => loop.copy(condition = expression(loop.condition))
      case loop: S.Repeat => loop.copy(times = expression(loop.times))
      case loop: S.For => loop.copy(start = expression(loop.start), endInclusive = expression(loop.endInclusive))
      case loop: S.ForEach => loop.copy(collection = expression(loop.collection))
      case result: S.Return => result.copy(value = result.value.map(expression))
      case evaluation: S.Evaluate => evaluation.copy(expression = expression(evaluation.expression))
      case other => other
    })(_.map(statement))
    NeutralProgram(program.statements.map(statement))
  }

  /** `program` with every identifier (of variables, functions, classes and types) replaced by `rename` of it, and every
    * class member's name (fields, methods, `x.name`, `x.name(…)`, `Owner.name(…)`) by `member` of it, if given, else by
    * `rename`.
    */
  def renamed(program: NeutralProgram)(rename: String => String, member: Option[String => String] = None): NeutralProgram = {
    val memberName = member.getOrElse(rename)
    def typed(value: NeutralType): NeutralType = value match {
      case NeutralType.Named(name) => NeutralType.Named(rename(name))
      case NeutralType.Union(options) => NeutralType.Union(options.map(typed))
      case NeutralType.ListOf(element) => NeutralType.ListOf(typed(element))
      case NeutralType.SetOf(element) => NeutralType.SetOf(typed(element))
      case NeutralType.DictOf(key, value) => NeutralType.DictOf(typed(key), typed(value))
      case other => other
    }
    def parameter(value: NeutralParameter) = NeutralParameter(rename(value.name), value.typeHint.map(typed))
    def expression(value: NeutralExpression): NeutralExpression = value match {
      case E.Name(name) => E.Name(rename(name))
      case E.Unary(operator, operand) => E.Unary(operator, expression(operand))
      case E.Binary(operator, left, right) => E.Binary(operator, expression(left), expression(right))
      case E.Call(path, arguments) => E.Call(if path.size > 1 then path.init.map(rename) :+ memberName(path.last) else path.map(rename),
        arguments.map(expression))
      case E.MethodCall(receiver, name, arguments) => E.MethodCall(expression(receiver), memberName(name), arguments.map(expression))
      case E.Member(receiver, name) => E.Member(expression(receiver), memberName(name))
      case E.Construct(name, arguments) => E.Construct(rename(name), arguments.map(expression))
      case E.ListOf(items, element) => E.ListOf(items.map(expression), element.map(typed))
      case E.ListFilled(length, item, element) => E.ListFilled(expression(length), expression(item), element.map(typed))
      case index: E.Index => index.copy(receiver = expression(index.receiver), index = expression(index.index))
      case E.ListOperation(operation, list, arguments) => E.ListOperation(operation, expression(list), arguments.map(expression))
      case E.SetOf(items, element) => E.SetOf(items.map(expression), element.map(typed))
      case E.DictOf(entries, types) => E.DictOf(entries.map((key, value) => (expression(key), expression(value))),
        types.map((key, value) => (typed(key), typed(value))))
      case E.CollectionOperation(operation, collection, arguments) => E.CollectionOperation(operation, expression(collection), arguments.map(expression))
      case other @ (_: E.Literal | E.NoneValue | E.Self | _: E.Unsupported) => other
    }
    def function(definition: S.FunctionDef, isMember: Boolean = false): S.FunctionDef = definition.copy(
      name = if isMember then memberName(definition.name) else rename(definition.name),
      parameters = definition.parameters.map(parameter), returnType = definition.returnType.map(typed), body = definition.body.map(statement))
    def statement(value: NeutralStatement): NeutralStatement = value match {
      case definition: S.ClassDef => definition.copy(name = rename(definition.name), fields = definition.fields.map(field => field.copy(
        name = memberName(field.name), typeHint = field.typeHint.map(typed), initial = field.initial.map(expression),
        assigned = field.assigned.map((assigned, parameters) => (expression(assigned), parameters.map(parameter))))),
        methods = definition.methods.map(function(_, isMember = true)))
      case definition: S.FunctionDef => function(definition)
      case S.Global(names) => S.Global(names.map(rename))
      case declaration: S.Declare => declaration.copy(name = rename(declaration.name), typeHint = typed(declaration.typeHint),
        initial = declaration.initial.map(expression))
      case assignment: S.Assign => assignment.copy(name = rename(assignment.name), typeHint = assignment.typeHint.map(typed),
        value = expression(assignment.value))
      case assignment: S.AssignMember => assignment.copy(receiver = expression(assignment.receiver), member = memberName(assignment.member),
        value = expression(assignment.value))
      case assignment: S.AssignIndex => assignment.copy(receiver = expression(assignment.receiver), index = expression(assignment.index),
        value = expression(assignment.value))
      case deletion: S.DeleteIndex => deletion.copy(receiver = expression(deletion.receiver), index = expression(deletion.index))
      case branch: S.If => branch.copy(condition = expression(branch.condition), thenBody = branch.thenBody.map(statement),
        elseBody = branch.elseBody.map(statement))
      case loop: S.While => loop.copy(condition = expression(loop.condition), body = loop.body.map(statement))
      case loop: S.Repeat => loop.copy(times = expression(loop.times), body = loop.body.map(statement))
      case loop: S.For => loop.copy(variable = rename(loop.variable), start = expression(loop.start), endInclusive = expression(loop.endInclusive),
        body = loop.body.map(statement), typeHint = loop.typeHint.map(typed))
      case loop: S.ForEach => loop.copy(variable = rename(loop.variable), collection = expression(loop.collection), body = loop.body.map(statement))
      case result: S.Return => result.copy(value = result.value.map(expression))
      case evaluation: S.Evaluate => evaluation.copy(expression = expression(evaluation.expression))
      case other @ (_: S.Comment | S.Pass | _: S.Unsupported) => other
    }
    NeutralProgram(program.statements.map(statement))
  }

  /** `program` with the functions and methods `names` holds named as it gives, their calls too: the names a module
    * writes overloads under ([[it.evadid.vm.conversion.project.ModuleMeta.overloads]], Python's `draw_1` for `draw`).
    */
  def withFunctionNames(program: NeutralProgram)(names: Map[String, String]): NeutralProgram = {
    def named(name: String) = names.getOrElse(name, name)
    def statement(value: NeutralStatement): NeutralStatement = withBodies(value match {
      case definition: S.FunctionDef => definition.copy(name = named(definition.name))
      case definition: S.ClassDef => definition.copy(methods = definition.methods.map(method => method.copy(name = named(method.name))))
      case other => other
    })(_.map(statement))
    rewriteExpressions(NeutralProgram(program.statements.map(statement))) {
      case E.Call(path, arguments) if names.contains(path.last) => E.Call(path.init :+ names(path.last), arguments)
      case E.MethodCall(receiver, name, arguments) if names.contains(name) => E.MethodCall(receiver, names(name), arguments)
    }
  }

  /** `program` with the visibility `visibility` gives a class (by its name and no member) or a class's member (by class
    * and member name); others keep theirs. Languages that cannot show a visibility keep it in their state's meta
    * information.
    */
  def withVisibility(program: NeutralProgram)(visibility: PartialFunction[(String, Option[String]), BeVisibility]): NeutralProgram =
    NeutralProgram(program.statements.map {
      case definition: S.ClassDef => definition.copy(
        fields = definition.fields.map(field => visibility.lift(definition.name -> Some(field.name)).fold(field)(found => field.copy(visibility = found))),
        // A constructor goes by its class's name, as Java spells it (Python's `__init__`).
        methods = definition.methods.map(method => visibility.lift(definition.name ->
          Some(if method.kind == NeutralFunctionKind.Constructor then definition.name else method.name))
          .fold(method)(found => method.copy(visibility = found))),
        visibility = visibility.lift(definition.name -> None).getOrElse(definition.visibility))
      case other => other
    })
}
