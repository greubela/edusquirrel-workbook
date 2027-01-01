package it.evadid.vm.execution.behaviour

import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.types.BeDataType
import it.evadid.vm.naming.ErrorKind

/** What a shared operation does when the shared runtime ([[it.evadid.vm.execution.BeProgramInterpreter]]) calls it, independent of
  * every language. The runtime evaluates the operands first, innermost and left to right, and applies the result.
  */
enum Behaviour {
  /** Its value follows from its operands' values alone. */
  case Computed(result: Operands => RuntimeValue)

  /** Its value follows from its operands and the run's next random number in [0, 1) ([[RandomNumbers]]). */
  case Drawn(result: (Operands, Double) => RuntimeValue)

  /** `and` and `or`: the first operand whose truth is `decidedBy` decides, and the operands after it do not run. */
  case ShortCircuit(decidedBy: Boolean)

  /** It reads, changes or makes a list, set or dictionary of the run. */
  case OnCollections(result: CollectionOperands => CollectionResult)

  /** It acts on the world outside the program or asks it: console, drawing, board, robot. */
  case InWorld(step: WorldOperands => WorldStep)

  /** Its value is known only where the program itself runs: the shared runtime stops with the `reason`. */
  case NotSimulated(reason: String)
}

/** The evaluated operands of an operation with their static types; `shown` is a value as `print` and `str` show it. */
final case class Operands(values: List[RuntimeValue], types: List[BeDataType], shown: (RuntimeValue, BeDataType) => String) {
  /** The operands of a method of `receiver`, which comes first. */
  def on(receiver: RuntimeValue, dataType: BeDataType): Operands = copy(receiver +: values, dataType +: types)

  def numbers: List[Double] = values.map(_.number)

  def number(index: Int): Double = values(index).number

  def text(index: Int): String = values(index).text

  /** Operand `index` as a whole number `within` a range; `otherwise` says what is wrong with any other one, an error of `kind`. */
  def whole(index: Int, otherwise: String, kind: ErrorKind = ErrorKind.IndexOutOfRange)(within: Double => Boolean): Int = {
    val value = number(index)
    ProgramError.unless(value == math.rint(value) && within(value))(kind, otherwise)
    value.toInt
  }

  def texts: List[String] = values.map(_.text)

  /** Every operand as `print` shows it. */
  def allShown: List[String] = values.zip(types).map(shown(_, _))
}

object Operands {
  /** A position in a list or text of `size`: a negative one counts from the end, as in Python. */
  def fromEnd(position: Double, size: Int): Double = if position < 0 then position + size else position
}

/** What an operation on collections gets: the collection it is called on, its arguments and the run's collections. `room`
  * is how many more items the run may hold.
  */
final case class CollectionOperands(receiver: Option[RuntimeValue], arguments: Operands, content: Int => StoredCollection, room: () => Int) {

  import StoredCollection.*

  /** The collection the operation is called on. */
  def called: StoredCollection = receiver match {
    case Some(RuntimeValue.Ref(index)) => content(index)
    case _ => ProgramError.raise(ErrorKind.General, "Only a list, set or dictionary has items.")
  }

  def argument(index: Int): RuntimeValue = arguments.values(index)

  def items: Vector[RuntimeValue] = called match {
    case ListItems(items) => items
    case _ => ProgramError.raise(ErrorKind.General, "Only a list has positions.")
  }

  def members: Vector[RuntimeValue] = called match {
    case SetItems(items) => items
    case _ => ProgramError.raise(ErrorKind.General, "Only a set has members.")
  }

  def entries: Vector[(RuntimeValue, RuntimeValue)] = called match {
    case DictEntries(entries) => entries
    case _ => ProgramError.raise(ErrorKind.General, "Only a dictionary has keys.")
  }

  /** Argument `index` as the position of an item of the list. */
  def position(index: Int): Int = {
    val value = Operands.fromEnd(argument(index).number, items.size)
    if value != math.rint(value) || value < 0 || value >= items.size then
      ProgramError.raise(ErrorKind.IndexOutOfRange, s"The list has no item at position ${argument(index).text}; it holds ${items.size} items.")
    value.toInt
  }

  /** Argument `index` as a set's item or a dictionary's key. */
  def key(index: Int): RuntimeValue = CollectionOperands.key(argument(index))

  /** Argument `index` as a collection shows it. */
  def asItem(index: Int): String = argument(index).asItem(arguments.shown(_, BeDataType.AnyType))

  /** The items of the collection argument `index` is, as keys of a set. */
  def keysOf(index: Int): Vector[RuntimeValue] = collection(index).visited.map(CollectionOperands.key)

  /** The collection argument `index` is. */
  def collection(index: Int): StoredCollection = argument(index) match {
    case RuntimeValue.Ref(reference) => content(reference)
    case _ => ProgramError.raise(ErrorKind.General, "Only a list, set or dictionary has items.")
  }

  /** The value of the key `key` of the dictionary. */
  def value(key: RuntimeValue): Option[RuntimeValue] = entries.find(_._1 == key).map(_._2)
}

object CollectionOperands {
  /** `value` as a set's item or a dictionary's key: compared by value, like Python, which hashes them. */
  def key(value: RuntimeValue): RuntimeValue = value match {
    case _: RuntimeValue.Ref => ProgramError.raise(ErrorKind.General, "Only numbers and text can be set items or dictionary keys.")
    case other => other
  }

  /** `entries` with `value` at `key`: in its place, or as the last one. */
  def put(entries: Vector[(RuntimeValue, RuntimeValue)], key: RuntimeValue, value: RuntimeValue): Vector[(RuntimeValue, RuntimeValue)] =
    entries.indexWhere(_._1 == key) match {
      case -1 => entries :+ (key -> value)
      case index => entries.updated(index, key -> value)
    }
}

/** What an operation on collections does. The runtime stops the run when its collections would hold too many items. */
enum CollectionResult {
  case Answers(value: RuntimeValue)

  /** A new collection, which the operation answers. */
  case Creates(content: StoredCollection)

  /** A new list of new lists, which the operation answers. */
  case CreatesRows(rows: Vector[StoredCollection])

  /** More items than the run may hold, which the operation did not make. */
  case TooLarge

  /** The collection it is called on holds `content` from now on. */
  case Changes(content: StoredCollection, answers: RuntimeValue = RuntimeValue.Num(0.0))
}

/** What an operation on the world gets: its evaluated `operands`, and the world as the run left it: the commands `recorded`
  * so far, the run's `inputs` with the number of lines read of them, and the robot's world.
  */
final case class WorldOperands(operands: Operands, recorded: Vector[ModuleCommand], inputs: ModuleInputs, linesRead: Int, robot: Option[RobotWorld])

/** What an operation on the world did: the value it answers, the command it issued, the lines it read, the robot's world
  * afterwards (none: unchanged), and the error it ends in, if it does, which the program can catch.
  */
final case class WorldStep(answers: RuntimeValue = RuntimeValue.Nothing, command: Option[ModuleCommand] = None, linesRead: Int = 0,
    robot: Option[RobotWorld] = None, failure: Option[RuntimeValue.Error] = None)
