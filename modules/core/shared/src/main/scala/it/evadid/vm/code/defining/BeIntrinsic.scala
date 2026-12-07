package it.evadid.vm.code.defining

/** Library semantics, independent of source spelling and target language syntax. */
enum BeIntrinsic derives upickle.default.ReadWriter {
  @upickle.implicits.key("TextLength") case TextLength
  @upickle.implicits.key("TextLetter") case TextLetter
  @upickle.implicits.key("TextUpper") case TextUpper
  @upickle.implicits.key("TextLower") case TextLower
  @upickle.implicits.key("TextTrim") case TextTrim
  @upickle.implicits.key("TextContains") case TextContains
  @upickle.implicits.key("TextSplit") case TextSplit
  @upickle.implicits.key("RandomInteger") case RandomInteger
  @upickle.implicits.key("Pi") case Pi
  @upickle.implicits.key("RoundHalfUp") case RoundHalfUp
  @upickle.implicits.key("ListIndexOf") case ListIndexOf
  @upickle.implicits.key("ListRemoveAt") case ListRemoveAt
  @upickle.implicits.key("ListInsert") case ListInsert
  /** A new list of the items from a start position up to an end position (exclusive), both within the list. */
  @upickle.implicits.key("ListSlice") case ListSlice
  @upickle.implicits.key("Turtle") case Turtle
  /** Console output ([[it.evadid.vm.modules.SystemFunctionality]]): a line to the output or the error stream, and the
    * same text without ending the line (Java `System.out.print`, Python `print(…, end="")`).
    */
  @upickle.implicits.key("Print") case Print
  @upickle.implicits.key("PrintErr") case PrintErr
  @upickle.implicits.key("PrintInline") case PrintInline
  @upickle.implicits.key("PrintInlineErr") case PrintInlineErr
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
  /** Whether a list holds an item (Python `x in xs`, Java `xs.contains(x)`). */
  @upickle.implicits.key("ListContains") case ListContains
  /** A new list of the items of a list or set, in their order (Python `list(xs)`, Java `new ArrayList<>(xs)`). */
  @upickle.implicits.key("ListFrom") case ListFrom
  /** Set objects ([[it.evadid.vm.modules.SetFunctionality]]): constructing one from its items, adding, removing (an
    * item that is not there is ignored), membership and size.
    */
  @upickle.implicits.key("SetOf") case SetOf
  @upickle.implicits.key("SetAdd") case SetAdd
  @upickle.implicits.key("SetRemove") case SetRemove
  @upickle.implicits.key("SetContains") case SetContains
  @upickle.implicits.key("SetSize") case SetSize
  /** A new set of the items of a list or set (Python `set(xs)`, Java `new LinkedHashSet<>(xs)`). */
  @upickle.implicits.key("SetFrom") case SetFrom
  /** Set algebra: a new set of the receiver's items joined with, kept in or taken out by the other set's (Python
    * `a | b`, `a & b`, `a - b`); the operands stay unchanged.
    */
  @upickle.implicits.key("SetUnion") case SetUnion
  @upickle.implicits.key("SetIntersection") case SetIntersection
  @upickle.implicits.key("SetDifference") case SetDifference
  /** The same in place, with a list's or set's items (Java `addAll`, `retainAll`, `removeAll`; Python `update`, …). */
  @upickle.implicits.key("SetAddAll") case SetAddAll
  @upickle.implicits.key("SetRetainAll") case SetRetainAll
  @upickle.implicits.key("SetRemoveAll") case SetRemoveAll
  /** Whether the set holds every item of a list or set (Java `containsAll`, Python `a >= b`, `a.issuperset(b)`). */
  @upickle.implicits.key("SetContainsAll") case SetContainsAll
  /** Dictionary objects ([[it.evadid.vm.modules.DictFunctionality]]): constructing one from its entries, reading a key's
    * value (a missing key stops the run) or a default, putting, membership of keys, removing (a missing key is
    * ignored), size, and the keys and values as new lists.
    */
  @upickle.implicits.key("DictOf") case DictOf
  @upickle.implicits.key("DictGet") case DictGet
  @upickle.implicits.key("DictGetOrDefault") case DictGetOrDefault
  @upickle.implicits.key("DictPut") case DictPut
  @upickle.implicits.key("DictContainsKey") case DictContainsKey
  @upickle.implicits.key("DictRemove") case DictRemove
  @upickle.implicits.key("DictSize") case DictSize
  @upickle.implicits.key("DictKeys") case DictKeys
  @upickle.implicits.key("DictValues") case DictValues
  /** A new dictionary of another's entries (Python `dict(d)`, Java `new LinkedHashMap<>(d)`). */
  @upickle.implicits.key("DictFrom") case DictFrom
}
