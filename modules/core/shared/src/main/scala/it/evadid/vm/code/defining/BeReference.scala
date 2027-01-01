package it.evadid.vm.code.defining

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.naming.BeEntityName
import upickle.default.ReadWriter
import upickle.implicits.key

/** Names a definition of the program or of a library without holding a copy of it: what a call, an attribute access or
  * an exercise means is found in the tree by its reference. Two references are equal when they name the same
  * definition, whatever language spells their names ([[BeEntityName.universalInterpretation]]).
  */
sealed trait BeReference derives ReadWriter {
  /** What decides whether two references are equal. */
  protected def identity: Product

  override def equals(other: Any): Boolean = other match {
    case reference: BeReference => reference.identity == identity
    case _ => false
  }

  override def hashCode(): Int = identity.hashCode()
}

object BeReference {
  @key("OfClass")
  final case class OfClass(name: BeEntityName) extends BeReference derives ReadWriter {
    override protected def identity: Product = ("class", name.universalInterpretation())
  }

  /** A function, or a class's method or constructor: its number of parameters tells overloads apart, its `intrinsic` a
    * library's function from a program's own of the same name.
    */
  @key("OfFunction")
  final case class OfFunction(owner: Option[OfClass], name: BeEntityName, parameterCount: Int, intrinsic: Option[BeIntrinsic] = None)
    extends BeReference derives ReadWriter {
    override protected def identity: Product = ("function", owner, name.universalInterpretation(), parameterCount, intrinsic)
  }

  @key("OfAttribute")
  final case class OfAttribute(owner: OfClass, name: BeEntityName) extends BeReference derives ReadWriter {
    override protected def identity: Product = ("attribute", owner, name.universalInterpretation())
  }

  def turtle(command: String): OfFunction = TurtleOperations.named(command).flatMap(TurtleOperations.libraryMethod).map(_.reference)
    .getOrElse(throw IllegalArgumentException(s"Unknown turtle command: $command"))
}
