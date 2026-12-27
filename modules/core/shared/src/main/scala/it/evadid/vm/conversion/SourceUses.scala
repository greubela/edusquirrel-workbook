package it.evadid.vm.conversion

import it.evadid.vm.conversion.javacode.*
import it.evadid.vm.conversion.layer.{GenericAstElement, SourceSpan}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.arduinocode.{ArduinoAssignment, ArduinoCall, ArduinoExpression, ArduinoMember, ArduinoName}
import it.evadid.vm.conversion.pythoncode.{PythonAssignment, PythonAstElement, PythonAttribute, PythonCall, PythonExpression, PythonName}

/** Where a text uses dotted paths ([[ProgrammingStateConverter.uses]]), read from its Parsed tree: a call's callee, an
  * assignment's target or an attribute read. A use is found as a whole: its receivers (`System.out2` in
  * `System.out2.println`) are not searched, its arguments and value are.
  */
private[conversion] object SourceUses {
  /** The uses of `paths` in `parsed`, parents before children, each with its path and span. */
  def of(parsed: ParsedProgram, paths: Set[Seq[String]]): Vector[(Seq[String], SourceSpan)] = parsed match {
    case ParsedProgram.Java(read) => read.program.classDefinitions.toVector.flatMap(java(paths))
    case ParsedProgram.Python(read) => read.program.globalCode.toVector.flatMap(python(paths))
    case ParsedProgram.Arduino(read) => read.program.globalCode.toVector.flatMap(arduino(paths))
  }

  private def arduino(paths: Set[Seq[String]])(node: GenericAstElement): Vector[(Seq[String], SourceSpan)] = arduinoUse(node) match {
    case Some((path, span, rest)) if paths(path) => (path -> span) +: rest.toVector.flatMap(arduino(paths))
    case _ => node.children.toVector.flatMap(arduino(paths))
  }

  private def arduinoUse(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = node match {
    case ArduinoCall(_, receiver, name, arguments, callee) =>
      receiver.fold(Some(Seq.empty[String]))(arduinoPath).map(path => (path :+ name, callee, arguments))
    case ArduinoAssignment(_, target, value) => arduinoPath(target).map(path => (path, target.span, Seq(value)))
    case member: ArduinoMember[?] => arduinoPath(member).map(path => (path, member.span, Nil))
    case _ => None
  }

  private def arduinoPath(expression: ArduinoExpression[?]): Option[Seq[String]] = expression match {
    case ArduinoName(_, name) => Some(Seq(name))
    case ArduinoMember(_, receiver, name, _) => arduinoPath(receiver).map(_ :+ name)
    case _ => None
  }

  private def java(paths: Set[Seq[String]])(node: GenericAstElement): Vector[(Seq[String], SourceSpan)] = javaUse(node) match {
    case Some((path, span, rest)) if paths(path) => (path -> span) +: rest.toVector.flatMap(java(paths))
    case _ => node.children.toVector.flatMap(java(paths))
  }

  /** The used path of a call (its callee), an assignment (its target) or an attribute read, with the rest to search. */
  private def javaUse(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = node match {
    case JavaMethodCall(_, receiver, name, arguments, callee, _) => receiver.fold(Some(Seq.empty[String]))(javaPath).map(path => (path :+ name, callee, arguments))
    case JavaAssignment(_, target, value) => javaPath(target).map(path => (path, target.span, Seq(value)))
    case access: JavaFieldAccess[?] => javaPath(access).map(path => (path, access.span, Nil))
    case _ => None
  }

  private def javaPath(expression: JavaExpression[?]): Option[Seq[String]] = expression match {
    case JavaName(_, name) => Some(Seq(name))
    case JavaThis(_) => Some(Seq("this"))
    case JavaFieldAccess(_, receiver, name) => javaPath(receiver).map(_ :+ name)
    case _ => None
  }

  private def python(paths: Set[Seq[String]])(node: PythonAstElement[Parsed]): Vector[(Seq[String], SourceSpan)] = {
    def children(node: PythonAstElement[Parsed]) = node.children.collect { case child: PythonAstElement[Parsed] @unchecked => child }

    def path(node: PythonAstElement[Parsed]): Option[Seq[String]] = node match {
      case PythonName(_, name) => Some(Seq(name))
      case PythonAttribute(_, receiver, name) => path(receiver).map(_ :+ name)
      case _ => None
    }

    val use: Option[(PythonExpression[Parsed], Seq[PythonAstElement[Parsed]])] = node match {
      case PythonCall(_, callee, arguments) => Some((callee, arguments))
      case PythonAssignment(_, target, _, value) => Some((target, value.toSeq))
      case access: PythonAttribute[Parsed] => Some((access, Seq.empty))
      case _ => None
    }
    val found = for {
      (callee, rest) <- use
      names <- path(callee) if paths(names)
    } yield (names -> callee.span) +: rest.toVector.flatMap(python(paths))
    found.getOrElse(children(node).toVector.flatMap(python(paths)))
  }
}
