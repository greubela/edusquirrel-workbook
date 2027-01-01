package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.layer.SourceIdentity
import it.evadid.vm.conversion.layer.BehaviorDifference
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.modules.SystemFunctionality
import it.evadid.vm.types.BeDataType

/** Where a program writes an object as text: output, conversion to text and joining with a text of a value whose type
  * names a class, alone or in a collection. Java and Python write it differently; programs write it as Python does.
  */
private[conversion] object JavaObjectText {
  private val difference: BehaviorDifference = BehaviorDifference("java-object-as-text", silent = false)

  private def writes(value: BeExpression): Boolean = value match {
    case call: BeFunctionCall =>
      val types = call.arguments.map(_.staticInformationExpression.staticType)
      types.exists(_.classes.nonEmpty) && (SystemFunctionality.isOutput(call.signature) ||
        call.signature.intrinsic.contains(BeIntrinsic.ToText) || call.signature.universalName == "+" && types.contains(BeDataType.String))
    case _ => false
  }

  /** The reports for a program read from Java, each at its statement of `origins`. */
  def read(origins: Map[SourceIdentity[BeExpression], CodeLocation]): Vector[Diagnostic] = {
    def own(value: BeExpression): Boolean =
      writes(value) || value.children.exists(child => !origins.contains(SourceIdentity(child)) && own(child))

    origins.toVector.collect { case (statement, at) if own(statement.value) => at }.distinct.sortBy(_.span.start)
      .map(at => BehaviorDifference.diagnostic(difference, Some(at)))
  }

  /** The report for `program` written as Java, which knows no place. */
  def written(program: BeExpression): Option[Diagnostic] =
    Option.when(program.subtree.exists(writes))(BehaviorDifference.diagnostic(difference, None))
}
