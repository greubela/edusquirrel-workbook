package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.naming.SourceNames
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{DefinitionOrder, FlowStatement}
import it.evadid.vm.conversion.project.TextBasedProgramModule
import it.evadid.vm.conversion.layer.{GenericAstElement, ParsedAstElement, ParsedReading, PipelineResult, Program, SourceProgram, SourceSpan,
  SourceText, StatementRole, TextStyle}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}

/** What Python answers about its modules as written ([[ParsedReading]]). */
private[conversion] object PythonParsedReading extends ParsedReading[PythonModule] {
  override def verbatim(module: TextBasedProgramModule): Option[SourceProgram[PythonModule[Parsed]]] =
    PythonProgramParser.parseModuleStep((module.id, module.text)).toOption.map(tree => SourceProgram(Map(module.id -> module.text), Program(globalCode = Vector(tree))))

  override val textStyle: TextStyle = TextStyle.Python

  override def topLevel(root: PythonModule[Parsed]): Vector[ParsedAstElement] = root.statements

  override def role(statement: ParsedAstElement): StatementRole = statement match {
    case _: PythonImport[?] | _: PythonImportFrom[?] => StatementRole.Import
    case _: PythonComment[?] => StatementRole.Comment
    case _ => StatementRole.Other
  }

  override def blockStatements(node: ParsedAstElement): Option[Vector[ParsedAstElement]] = node match {
    case block: PythonBlock[?] => Some(block.statements)
    case _ => None
  }

  override def use(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = {
    val used: Option[(PythonExpression[?], Seq[GenericAstElement])] = node match {
      case PythonCall(_, callee, arguments) => Some((callee, arguments))
      case PythonAssignment(_, target, _, value) => Some((target, value.toSeq))
      case access: PythonAttribute[?] => Some((access, Seq.empty))
      case _ => None
    }
    used.flatMap((callee, rest) => path(callee).map(names => (names, callee.span, rest)))
  }

  private def path(node: PythonExpression[?]): Option[Seq[String]] = node match {
    case PythonName(_, name) => Some(Seq(name))
    case PythonAttribute(_, receiver, name) => path(receiver).map(_ :+ name)
    case _ => None
  }

  override def importedNames(read: SourceProgram[PythonModule[Parsed]]): Map[String, Seq[String]] =
    read.program.globalCode.flatMap(_.statements).collect { case statement: PythonImportFrom[?] if statement.level == 0 =>
      statement.written.map((name, member) => name -> Seq(statement.module, member))
    }.flatten.toMap

  override def classes(read: SourceProgram[PythonModule[Parsed]]): Vector[(String, SourceSpan)] =
    read.program.globalCode.flatMap(_.statements).collect { case owner: PythonClassDef[?] => owner.name -> owner.span }

  override val ordersDefinitions: Boolean = true

  override def definitionStatements(read: SourceProgram[PythonModule[Parsed]]): Option[Vector[DefinitionOrder.Statement[SourceSpan]]] =
    read.program.globalCode.headOption.flatMap(PythonDefinitionOrder.statements)

  /** At most one, the function its module code starts: its last statement besides comments and imports (on the
    * Normalized layer, where a main guard is module code) calls a module function `main()` or the `main` of a module
    * class (`Main.main()`) without arguments. Else a parameterless module function `main` that no module code names is
    * one, not called by the program: students often leave out the call, and a run then calls it.
    */
  override def starts(read: SourceProgram[PythonModule[Parsed]], normalized: => PipelineResult[SourceProgram[PythonModule[Normalized]]])
  : PipelineResult[Vector[(ParsedAstElement, Boolean)]] = normalized.map(normalized => start(normalized.program).toVector)

  override def signatureStart(function: ParsedAstElement, text: String): Option[Int] = function match {
    case python: PythonFunctionDef[?] => Some(SourceText.indentationStart(text, python.signature.start))
    case _ => None
  }

  override def prepared(typed: String): String = PythonEmptyBodies.filled(typed).trim

  override def withoutLibraryClasses(text: String, read: SourceProgram[PythonModule[Parsed]]): Option[(String, Set[BeDependency])] =
    Some(PythonLibraryCode.withoutClasses(text))

  /** Python has no declarations of locals. */
  override def redeclaredLocals(read: SourceProgram[PythonModule[Parsed]]): Vector[(String, SourceSpan)] = Vector.empty

  override def controlFlow(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]] = PythonControlFlow(source, dependencies)

  /** The function Python's module code starts, if it starts one, else an uncalled parameterless module function `main`
    * (see [[starts]]); with whether the module code calls it.
    */
  private def start(program: Program[PythonModule[Normalized]]): Option[(PythonFunctionDef[Normalized], Boolean)] = {
    val statements = program.globalCode.flatMap(_.statements)

    def main(in: Seq[PythonStatement[Normalized]]) = in.collect { case function: PythonFunctionDef[Normalized] if function.name == SourceNames.entryFunction => function }.lastOption

    val started = statements.filter(role(_) == StatementRole.Other).lastOption.flatMap {
      case PythonExpressionStatement(_, PythonCall(_, PythonName(_, SourceNames.entryFunction), arguments)) if arguments.isEmpty => main(statements)
      case PythonExpressionStatement(_, PythonCall(_, PythonAttribute(_, PythonName(_, owner), SourceNames.entryFunction), arguments)) if arguments.isEmpty =>
        statements.collect { case definition: PythonClassDef[Normalized] if definition.name == owner => definition }.lastOption
          .flatMap(definition => main(definition.members))
      case _ => None
    }

    // Module code naming `main` (calling it elsewhere, passing it on) decides itself when it runs.
    def named = statements.exists {
      case _: PythonFunctionDef[?] | _: PythonClassDef[?] => false
      case statement => statement.subtree.exists {
        case PythonName(_, SourceNames.entryFunction) => true
        case _ => false
      }
    }

    started.map(_ -> true).orElse(main(statements).filter(function => function.parameters.isEmpty && !named).map(_ -> false))
  }
}
