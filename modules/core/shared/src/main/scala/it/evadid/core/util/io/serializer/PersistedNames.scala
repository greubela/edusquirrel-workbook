package it.evadid.core.util.io.serializer

import it.evadid.core.util.error.SerializedException
import scala.quoted.{Expr, Quotes, Type, quotes}
import upickle.default.*

/** A value that saved data names by a fixed literal: a format, an element type, a grader type or an enum case. */
trait Persisted {
  /** The literal saved data names this value by, independent of the class or object name, so renaming code keeps saved
    * data readable; changing it changes the saved schema.
    */
  def persistedName: String
}

/** The values of one kind that saved data names, looked up by their [[Persisted.persistedName]], which are distinct. */
final class PersistedNames[T <: Persisted](val all: Seq[T]) {
  private val byName: Map[String, T] = all.map(value => value.persistedName -> value).toMap
  require(byName.size == all.size, s"Persisted names must be distinct: ${all.map(_.persistedName).diff(byName.keys.toSeq)}")

  def names: Set[String] = byName.keySet

  def find(name: String): Option[T] = byName.get(name)

  /** The value saved data names `name`; reading data that names none fails. */
  def read(name: String): T = find(name).getOrElse(throw SerializedException(s"Unknown persisted name '$name' (known: ${names.mkString(", ")})"))

  /** Writes a value as its persisted name. */
  val readWriter: ReadWriter[T] = readwriter[String].bimap(_.persistedName, read)
}

object PersistedNames {
  /** The singletons (case objects) of the sealed type `T`, through intermediate sealed classes, so a new case needs no
    * list entry. A subtype that is neither a singleton nor sealed does not compile.
    */
  inline def ofSealed[T <: Persisted]: PersistedNames[T] = PersistedNames(singletons[T])

  private inline def singletons[T]: List[T] = ${ singletonsOf[T] }

  private def singletonsOf[T: Type](using Quotes): Expr[List[T]] = {
    import quotes.reflect.*
    def leaves(symbol: Symbol): List[Symbol] =
      if symbol.flags.is(Flags.Module) then List(if symbol.isTerm then symbol else symbol.companionModule)
      else if symbol.flags.is(Flags.Sealed) then symbol.children.flatMap(leaves)
      else report.errorAndAbort(s"${symbol.fullName} is neither a singleton nor sealed")

    Expr.ofList(leaves(TypeRepr.of[T].typeSymbol).map(symbol => Ref(symbol).asExprOf[T]))
  }
}
