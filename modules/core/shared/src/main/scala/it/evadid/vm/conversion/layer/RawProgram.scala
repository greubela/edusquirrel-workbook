package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.BeDependency

/** The part of a program a module belongs to. */
enum ProgramPart {
  /** A class definition (Java: one class per module, with its package and imports; Python: one class). */
  case ClassDefinition
  /** Code that runs at startup: Python's module code, Snap's project, Java's loose code. */
  case GlobalCode
  /** Code that never runs, such as a detached Snap script. */
  case UnusedCode
}

/** A module's place in its program: its part and its position among that part's modules. */
final case class RawModuleId(part: ProgramPart, index: Int)

final case class RawModule(id: RawModuleId, text: String)

/** Module 0: a program as text, in the order it is written: its classes, its startup code and its unused code, each
  * part a sequence of modules (many classes in Java, a single file in Python, a single project in Snap). This is
  * what states hold; every other form of a program is derived from it, and edits change its text
  * ([[it.evadid.vm.conversion.layer.ParsedProgram.updateDefinition]]).
  */
final case class RawProgram(
    associatedLanguage: ProgrammingLanguage,
    classDefinitions: Vector[String] = Vector.empty,
    globalCode: Vector[String] = Vector.empty,
    unusedCode: Vector[String] = Vector.empty,
    containsDependencies: Set[BeDependency] = Set.empty
) {
  def modules: Vector[RawModule] = Vector(ProgramPart.ClassDefinition -> classDefinitions, ProgramPart.GlobalCode -> globalCode,
    ProgramPart.UnusedCode -> unusedCode).flatMap((part, texts) => texts.zipWithIndex.map((text, index) => RawModule(RawModuleId(part, index), text)))

  def text(id: RawModuleId): String = part(id.part)(id.index)

  /** The module texts as files are written: classes, then startup code, then unused code. */
  def asRawModules: Vector[String] = modules.map(_.text)

  /** This program with the module `id` replaced by `text`. */
  def withModule(id: RawModuleId, text: String): RawProgram = id.part match {
    case ProgramPart.ClassDefinition => copy(classDefinitions = classDefinitions.updated(id.index, text))
    case ProgramPart.GlobalCode => copy(globalCode = globalCode.updated(id.index, text))
    case ProgramPart.UnusedCode => copy(unusedCode = unusedCode.updated(id.index, text))
  }

  private def part(value: ProgramPart): Vector[String] = value match {
    case ProgramPart.ClassDefinition => classDefinitions
    case ProgramPart.GlobalCode => globalCode
    case ProgramPart.UnusedCode => unusedCode
  }
}
