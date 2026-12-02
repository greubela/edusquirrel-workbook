package it.evadid.vm.conversion.layer

import it.evadid.vm.parsing.source.{SourceLines, SourceSpan}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineLocation, PipelineMessage}
import it.evadid.vm.conversion.layer.{GenericAstElement, Program, RawModuleId, RawProgram, StructureDefinition}

/** Module 1: a program read from its text: one tree per module of `raw`. Positions refer to `raw`, so edits change the
  * text and the program is read again (unchanged modules come from the parser's cache).
  */
final case class ParsedProgram[+T <: ParsedAstElement](raw: RawProgram, program: Program[T]) {
  def text(module: RawModuleId, element: ParsedAstElement): String = element.span.text(raw.text(module))

  def location(module: RawModuleId, element: ParsedAstElement): PipelineLocation = ParsedProgram.location(module, element.span)

  /** Every unreadable or unsupported element with its module. */
  lazy val unreadable: Vector[(RawModuleId, ParsedAstElement)] = program.modules.flatMap((module, tree) => tree.subtree.collect {
    case element: UnparsableAstElement => module -> element
    case element: UnsupportedAstElement => module -> element
  })

  /** Warnings that point to each unreadable or unsupported element. */
  def unreadableWarnings: Vector[PipelineDiagnostic] = unreadable.map {
    case (module, element: UnparsableAstElement) => PipelineDiagnostic(PipelineMessage(s"Unreadable code: ${element.reason}",
      s"Nicht lesbarer Code: ${element.reason}"), Some(location(module, element)))
    case (module, element) =>
      val reason = element match { case unsupported: UnsupportedAstElement => unsupported.reason; case _ => "" }
      PipelineDiagnostic(PipelineMessage(s"Not supported: $reason", s"Nicht unterstützt: $reason"), Some(location(module, element)))
  }

  /** The definition `definition` inside the definitions `parentHierarchy` (outermost first), e.g. the function `main`
    * in the class `Main`.
    */
  def findDefinition(parentHierarchy: Seq[StructureDefinition], definition: StructureDefinition): Option[(RawModuleId, ParsedAstElement)] = {
    def inside(elements: Seq[GenericAstElement], path: Seq[StructureDefinition]): Option[GenericAstElement] = path match {
      case Seq() => None
      case Seq(last) => elements.find(_.asDefinition.contains(last))
      case first +: rest => elements.find(_.asDefinition.contains(first)).flatMap(parent => inside(parent.definitions, rest))
    }
    program.modules.iterator.flatMap((module, tree) => inside(tree.definitions, parentHierarchy :+ definition).collect {
      case parsed: ParsedAstElement => module -> parsed
    }).nextOption()
  }

  /** The program's text with the definition replaced by `newCode` (the whole new definition), or a diagnostic when
    * there is no such definition.
    */
  def updateDefinition(parentHierarchy: Seq[StructureDefinition], definition: StructureDefinition, newCode: String): Either[PipelineDiagnostic, RawProgram] =
    replaceDefinition(parentHierarchy, definition)((text, span) => text.substring(0, span.start) + newCode + text.substring(span.end))

  /** The program's text without the definition; a line it leaves empty is removed with it. */
  def removeDefinition(parentHierarchy: Seq[StructureDefinition], definition: StructureDefinition): Either[PipelineDiagnostic, RawProgram] =
    replaceDefinition(parentHierarchy, definition) { (text, span) =>
      val lineStart = text.lastIndexWhere(character => character == '\n' || character == '\r', span.start - 1) + 1
      val lineEnd = text.indexWhere(character => character == '\n' || character == '\r', span.end) match { case -1 => text.length; case end => end }
      val alone = text.substring(lineStart, span.start).isBlank && text.substring(span.end, lineEnd).isBlank
      if !alone then text.substring(0, span.start) + text.substring(span.end)
      else {
        val afterBreak = if text.startsWith("\r\n", lineEnd) then lineEnd + 2 else (lineEnd + 1).min(text.length)
        text.substring(0, lineStart) + text.substring(afterBreak)
      }
    }

  private def replaceDefinition(parentHierarchy: Seq[StructureDefinition], definition: StructureDefinition)
      (edit: (String, SourceSpan) => String): Either[PipelineDiagnostic, RawProgram] =
    findDefinition(parentHierarchy, definition).toRight(PipelineDiagnostic(PipelineMessage(
      s"There is no ${definition.typeToDefine} ${definition.identifierGiven} to change.",
      s"Es gibt kein ${definition.typeToDefine} ${definition.identifierGiven}, das geändert werden könnte."))).map { (module, element) =>
      raw.withModule(module, edit(raw.text(module), element.span))
    }
}

object ParsedProgram {
  /** The module id of a module of a program read by parts. */
  def moduleId(module: RawModuleId): ModuleId = ModuleId(s"${module.part}/${module.index}")

  def location(module: RawModuleId, span: SourceSpan): PipelineLocation = PipelineLocation(Some(moduleId(module)), span)

  /** The span `[start, end)` of `text`. */
  def span(text: String, start: Int, end: Int): SourceSpan = SourceLines(text).span(start, end)
}
