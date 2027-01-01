package it.evadid.vm.code.defining

import upickle.implicits.key

/** Library semantics, independent of source spelling and target language syntax. */
enum BeIntrinsic derives upickle.default.ReadWriter {
  @key("TextLength") case TextLength
  @key("TextLetter") case TextLetter
  @key("TextUpper") case TextUpper
  @key("TextLower") case TextLower
  @key("TextTrim") case TextTrim
  @key("TextContains") case TextContains
  @key("TextSplit") case TextSplit
  /** A text's characters as a list of texts, its code points as Python counts them (Python `list(text)`, and what
    * `for c in text:` loops over).
    */
  @key("TextCharacters") case TextCharacters
  /** The part of a text from a start position up to an end position (exclusive), both within the text. */
  @key("TextSlice") case TextSlice
  /** The code of a text's only character and the one-character text of a code (Python `ord`, `chr`). */
  @key("TextCode") case TextCode
  @key("TextFromCode") case TextFromCode
  /** Whether a text is not empty and has only letters (Python `isalpha`). */
  @key("TextIsLetters") case TextIsLetters
  @key("RandomInteger") case RandomInteger
  @key("Pi") case Pi
  @key("RoundHalfUp") case RoundHalfUp
  @key("ListIndexOf") case ListIndexOf
  @key("ListRemoveAt") case ListRemoveAt
  @key("ListInsert") case ListInsert
  /** A new list of the items from a start position up to an end position (exclusive), both within the list. */
  @key("ListSlice") case ListSlice
  @key("Turtle") case Turtle
  /** The end of a turtle program, where Python keeps its window open (`turtle.done()`): it draws nothing, and elsewhere the
    * drawing stays anyway.
    */
  @key("TurtleDone") case TurtleDone
  /** The Arduino library ([[it.evadid.vm.modules.ArduinoFunctionality]]): its operations by method name. */
  @key("Arduino") case Arduino
  /** The robot library ([[it.evadid.vm.modules.RobotFunctionality]]): its operations by method name. */
  @key("Robot") case Robot
  /** Console output ([[it.evadid.vm.modules.SystemFunctionality]]): a line to the output or the error stream, and the
    * same text without ending the line (Java `System.out.print`, Python `print(…, end="")`).
    */
  @key("Print") case Print
  @key("PrintErr") case PrintErr
  @key("PrintInline") case PrintInline
  @key("PrintInlineErr") case PrintInlineErr
  /** The next line of the run's input after writing a prompt (Python `input`, Java `Scanner.nextLine`, Snap `ask` and
    * `answer`): a line of [[it.evadid.vm.execution.ModuleInputs.lines]]; reading past the last one fails the run.
    */
  @key("ReadLine") case ReadLine
  /** The text behind a URL. */
  @key("FetchText")
  case FetchText
  /** Python's `int`, `float`, `str` and `bool` conversions and `abs`; `int` truncates towards zero. */
  @key("ToInteger") case ToInteger
  @key("ToNumber") case ToNumber
  @key("ToText") case ToText
  @key("ToBoolean") case ToBoolean
  @key("Absolute") case Absolute
  /** The larger and the smaller of two numbers. Python's `round` is not shared: Java rounds halves up. */
  @key("Maximum") case Maximum
  @key("Minimum") case Minimum
  /** The square root (Python `math.sqrt`, Java `Math.sqrt`, Snap `sqrt of`). */
  @key("SquareRoot")
  case SquareRoot
  /** A random number in [0, 1) (Python `random.random()`, Java `Math.random()`). */
  @key("Random")
  case Random
  /** List objects ([[it.evadid.vm.modules.ListFunctionality]]): constructing one from its items or with `length` copies
    * of a value, and reading (`get`), replacing (`set`), appending and counting items. Indices count from 0.
    */
  @key("ListOf") case ListOf
  @key("ListFilled") case ListFilled
  /** A new list of rows, each a new list with copies of a value (Java `new int[rows][columns]`). */
  @key("ListTable") case ListTable
  @key("ListGet") case ListGet
  @key("ListSet") case ListSet
  @key("ListAppend") case ListAppend
  @key("ListLength") case ListLength
  /** Whether a list holds an item (Python `x in xs`, Java `xs.contains(x)`). */
  @key("ListContains") case ListContains
  /** A new list of the items of a list or set, in their order (Python `list(xs)`, Java `new ArrayList<>(xs)`). */
  @key("ListFrom") case ListFrom
  /** Set objects ([[it.evadid.vm.modules.SetFunctionality]]): constructing one from its items, adding, removing (an
    * item that is not there is ignored), membership and size.
    */
  @key("SetOf") case SetOf
  @key("SetAdd") case SetAdd
  @key("SetRemove") case SetRemove
  @key("SetContains") case SetContains
  @key("SetSize") case SetSize
  /** A new set of the items of a list or set (Python `set(xs)`, Java `new LinkedHashSet<>(xs)`). */
  @key("SetFrom") case SetFrom
  /** Set algebra: a new set of the receiver's items joined with, kept in or taken out by the other set's (Python
    * `a | b`, `a & b`, `a - b`); the operands stay unchanged.
    */
  @key("SetUnion") case SetUnion
  @key("SetIntersection") case SetIntersection
  @key("SetDifference") case SetDifference
  /** The same in place, with a list's or set's items (Java `addAll`, `retainAll`, `removeAll`; Python `update`, …). */
  @key("SetAddAll") case SetAddAll
  @key("SetRetainAll") case SetRetainAll
  @key("SetRemoveAll") case SetRemoveAll
  /** Whether the set holds every item of a list or set (Java `containsAll`, Python `a >= b`, `a.issuperset(b)`). */
  @key("SetContainsAll") case SetContainsAll
  /** Dictionary objects ([[it.evadid.vm.modules.DictFunctionality]]): constructing one from its entries, reading a key's
    * value (a missing key stops the run) or a default, putting, membership of keys, removing (a missing key is
    * ignored), size, and the keys and values as new lists.
    */
  @key("DictOf") case DictOf
  @key("DictGet") case DictGet
  @key("DictGetOrDefault") case DictGetOrDefault
  @key("DictPut") case DictPut
  @key("DictContainsKey") case DictContainsKey
  @key("DictRemove") case DictRemove
  @key("DictSize") case DictSize
  @key("DictKeys") case DictKeys
  @key("DictValues") case DictValues
  /** A new dictionary of another's entries (Python `dict(d)`, Java `new LinkedHashMap<>(d)`). */
  @key("DictFrom") case DictFrom

  /** Errors ([[it.evadid.vm.modules.ErrorFunctionality]]): making one of a kind, by its class's name, and its message. */
  @key("Error") case Error

  /** Whether the intrinsic stands for a whole library or a family of operations, which are told apart by name. */
  def namesOperations: Boolean = this match {
    case Turtle | Arduino | Robot | Error => true
    case _ => false
  }
}
