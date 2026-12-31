package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.{LanguageMapContentId, LanguageTexts}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.abstractions.grading.GradingImportance
import it.evadid.workbook.interactions.programming.{HintScaffolding, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader

/** The feedback demo's exercises: Python programming exercises whose hints the demo tutor writes
  * ([[HintScaffolding.DemoTutor]]). Their texts are in the language map `feedbackDemo`: `<id>Title`, `<id>Task` and the
  * tests' hints; each starting program is intentionally wrong, so that the demo shows feedback at once. Element IDs
  * name the saved answers: never rename them.
  */
object FeedbackDemoExercises {

  /** The demo's text `key` in the language map `feedbackDemo`: its exercises' texts and those of its pages. */
  def text(key: String): LanguageMapContentId = LanguageMapContentId("feedbackDemo/" + key)

  /** The demo's text `key` in `texts`, a template's places filled by `values`. */
  def textIn(texts: LanguageTexts, key: String, values: String*): String = texts.text(text(key), values)

  /** The exercise's title in the language map. */
  def title(exercise: ProgrammingExercise): LanguageMapContentId = text(exercise.elementId.text.stripPrefix(prefix) + "Title")

  private val prefix = "feedbackDemo-"

  private def visible(name: String, code: String, hint: String = ""): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader(name, code, GradingImportance.REQUIRED_TEST, Option.when(hint.nonEmpty)(text(hint)))

  /** A test whose code the learner does not see; the demo runs it once the visible tests pass. */
  private def hidden(name: String, code: String, hint: String = ""): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader(name, code, GradingImportance.HIDDEN_TEST, Option.when(hint.nonEmpty)(text(hint)))

  private def exercise(id: String, start: String, tests: ProgrammingUnitTestGrader*): ProgrammingExercise =
    ProgrammingExercise(ElementId(prefix + id), ProgrammingState.fromRaw(start, Python),
      ProgrammingEditorConfig.allLibraries.copy(allowedLanguages = Seq(Python)),
      ProgrammingGraders(tests, Some(text(id + "Task")), hints = HintScaffolding.DemoTutor), Some(text(id + "Task")))

  val addTwoNumbers: ProgrammingExercise = exercise("addTwoNumbers", "def add(a, b):\n    # Intentionally wrong example to see feedback:\n    return a - b\n",
    visible("add_small_positive", "assert add(1, 2) == 3", "addTwoNumbersHintAddSmallPositive"),
    visible("add_zero", "assert add(0, 5) == 5"),
    hidden("add_negative", "assert add(-3, 7) == 4", "addTwoNumbersHintAddNegative"))

  val maxInList: ProgrammingExercise = exercise("maxInList", "def max_in_list(xs):\n    # Intentionally wrong example to see feedback:\n    m = xs[0]\n    for x in xs:\n        if x < m:\n            m = x\n    return m\n",
    visible("simple_list", "assert max_in_list([1, 2, 3]) == 3"),
    visible("unordered", "assert max_in_list([5, 1, 9, 2]) == 9"),
    hidden("with_negative", "assert max_in_list([-5, -1, -9]) == -1", "maxInListHintWithNegative"))

  val balancedBrackets: ProgrammingExercise = exercise("balancedBrackets", "def balanced_brackets(s):\n    # Intentionally wrong example to see feedback:\n    # This only counts parentheses and ignores order/types.\n    return s.count(\"(\") == s.count(\")\")\n",
    visible("empty", "assert balanced_brackets(\"\") == True"),
    visible("simple", "assert balanced_brackets(\"()[]{}\") == True"),
    visible("nested_mixed", "assert balanced_brackets(\"{[()]}\") == True"),
    visible("wrong_type", "assert balanced_brackets(\"(]\") == False", "balancedBracketsHintWrongType"),
    visible("unclosed", "assert balanced_brackets(\"(()\") == False"),
    hidden("text_ignored", "assert balanced_brackets(\"a(b[c]{d}e)f\") == True", "balancedBracketsHintTextIgnored"),
    hidden("closing_first", "assert balanced_brackets(\")(\") == False", "balancedBracketsHintClosingFirst"),
    hidden("deep_nesting", "assert balanced_brackets(\"(((())))[]{}\") == True", "balancedBracketsHintDeepNesting"))

  val twoSumIndices: ProgrammingExercise = exercise("twoSumIndices", "def two_sum_indices(nums, target):\n    # Intentionally wrong example to see feedback:\n    # This returns values instead of indices (and can reuse the same element).\n    for a in nums:\n        for b in nums:\n            if a + b == target:\n                return (a, b)\n    return (-1, -1)\n",
    visible("classic", "assert two_sum_indices([2, 7, 11, 15], 9) == (0, 1)"),
    visible("with_negative", "assert two_sum_indices([-1, -2, -3, -4, -5], -8) == (2, 4)"),
    visible("duplicates", "assert two_sum_indices([3, 3], 6) == (0, 1)", "twoSumIndicesHintDuplicates"),
    hidden("unordered_solution", "assert two_sum_indices([1, 2, 4, 8], 6) == (1, 2)", "twoSumIndicesHintUnorderedSolution"),
    hidden("larger", "assert two_sum_indices([10, 22, 5, 7, 19, 3], 29) in [(0, 4), (1, 3)]", "twoSumIndicesHintLarger"))

  val isPalindrome: ProgrammingExercise = exercise("isPalindrome", "def is_palindrome(s):\n    # Intentionally incomplete: ignores case and non-alphanumeric characters.\n    return s == s[::-1]\n",
    visible("simple_true", "assert is_palindrome('level') == True"),
    visible("simple_false", "assert is_palindrome('hello') == False"),
    visible("ignore_case", "assert is_palindrome('RaceCar') == True", "isPalindromeHintIgnoreCase"),
    hidden("ignore_punct", "assert is_palindrome('A man, a plan, a canal: Panama!') == True", "isPalindromeHintIgnorePunct"),
    hidden("digits_mix", "assert is_palindrome('12-21') == True", "isPalindromeHintDigitsMix"))

  val gcd: ProgrammingExercise = exercise("gcd", "def gcd(a, b):\n    # Intentionally wrong: this does not compute the gcd.\n    return a - b\n",
    visible("basic", "assert gcd(12, 18) == 6"),
    visible("co_prime", "assert gcd(17, 29) == 1"),
    visible("with_zero", "assert gcd(0, 5) == 5", "gcdHintWithZero"),
    hidden("negative_inputs", "assert gcd(-12, 18) == 6", "gcdHintNegativeInputs"),
    hidden("both_zero", "assert gcd(0, 0) == 0", "gcdHintBothZero"))

  val countVowels: ProgrammingExercise = exercise("countVowels", "def count_vowels(s):\n    # Intentionally wrong: counts only some vowels and ignores uppercase.\n    c = 0\n    for ch in s:\n        if ch in \"ae\":\n            c += 1\n    return c\n",
    visible("empty", "assert count_vowels('') == 0"),
    visible("simple", "assert count_vowels('hello') == 2"),
    visible("case", "assert count_vowels('EduSquirrel') == 5", "countVowelsHintCase"),
    hidden("spaces_and_punct", "assert count_vowels('A, E! I? O. U') == 5", "countVowelsHintSpacesAndPunct"),
    hidden("no_vowels", "assert count_vowels('rhythms') == 0", "countVowelsHintNoVowels"))

  val runLengthEncode: ProgrammingExercise = exercise("runLengthEncode", "def rle_encode(s):\n    # Intentionally wrong: just returns the input.\n    return s\n",
    visible("empty", "assert rle_encode('') == []"),
    visible("single", "assert rle_encode('a') == [('a', 1)]"),
    visible("basic", "assert rle_encode('aaabbc') == [('a', 3), ('b', 2), ('c', 1)]", "runLengthEncodeHintBasic"),
    hidden("with_spaces", "assert rle_encode('  !!') == [(' ', 2), ('!', 2)]", "runLengthEncodeHintWithSpaces"),
    hidden("long_run", "assert rle_encode('zzzzzzzzzz') == [('z', 10)]", "runLengthEncodeHintLongRun"))

  val mergeSorted: ProgrammingExercise = exercise("mergeSorted", "def merge_sorted(a, b):\n    # Intentionally wrong: concatenates instead of merging.\n    return a + b\n",
    visible("both_empty", "assert merge_sorted([], []) == []"),
    visible("simple", "assert merge_sorted([1, 3, 5], [2, 4, 6]) == [1, 2, 3, 4, 5, 6]"),
    visible("duplicates", "assert merge_sorted([1, 2, 2], [2, 2, 3]) == [1, 2, 2, 2, 2, 3]", "mergeSortedHintDuplicates"),
    hidden("one_empty", "assert merge_sorted([], [1, 2, 3]) == [1, 2, 3]", "mergeSortedHintOneEmpty"),
    hidden("negatives", "assert merge_sorted([-5, -1, 0], [-6, -2, 3]) == [-6, -5, -2, -1, 0, 3]", "mergeSortedHintNegatives"))

  val uniquePreserveOrder: ProgrammingExercise = exercise("uniquePreserveOrder", "def unique(xs):\n    # Intentionally wrong: set() destroys order.\n    return list(set(xs))\n",
    visible("empty", "assert unique([]) == []"),
    visible("basic", "assert unique([1, 2, 2, 3, 1]) == [1, 2, 3]"),
    visible("strings", "assert unique(['a', 'b', 'a', 'c', 'b']) == ['a', 'b', 'c']", "uniquePreserveOrderHintStrings"),
    hidden("already_unique", "assert unique([5, 4, 3]) == [5, 4, 3]", "uniquePreserveOrderHintAlreadyUnique"),
    hidden("with_zero", "assert unique([0, 0, 0, 1, 0]) == [0, 1]", "uniquePreserveOrderHintWithZero"))

  val romanToInt: ProgrammingExercise = exercise("romanToInt", "def roman_to_int(s):\n    # Intentionally wrong: ignores subtractive notation (e.g. IV, IX).\n    values = {'I': 1, 'V': 5, 'X': 10, 'L': 50, 'C': 100, 'D': 500, 'M': 1000}\n    total = 0\n    for ch in s:\n        total += values.get(ch, 0)\n    return total\n",
    visible("simple", "assert roman_to_int('III') == 3"),
    visible("subtractive", "assert roman_to_int('IV') == 4", "romanToIntHintSubtractive"),
    visible("mixed", "assert roman_to_int('MCMXCIV') == 1994"),
    hidden("max", "assert roman_to_int('MMMCMXCIX') == 3999", "romanToIntHintMax"),
    hidden("many", "assert roman_to_int('CDXLIV') == 444", "romanToIntHintMany"))

  val intToRoman: ProgrammingExercise = exercise("intToRoman", "def int_to_roman(n):\n    # Intentionally wrong: returns a decimal string.\n    return str(n)\n",
    visible("one", "assert int_to_roman(1) == 'I'"),
    visible("subtractive", "assert int_to_roman(4) == 'IV'", "intToRomanHintSubtractive"),
    visible("mixed", "assert int_to_roman(1994) == 'MCMXCIV'"),
    hidden("max", "assert int_to_roman(3999) == 'MMMCMXCIX'", "intToRomanHintMax"),
    hidden("444", "assert int_to_roman(444) == 'CDXLIV'", "intToRomanHint444"))

  val normalizeWhitespace: ProgrammingExercise = exercise("normalizeWhitespace", "def normalize_whitespace(s):\n    # Intentionally incomplete: only strips outer whitespace.\n    return s.strip()\n",
    visible("already_clean", "assert normalize_whitespace('hello world') == 'hello world'"),
    visible("trim", "assert normalize_whitespace('  hello  ') == 'hello'"),
    visible("collapse", "assert normalize_whitespace('a\\t\\t b\\n  c') == 'a b c'", "normalizeWhitespaceHintCollapse"),
    hidden("only_space", "assert normalize_whitespace('    ') == ''", "normalizeWhitespaceHintOnlySpace"),
    hidden("mixed_unicode_space", "assert normalize_whitespace('x\\n\\n\\ty') == 'x y'", "normalizeWhitespaceHintMixedUnicodeSpace"))

  val rotateList: ProgrammingExercise = exercise("rotateList", "def rotate(xs, k):\n    # Intentionally wrong: returns the list unchanged.\n    return xs\n",
    visible("k_zero", "assert rotate([1,2,3], 0) == [1,2,3]"),
    visible("basic", "assert rotate([1,2,3,4,5], 2) == [4,5,1,2,3]"),
    visible("k_larger", "assert rotate([1,2,3], 10) == [3,1,2]", "rotateListHintKLarger"),
    hidden("empty", "assert rotate([], 3) == []", "rotateListHintEmpty"),
    hidden("single", "assert rotate([42], 999) == [42]", "rotateListHintSingle"))

  val fizzbuzz: ProgrammingExercise = exercise("fizzbuzz", "# Intentionally wrong: prints instead of collecting in a list,\n# and the \"FizzBuzz\" case is missing entirely.\nfor n in range(1, 21):\n    if n % 3 == 0:\n        print(\"Fizz\")\n    elif n % 5 == 0:\n        print(\"Buzz\")\n    else:\n        print(n)\n",
    visible("fizz", "assert ergebnisse[2] == \"Fizz\" ", "fizzbuzzHintFizz"),
    visible("buzz", "assert ergebnisse[4] == \"Buzz\" ", "fizzbuzzHintBuzz"),
    hidden("fizzbuzz", "assert ergebnisse[14] == \"FizzBuzz\" ", "fizzbuzzHintFizzbuzz"),
    hidden("length", "assert len(ergebnisse) == 20", "fizzbuzzHintLength"),
    hidden("number", "assert ergebnisse[0] == 1", "fizzbuzzHintNumber"),
    hidden("full", "assert ergebnisse == [1, 2, \"Fizz\", 4, \"Buzz\", \"Fizz\", 7, 8, \"Fizz\", \"Buzz\", 11, \"Fizz\", 13, 14, \"FizzBuzz\", 16, 17, \"Fizz\", 19, \"Buzz\"]", "fizzbuzzHintFull"),
    hidden("no_hardcode", "import ast as _ast\n_tree = _ast.parse(_student_source)\n_hardcoded = [\n    n for n in _ast.walk(_tree)\n    if isinstance(n, _ast.Assign)\n    and any(isinstance(t, _ast.Name) and t.id == 'ergebnisse' for t in n.targets)\n    and isinstance(n.value, _ast.List)\n    and len(n.value.elts) >= 5\n]\nassert not _hardcoded\n", "fizzbuzzHintNoHardcode"))

  val evenSquares: ProgrammingExercise = exercise("evenSquares", "# Intentionally wrong: squares ALL numbers instead of only the even ones.\nzahlen = list(range(1, 11))\nergebnisse = []\nfor n in zahlen:\n    ergebnisse.append(n ** 2)\n",
    visible("result", "assert ergebnisse == [4, 16, 36, 64, 100, 144, 196, 256, 324, 400]", "evenSquaresHintResult"),
    hidden("is_list", "assert isinstance(ergebnisse, list)", "evenSquaresHintIsList"),
    hidden("length", "assert len(ergebnisse) == 10", "evenSquaresHintLength"),
    hidden("no_hardcode", "import ast as _ast\n_tree = _ast.parse(_student_source)\n_hardcoded = [\n    n for n in _ast.walk(_tree)\n    if isinstance(n, _ast.Assign)\n    and any(isinstance(t, _ast.Name) and t.id == 'ergebnisse' for t in n.targets)\n    and isinstance(n.value, _ast.List)\n    and len(n.value.elts) >= 5\n]\nassert not _hardcoded\n", "evenSquaresHintNoHardcode"))

  val fibonacci: ProgrammingExercise = exercise("fibonacci", "# Intentionally wrong: adds the loop index i instead of the previous\n# two Fibonacci numbers.\nfibonacci = [1, 1]\nfor i in range(2, 10):\n    fibonacci.append(fibonacci[-1] + i)\n",
    visible("start", "assert fibonacci[0] == 1 and fibonacci[1] == 1", "fibonacciHintStart"),
    visible("tenth", "assert fibonacci[9] == 55", "fibonacciHintTenth"),
    hidden("full", "assert fibonacci == [1, 1, 2, 3, 5, 8, 13, 21, 34, 55]", "fibonacciHintFull"),
    hidden("length", "assert len(fibonacci) == 10", "fibonacciHintLength"),
    hidden("no_hardcode", "import ast as _ast\n_tree = _ast.parse(_student_source)\n_hardcoded = [\n    n for n in _ast.walk(_tree)\n    if isinstance(n, _ast.List)\n    and len(n.elts) >= 5\n    and all(isinstance(e, _ast.Constant) and isinstance(e.value, (int, float)) for e in n.elts)\n]\nassert not _hardcoded\n", "fibonacciHintNoHardcode"))

  val primes: ProgrammingExercise = exercise("primes", "# Intentionally wrong: includes 1 because range(2, 1) is empty,\n# so is_composite stays False and 1 passes the check.\nprimzahlen = []\nfor n in range(1, 51):\n    is_composite = False\n    for i in range(2, n):\n        if n % i == 0:\n            is_composite = True\n    if not is_composite:\n        primzahlen.append(n)\n",
    visible("non_empty", "assert len(primzahlen) > 0", "primesHintNonEmpty"),
    visible("first", "assert primzahlen[0] == 2", "primesHintFirst"),
    visible("fourth", "assert primzahlen[3] == 7", "primesHintFourth"),
    hidden("count", "assert len(primzahlen) == 15", "primesHintCount"),
    hidden("last", "assert primzahlen[-1] == 47", "primesHintLast"),
    hidden("all_prime", "def _is_prime(n):\n    if n < 2: return False\n    for i in range(2, int(n**0.5) + 1):\n        if n % i == 0: return False\n    return True\nassert len(primzahlen) > 0, \"primzahlen must not be empty\"\nassert all(_is_prime(p) for p in primzahlen)\nassert all(2 <= p <= 50 for p in primzahlen)\n", "primesHintAllPrime"),
    hidden("complete", "def _is_prime_c(n):\n    if n < 2: return False\n    for i in range(2, int(n**0.5) + 1):\n        if n % i == 0: return False\n    return True\n_expected = [n for n in range(2, 51) if _is_prime_c(n)]\nassert sorted(primzahlen) == _expected\n", "primesHintComplete"),
    hidden("no_hardcode", "import ast as _ast\n_tree = _ast.parse(_student_source)\n_hardcoded = [\n    n for n in _ast.walk(_tree)\n    if isinstance(n, _ast.Assign)\n    and any(isinstance(t, _ast.Name) and t.id == 'primzahlen' for t in n.targets)\n    and isinstance(n.value, _ast.List)\n    and len(n.value.elts) >= 5\n]\nassert not _hardcoded\n", "primesHintNoHardcode"))

  val wordCount: ProgrammingExercise = exercise("wordCount", "# Intentionally wrong: always sets count to 1 instead of incrementing,\n# so repeated words are not counted correctly.\ntext = \"die Katze saß auf der Matte die Katze saß\"\nwortanzahl = {}\nfor wort in text.split():\n    wortanzahl[wort] = 1\n",
    visible("die_count", "assert wortanzahl[\"die\"] == 2", "wordCountHintDieCount"),
    visible("katze_count", "assert wortanzahl[\"Katze\"] == 2", "wordCountHintKatzeCount"),
    hidden("unique_words", "assert len(wortanzahl) == 6", "wordCountHintUniqueWords"),
    hidden("total_count", "assert sum(wortanzahl.values()) == 9", "wordCountHintTotalCount"),
    hidden("all_words_present", "assert all(w in wortanzahl for w in [\"die\", \"Katze\", \"sa\\u00df\", \"auf\", \"der\", \"Matte\"])", "wordCountHintAllWordsPresent"),
    hidden("single_counts", "assert wortanzahl[\"auf\"] == 1 and wortanzahl[\"der\"] == 1 and wortanzahl[\"Matte\"] == 1", "wordCountHintSingleCounts"),
    hidden("no_hardcode", "import ast as _ast\n_tree = _ast.parse(_student_source)\n_hardcoded = [\n    n for n in _ast.walk(_tree)\n    if isinstance(n, _ast.Assign)\n    and any(isinstance(t, _ast.Name) and t.id == 'wortanzahl' for t in n.targets)\n    and isinstance(n.value, _ast.Dict)\n    and len(n.value.keys) >= 3\n]\nassert not _hardcoded\n", "wordCountHintNoHardcode"))

  val flattenNested: ProgrammingExercise = exercise("flattenNested", "def flatten(xs):\n    # Example starter (intentionally incomplete to see feedback)\n    pass\n",
    visible("flat_input", "assert flatten([1, 2, 3]) == [1, 2, 3]", "flattenNestedHintFlatInput"),
    visible("one_level_nested", "assert flatten([1, [2, 3], 4]) == [1, 2, 3, 4]", "flattenNestedHintOneLevelNested"),
    visible("deeply_nested", "assert flatten([1, [2, [3, [4, [5]]]]]) == [1, 2, 3, 4, 5]", "flattenNestedHintDeeplyNested"),
    hidden("empty_list", "assert flatten([]) == []", "flattenNestedHintEmptyList"),
    hidden("empty_nested", "assert flatten([[], [[], []]]) == []", "flattenNestedHintEmptyNested"),
    hidden("mixed_depth", "assert flatten([[1, 2], 3, [4, [5, 6]], 7]) == [1, 2, 3, 4, 5, 6, 7]", "flattenNestedHintMixedDepth"),
    hidden("negative_and_zero", "assert flatten([[-1, 0], [1, [-2, 3]]]) == [-1, 0, 1, -2, 3]", "flattenNestedHintNegativeAndZero"),
    hidden("single_element", "assert flatten([[[[42]]]]) == [42]", "flattenNestedHintSingleElement"),
    hidden("order_preserved", "assert flatten([[3, 1], [4, 1], [5, 9], [2, 6]]) == [3, 1, 4, 1, 5, 9, 2, 6]", "flattenNestedHintOrderPreserved"))

  val caesarCipher: ProgrammingExercise = exercise("caesarCipher", "def caesar(text, shift):\n    # Example starter (intentionally incomplete to see feedback)\n    pass\n",
    visible("classic_rot3", "assert caesar('Hello, World!', 3) == 'Khoor, Zruog!'", "caesarCipherHintClassicRot3"),
    visible("lowercase", "assert caesar('abc', 1) == 'bcd'", "caesarCipherHintLowercase"),
    visible("wrap_around", "assert caesar('xyz', 3) == 'abc'", "caesarCipherHintWrapAround"),
    hidden("uppercase_wrap", "assert caesar('XYZ', 3) == 'ABC'", "caesarCipherHintUppercaseWrap"),
    hidden("mixed_case_preserved", "assert caesar('AbCdEf', 13) == 'NoPqRs'", "caesarCipherHintMixedCasePreserved"),
    hidden("shift_zero", "assert caesar('Hello', 0) == 'Hello'", "caesarCipherHintShiftZero"),
    hidden("shift_26_identity", "assert caesar('Python', 26) == 'Python'", "caesarCipherHintShift26Identity"),
    hidden("non_letters_unchanged", "assert caesar('123 !@# abc', 5) == '123 !@# fgh'", "caesarCipherHintNonLettersUnchanged"),
    hidden("large_shift", "assert caesar('abc', 29) == 'def'", "caesarCipherHintLargeShift"),
    hidden("negative_shift_decode", "assert caesar('Khoor', -3) == 'Hello'", "caesarCipherHintNegativeShiftDecode"),
    hidden("empty_string", "assert caesar('', 7) == ''", "caesarCipherHintEmptyString"),
    hidden("roundtrip", "assert caesar(caesar('Secret message 42!', 17), -17) == 'Secret message 42!'", "caesarCipherHintRoundtrip"))

  /** All exercises, in the order the demo lists them. */
  val all: Seq[ProgrammingExercise] = Seq(
    addTwoNumbers, maxInList, balancedBrackets, twoSumIndices, isPalindrome, gcd, countVowels, runLengthEncode, mergeSorted, uniquePreserveOrder, romanToInt, intToRoman, normalizeWhitespace, rotateList, fizzbuzz, evenSquares, fibonacci, primes, wordCount, flattenNested, caesarCipher)
}
