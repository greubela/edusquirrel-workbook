package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.BehaviorDifference

/** Where Java's whole numbers compute otherwise in the shared tree, which follows Python's number model: its whole
  * numbers never overflow, and a whole division is the truncated true quotient. [[JavaToNeutral]] reads such Java as the
  * shared form and reports the difference ([[BehaviorDifference]]) rather than refusing it; a division or remainder
  * whose operands may be decimals the source does not show stays unsupported.
  */
private[conversion] object JavaNumberModel {
  /** Silent: a whole division of two `int`s neither of which is a constant that rules out an overflow (`n / d`) differs
    * from Java's only for `Integer.MIN_VALUE / -1`.
    */
  val intQuotientOverflow: BehaviorDifference = BehaviorDifference("java-int-division-overflow", silent = true,
    "Division of two unknown whole numbers: the program behaves as in Python (Integer.MIN_VALUE / -1 gives 2147483648 instead of -2147483648).",
    "Division zweier unbekannter Variablen: Programm verhält sich analog zu Python (Integer.MIN_VALUE / -1 ergibt 2147483648 statt -2147483648).",
    "Division de deux nombres entiers inconnus : le programme se comporte comme en Python (Integer.MIN_VALUE / -1 donne 2147483648 au lieu de -2147483648).")

  /** Silent: a whole division or remainder of `int` arithmetic that Java may overflow (`(a + b) / 2`, `-n % 3`) computes
    * without the overflow; it differs only where Java's `int` overflows.
    */
  val intWithoutOverflow: BehaviorDifference = BehaviorDifference("java-int-without-overflow", silent = true,
    "Whole-number arithmetic behaves as in Python: an int result beyond Java's range (e.g. Integer.MAX_VALUE + 1) does not overflow, it gives the larger number.",
    "Ganzzahl-Rechnung verhält sich analog zu Python: Ein int-Ergebnis jenseits von Javas Wertebereich (z. B. Integer.MAX_VALUE + 1) läuft nicht über, sondern ergibt die größere Zahl.",
    "Le calcul entier se comporte comme en Python : un résultat int hors de la plage de Java (p. ex. Integer.MAX_VALUE + 1) ne déborde pas, il donne le nombre plus grand.")

  /** Shown: a whole division or remainder of `long`s computes without Java's overflow, as Python's whole numbers do, and
    * through decimals, which hold whole numbers exactly only up to 2^53.
    */
  val longWithoutOverflow: BehaviorDifference = BehaviorDifference("java-long-as-python-number", silent = false,
    "long values compute as Python's whole numbers: they never overflow, and divisions are exact only up to 2^53 (9007199254740992).",
    "long-Werte rechnen wie Pythons ganze Zahlen: Sie laufen nie über, und Divisionen sind nur bis 2^53 (9007199254740992) exakt.",
    "Les valeurs long calculent comme les nombres entiers de Python : elles ne débordent jamais, et les divisions ne sont exactes que jusqu’à 2^53 (9007199254740992).")

  /** Every difference Java's reading may report, in this order. */
  val differences: Vector[BehaviorDifference] = Vector(intQuotientOverflow, intWithoutOverflow, longWithoutOverflow)

  /** The difference a whole division or remainder of operands of `widths` (none of them decimal or unknown) has, beyond
    * that of two `int`s ([[intQuotientOverflow]], which only the division has): that of `long`s, else that of `int`
    * arithmetic that may overflow, else none.
    */
  private[javacode] def wholeNumbers(widths: Seq[NumericWidth]): Option[BehaviorDifference] =
    if widths.contains(NumericWidth.Int64) then Some(longWithoutOverflow)
    else Option.when(widths.contains(NumericWidth.Int32Overflowing))(intWithoutOverflow)
}
