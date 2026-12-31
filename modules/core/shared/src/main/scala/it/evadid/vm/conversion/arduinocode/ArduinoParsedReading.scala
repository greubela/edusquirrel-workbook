package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{DefinitionOrder, FlowStatement}
import it.evadid.vm.conversion.project.TextBasedProgramModule
import it.evadid.vm.conversion.layer.{GenericAstElement, ParsedAstElement, ParsedReading, PipelineResult, Program, SourceProgram, SourceSpan,
  StatementRole, TextStyle}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}

/** What Arduino C answers about its sketches as written ([[ParsedReading]]). */
private[conversion] object ArduinoParsedReading extends ParsedReading[ArduinoSketch] {
  override def verbatim(module: TextBasedProgramModule): Option[SourceProgram[ArduinoSketch[Parsed]]] =
    ArduinoProgramParser.parseModuleStep((module.id, module.text)).toOption.map(tree => SourceProgram(Map(module.id -> module.text), Program(globalCode = Vector(tree))))

  override val textStyle: TextStyle = TextStyle.CFamily

  override def topLevel(root: ArduinoSketch[Parsed]): Vector[ParsedAstElement] = root.statements

  override def role(statement: ParsedAstElement): StatementRole = statement match {
    case _: ArduinoInclude[?] | _: ArduinoDirective[?] => StatementRole.Import
    case _: ArduinoComment[?] => StatementRole.Comment
    case _ => StatementRole.Other
  }

  override def blockStatements(node: ParsedAstElement): Option[Vector[ParsedAstElement]] = node match {
    case block: ArduinoBlock[?] => Some(block.statements)
    case _ => None
  }

  override def use(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])] = node match {
    case ArduinoCall(_, receiver, name, arguments, callee) =>
      receiver.fold(Some(Seq.empty[String]))(path).map(path => (path :+ name, callee, arguments))
    case ArduinoAssignment(_, target, value) => path(target).map(path => (path, target.span, Seq(value)))
    case member: ArduinoMember[?] => path(member).map(path => (path, member.span, Nil))
    case _ => None
  }

  private def path(expression: ArduinoExpression[?]): Option[Seq[String]] = expression match {
    case ArduinoName(_, name) => Some(Seq(name))
    case ArduinoMember(_, receiver, name, _) => path(receiver).map(_ :+ name)
    case _ => None
  }

  /** A sketch's structs stay in its module code: C declares a struct before its use, so it is not an owner of its own. */
  override def classes(read: SourceProgram[ArduinoSketch[Parsed]]): Vector[(String, SourceSpan)] = Vector.empty

  /** C declares before use; the order as written is the sketch's own. */
  override val ordersDefinitions: Boolean = false

  override def definitionStatements(read: SourceProgram[ArduinoSketch[Parsed]]): Option[Vector[DefinitionOrder.Statement[SourceSpan]]] = None

  /** A sketch starts at its last parameterless `setup()`, which joining its sketches calls
    * ([[ArduinoToNeutral.joined]]), not its code.
    */
  override def starts(read: SourceProgram[ArduinoSketch[Parsed]], normalized: => PipelineResult[SourceProgram[ArduinoSketch[Normalized]]])
  : PipelineResult[Vector[(ParsedAstElement, Boolean)]] = PipelineResult.Succeeded(read.program.globalCode.flatMap(_.statements).collect {
    case function: ArduinoFunctionDef[?] if function.name == ArduinoToNeutral.setupName && function.parameters.isEmpty => function -> false
  }.lastOption.toVector)

  override def signatureStart(function: ParsedAstElement, text: String): Option[Int] = None

  override def prepared(typed: String): String = typed.trim

  override def withoutLibraryClasses(text: String, read: SourceProgram[ArduinoSketch[Parsed]]): Option[(String, Set[BeDependency])] = None

  /** Not checked for sketches. */
  override def redeclaredLocals(read: SourceProgram[ArduinoSketch[Parsed]]): Vector[(String, SourceSpan)] = Vector.empty

  /** Sketches are not read as flowcharts. */
  override def controlFlow(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]] = None
}
