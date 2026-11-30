package it.evadid.vm.code.defining

/** Library semantics, independent of source spelling and target language syntax. */
enum BeIntrinsic derives upickle.default.ReadWriter {
  @upickle.implicits.key("Turtle") case Turtle
  @upickle.implicits.key("Print") case Print
  @upickle.implicits.key("PrintErr") case PrintErr
  /** The text behind a URL. */
  @upickle.implicits.key("FetchText")
  case FetchText
  /** Python's `int`, `float`, `str` and `bool` conversions and `abs`; `int` truncates towards zero. */
  @upickle.implicits.key("ToInteger") case ToInteger
  @upickle.implicits.key("ToNumber") case ToNumber
  @upickle.implicits.key("ToText") case ToText
  @upickle.implicits.key("ToBoolean") case ToBoolean
  @upickle.implicits.key("Absolute") case Absolute
  /** The larger and the smaller of two numbers. Python's `round` is not shared: Java rounds halves up. */
  @upickle.implicits.key("Maximum") case Maximum
  @upickle.implicits.key("Minimum") case Minimum
  /** The square root (Python `math.sqrt`, Java `Math.sqrt`, Snap `sqrt of`). */
  @upickle.implicits.key("SquareRoot")
  case SquareRoot
  /** A random number in [0, 1) (Python `random.random()`, Java `Math.random()`); not computed statically. */
  @upickle.implicits.key("Random")
  case Random
  /** List objects ([[it.evadid.vm.modules.ListFunctionality]]): constructing one from its items or with `length` copies
    * of a value, and reading (`get`), replacing (`set`), appending and counting items. Indices count from 0.
    */
  @upickle.implicits.key("ListOf") case ListOf
  @upickle.implicits.key("ListFilled") case ListFilled
  @upickle.implicits.key("ListGet") case ListGet
  @upickle.implicits.key("ListSet") case ListSet
  @upickle.implicits.key("ListAppend") case ListAppend
  @upickle.implicits.key("ListLength") case ListLength
  /** Whether a list holds a value, the index of its first occurrence (-1 without one), removing the item at an index
    * and inserting a value at an index.
    */
  @upickle.implicits.key("ListContains") case ListContains
  @upickle.implicits.key("ListIndexOf") case ListIndexOf
  @upickle.implicits.key("ListRemoveAt") case ListRemoveAt
  @upickle.implicits.key("ListInsert") case ListInsert
  /** A random whole number from `low` to `high`, both included (Python `randint`, Snap `pick random`). */
  @upickle.implicits.key("RandomInteger") case RandomInteger
  /** Text objects ([[it.evadid.vm.modules.TextFunctionality]]): counting letters, the letter at an index (from 0), upper
    * and lower case, the text without surrounding whitespace, and whether it contains another text.
    */
  @upickle.implicits.key("TextLength") case TextLength
  @upickle.implicits.key("TextLetter") case TextLetter
  @upickle.implicits.key("TextUpperCase") case TextUpperCase
  @upickle.implicits.key("TextLowerCase") case TextLowerCase
  @upickle.implicits.key("TextTrim") case TextTrim
  @upickle.implicits.key("TextContains") case TextContains
  /** The pieces of a text between the occurrences of a separator, as a list of texts. */
  @upickle.implicits.key("TextSplit") case TextSplit
  /** π (Java `Math.PI`, Python `math.pi`). */
  @upickle.implicits.key("Pi") case Pi
  /** Rounding to the nearest whole number, halves up (Java `Math.round`, Python `math.floor(x + 0.5)`, Snap `round`). */
  @upickle.implicits.key("RoundHalfUp") case RoundHalfUp
  /** Operations on the provided number list ([[it.evadid.vm.simulation.data.DataLibraries]]). */
  @upickle.implicits.key("NumberList")
  case NumberList
  /** Operations on the provided sudoku grid ([[it.evadid.vm.simulation.data.DataLibraries]]). */
  @upickle.implicits.key("Sudoku")
  case Sudoku
}
