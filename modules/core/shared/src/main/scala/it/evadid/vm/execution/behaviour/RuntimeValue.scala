package it.evadid.vm.execution.behaviour

import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.naming.ErrorKind

/** The values programs compute with in the shared runtime: numbers (booleans are 1 and 0), text and collections (lists,
  * sets and dictionaries) and errors. A collection value refers to a [[StoredCollection]] of the run, so variables and parameters
  * that hold the same collection see its changes.
  */
enum RuntimeValue {
  case Num(value: Double)
  case Text(value: String)
  case Ref(index: Int)
  case Error(kind: ErrorKind, message: String)
  case Nothing

  /** This value to compute with: text that spells a number counts as that number, as in Snap. */
  def number: Double = this match {
    case Num(number) => number
    case Text(text) => text.trim.toDoubleOption.getOrElse(ProgramError.raise(ErrorKind.InvalidNumber, s"The text \"$text\" is not a number."))
    case Ref(_) => ProgramError.raise(ErrorKind.General, "A list, set or dictionary is not a number.")
    case Error(_, _) => ProgramError.raise(ErrorKind.General, "An error is not a number.")
    case Nothing => ProgramError.raise(ErrorKind.General, "None is not a number.")
  }

  def text: String = this match {
    case Text(text) => text
    case Num(number) => NumberText(number)
    case Ref(_) => "collection"
    case Error(_, message) => message
    case Nothing => "None"
  }

  /** This value as a collection shows it among its items: text quoted, another one as `shown`. */
  def asItem(shown: RuntimeValue => String): String = this match {
    case Text(text) => "'" + text + "'"
    case other => shown(other)
  }

  /** Whether a condition holds for this value, as Python decides it. */
  def truthy: Boolean = this match {
    case Num(number) => number != 0
    case Text(text) => text.nonEmpty
    case Ref(_) | Error(_, _) => true
    case Nothing => false
  }
}

object RuntimeValue {
  def truth(condition: Boolean): RuntimeValue = Num(if condition then 1.0 else 0.0)

  /** The most items (and entries) all collections of one run may hold together, and letters a repeated text. */
  val maxItems: Int = 1_000_000
}

/** A collection's content. Sets and dictionaries keep insertion order; their items and keys are numbers or text. */
enum StoredCollection {
  case ListItems(items: Vector[RuntimeValue])
  case SetItems(items: Vector[RuntimeValue])
  case DictEntries(entries: Vector[(RuntimeValue, RuntimeValue)])

  /** What a loop over the collection visits and a new collection of it holds: its items, a dictionary's keys. */
  def visited: Vector[RuntimeValue] = this match {
    case ListItems(items) => items
    case SetItems(items) => items
    case DictEntries(entries) => entries.map(_._1)
  }

  /** Item `position` of what a loop [[visited]]. */
  def at(position: Int): RuntimeValue = this match {
    case ListItems(items) => items(position)
    case SetItems(items) => items(position)
    case DictEntries(entries) => entries(position)._1
  }

  def size: Int = this match {
    case ListItems(items) => items.size
    case SetItems(items) => items.size
    case DictEntries(entries) => entries.size
  }
}
