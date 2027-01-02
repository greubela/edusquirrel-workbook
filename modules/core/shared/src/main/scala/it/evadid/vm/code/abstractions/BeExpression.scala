package it.evadid.vm.code.abstractions

import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineClass, BeDefineVariable, BeDependency, BeFunctionWithBody, BeFunctionWithoutBody, BeNamedFunction, BeUnknownDependency, LibraryFile}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.tree.*
import it.evadid.vm.code.usage.*
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
import it.evadid.vm.types.BeScope.GlobalScope
import upickle.default.*
import scala.reflect.ClassTag
import it.evadid.core.datastructures.language.AppLanguage
import scala.deriving.Mirror
import it.evadid.vm.modules.BeModule
import it.evadid.core.util.io.serializer.DefaultSerializer

object BeExpression {

  val pass: BeSequence = BeSequence.optionalBody(List())

  /** `expression` with every node `replace` matches replaced (that node's children are not visited), others rebuilt
    * from their rewritten children.
    */
  def rewritten(expression: BeExpression)(replace: PartialFunction[BeExpression, BeExpression]): BeExpression =
    replace.applyOrElse(expression, (other: BeExpression) => withChildren(other)(rewritten(_)(replace)))

  /** `expression` with each of its direct children as `child` gives it. */
  def withChildren(expression: BeExpression)(child: BeExpression => BeExpression): BeExpression = {
    val children = expression.structureInfo.getChildren(false, GlobalScope()).collect {
      case BeExpressionReference(info, current) => info.myRoleInParent -> child(current)
    }.toMap
    if children.isEmpty then expression else expression.structureInfo.withReplacedChildren(children)
  }

  private[vm] given functionWithBody: ReadWriter[BeFunctionWithBody] = macroRW

  private[vm] given functionWithoutBody: ReadWriter[BeFunctionWithoutBody] = macroRW

  private[vm] given namedFunction: ReadWriter[BeNamedFunction] = macroRW

  private given functionCall: ReadWriter[BeFunctionCall] = macroRW

  private[vm] given ReadWriter[BeDefineClass] = macroRW

  private[vm] given ReadWriter[BeDefineAttribute] = macroRW

  private[vm] given ReadWriter[BeDefineVariable] = macroRW

  // Hand-written: maps are written in one order, for the answer's fingerprint (DefaultSerializer.canonicalMap): a call's
  // arguments by parameter, a library's files by language.
  private given callArguments: ReadWriter[Map[BeDefineVariable, BeExpression]] =
    DefaultSerializer.canonicalMap(readwriter[BeDefineVariable], rw)

  private given libraryFiles: ReadWriter[Map[AppLanguage.ProgrammingLanguage, Seq[LibraryFile]]] =
    DefaultSerializer.canonicalMap(readwriter[AppLanguage.ProgrammingLanguage], readwriter[Seq[LibraryFile]])


  // BeExpression is open, so its case-class codecs have no automatic sealed
  // parent tag. Explicitly tag them before merging the recursive expression codec.
  // Traits between are open too: upickle tags the cases of a sealed one itself.

  /** `label` is the persisted `$type` of this expression kind, independent of its class name. */
  private inline def taggedExpressionRW[T <: BeExpression](label: String)(using tag: ClassTag[T], mirror: Mirror.Of[T]): ReadWriter[T] = {
    val reader = annotate(macroR[T], "$type", label, label)
    val writer = annotate(macroW[T].asInstanceOf[ObjectWriter[T]], "$type", label, label)
    ReadWriter.join(using reader, writer)
  }

  given rw: ReadWriter[BeExpression] = ReadWriter.merge(
    taggedExpressionRW[BeFor]("BeFor"),
    taggedExpressionRW[BeForEach]("BeForEach"),
    taggedExpressionRW[BeIfElse]("BeIfElse"),
    taggedExpressionRW[BeRepeatNr]("BeRepeatNr"),

    taggedExpressionRW[BeSequence]("BeSequence"),
    taggedExpressionRW[BeWhile]("BeWhile"),
    taggedExpressionRW[BeTry]("BeTry"),

    taggedExpressionRW[BeExpressionUnparsable]("BeExpressionUnparsable"),
    taggedExpressionRW[BeExpressionUnsupported]("BeExpressionUnsupported"),
    taggedExpressionRW[BeSingleLineComment]("BeSingleLineComment"),


    taggedExpressionRW[BeReturn]("BeReturn"),
    taggedExpressionRW[BeThrow]("BeThrow"),
    taggedExpressionRW[BeStartProgram]("BeStartProgram"),

    taggedExpressionRW[BeCurrentInstance]("BeCurrentInstance"),
    taggedExpressionRW[BeSuperInstance]("BeSuperInstance"),
    taggedExpressionRW[BeNewInstance]("BeNewInstance"),
    taggedExpressionRW[BeObjectCreation]("BeObjectCreation"),
    taggedExpressionRW[BeClassReference]("BeClassReference"),
    taggedExpressionRW[BeMemberAccess]("BeMemberAccess"),
    taggedExpressionRW[BeAssignMember]("BeAssignMember"),
    taggedExpressionRW[BeAssignVariable]("BeAssignVariable"),
    taggedExpressionRW[BeFunctionCall]("BeFunctionCall"),
    taggedExpressionRW[BeUseValue]("BeUseValue"),
    taggedExpressionRW[BeDefineVariable]("BeDefineVariable"),
    taggedExpressionRW[BeDefineAttribute]("BeDefineAttribute"),
    namedFunction,
    taggedExpressionRW[BeDefineClass]("BeDefineClass"),
    taggedExpressionRW[BeDependency]("BeDependency"),
    taggedExpressionRW[BeUnknownDependency]("BeUnknownDependency"),
  )


}


trait BeExpression {

  /** What is known about this expression without running it; nothing beyond the defaults unless a kind says more. */
  lazy val staticInformationExpression: BeExpressionStaticInformation = BeExpressionStaticInformation.empty

  lazy val structureInfo: BeExpressionStructureInfo[?]

  /** The direct child expressions, in source order (extension points left out). */
  def children: Vector[BeExpression] =
    structureInfo.getChildren(false, GlobalScope()).toVector.collect { case BeExpressionReference(_, child) => child }

  /** This expression and its descendants, depth first in source order. */
  def subtree: Vector[BeExpression] = this +: children.flatMap(_.subtree)

  /** The calls of `module`'s functions in this subtree, in source order. */
  def moduleCalls(module: BeModule[?]): Vector[BeFunctionCall] =
    subtree.collect { case call: BeFunctionCall if module.owns(call.signature) => call }

  def staticInformationSubtree: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    private lazy val allExprChildren: List[BeExpression] = subtree.toList

    override def staticType: BeDataType = staticInformationExpression.staticType

    override def staticValue: Option[BeDataValue] = staticInformationExpression.staticValue

    override def hasSideEffects: Boolean = staticInformationExpression.hasSideEffects || allExprChildren.exists(_.staticInformationExpression.hasSideEffects)


  }


}

