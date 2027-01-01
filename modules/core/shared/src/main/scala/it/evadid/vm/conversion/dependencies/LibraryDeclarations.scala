package it.evadid.vm.conversion.dependencies

import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.conversion.binding.TypeEvidence
import it.evadid.vm.conversion.layer.ProgramDeclarations
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.conversion.pythoncode.PythonProgramParser
import it.evadid.vm.conversion.views.PythonDeclarationQueries
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** What a library's Python file declares: its functions, or those of its class `owner`, with the types of their parameters
  * and results. The file is read as written, without the steps that know the shared operations, as these take their
  * signatures from here ([[it.evadid.vm.conversion.intrinsics.SharedOperation]]).
  */
private[vm] final class LibraryDeclarations(text: String, owner: Option[String] = None) {
  private val declared: ProgramDeclarations =
    PythonDeclarationQueries(text, PythonProgramParser.parseModule(ModuleId.forKind(SourceKind.PythonModule), text))

  private val (functions, attributes) = owner.fold((declared.functions, declared.attributes))(name =>
    declared.classes.find(_.name == name).fold((Vector.empty, Vector.empty))(found => (found.functions, found.attributes)))

  /** The names of the functions and values the file offers. */
  val names: Set[String] = (functions.map(_.name) ++ attributes.map(_.name)).filterNot(_.startsWith("_")).toSet

  /** The names of the classes the file offers. */
  val classes: Vector[String] = declared.topLevelClasses.map(_.name).filterNot(_.startsWith("_"))

  /** The whole numbers the file names (`HIGH = 1`), in its order. */
  val constants: Vector[(String, Int)] = attributes.flatMap(constant => constant.initializer.flatMap(_.toIntOption).map(constant.name -> _))

  /** The signatures of the function `name` as an operation of `kind`, the one with the fewest parameters first: a call can
    * leave out parameters with a default from the last one on. A value (`pi`) is one without parameters. None if the file does
    * not declare it.
    */
  def signatures(name: String, kind: BeFunctionKind, intrinsic: BeIntrinsic): Seq[BeFunctionSignature] = functions.filter(_.name == name).flatMap { function =>
    val parameters = function.parameters.map(parameter => BeDefineVariable(BeEntityName.fromUniversalNameInParts(parameter.name), parameter.declaredType.fold(BeDataType.AnyType)(TypeEvidence.dataType)))
    (function.parameters.count(!_.hasDefault) to parameters.size).map(count =>
      BeFunctionSignature(kind, parameters.take(count).toList, Some(result(function.returnedType)), Some(intrinsic)))
  } ++ attributes.filter(_.name == name).map(value => BeFunctionSignature(kind, Nil, Some(result(value.declaredType)), Some(intrinsic)))

  private def result(declared: Option[NeutralType]): BeDefineVariable =
    BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), declared.fold(BeDataType.AnyType)(TypeEvidence.dataType))
}
