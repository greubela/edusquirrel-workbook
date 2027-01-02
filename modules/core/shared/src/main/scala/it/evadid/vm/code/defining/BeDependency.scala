package it.evadid.vm.code.defining

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.*
import scala.util.hashing.MurmurHash3

/** A library: its files in each language, which say what it offers there, and the definitions programs bind to. */
final case class BeDependency(
    structureName: BeEntityName,
    files: Map[ProgrammingLanguage, Seq[LibraryFile]],
    override val definedClasses: List[BeDefineClass] = Nil,
    override val definedFunctions: List[BeDefineFunction] = Nil,
    override val definedVariables: List[BeDefineVariable] = Nil
) extends BeDefineStructure {
  /** The case class hash, computed once: every program state holds its libraries, so hashing a state (in sets, maps
    * and caches of answers) hashes their definitions.
    */
  override lazy val hashCode: Int = MurmurHash3.caseClassHash(this)

  def filesIn(language: ProgrammingLanguage): Seq[LibraryFile] = files.getOrElse(language, Nil)

  /** The files a program in `language` takes along when it uses the library ([[LibraryFile.Origin.Delivered]]). */
  def delivered(language: ProgrammingLanguage): Seq[LibraryFile] = filesIn(language).filter(_.origin == LibraryFile.Origin.Delivered)

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeDependency](this) {
    override def withReplacedChildren(children: Map[BeChildRole, BeExpression]): BeDependency = {
      val updated = allDefinedStructures.zipWithIndex.map((value, index) =>
        children.get(BeChildRole.ExpressionInSequence(index)).collect { case definition: BeDefineStructure => definition }.getOrElse(value))
      copy(definedClasses = updated.collect { case value: BeDefineClass => value },
        definedFunctions = updated.collect { case value: BeDefineFunction => value },
        definedVariables = updated.collect { case value: BeDefineVariable => value })
    }

    override def getChildrenAndExtension(scope: BeScope): Seq[BeExpressionNode] =
      allDefinedStructures.zipWithIndex.map((value, index) => BeExpressionReference(BeChildInfo(BeChildRole.ExpressionInSequence(index), scope), value))
  }
}
