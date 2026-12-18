package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineMessage}
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.writing.{NamesKeptApart, WritingPattern}

/** What Java cannot hold as the shared tree has it: changes [[BeToJava]] makes as it writes, as only it knows the
  * values' types and the scope there, and reports where it makes them.
  */
private[conversion] object JavaWritingPatterns {
  /** Java's `System.out.println` prints one value: printing several values (Python's `print(a, b)`) is written as one
    * text joined with spaces (`a + " " + b`), which reads back as printing one text.
    */
  object PrintedValuesJoined extends WritingPattern {
    override val id = "java-printed-values-joined"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Java prints one value per call: printing several values is written as one text joined with spaces and stays so.",
      "Java gibt je Aufruf einen Wert aus: Mehrere ausgegebene Werte werden als ein mit Leerzeichen verbundener Text geschrieben und bleiben es.", "Java affiche une valeur par appel : l’affichage de plusieurs valeurs est écrit comme un seul texte joint par des espaces et le reste.")

    /** A print of `count` values, joined. */
    def joined(count: Int): PipelineDiagnostic = applied(PipelineMessage(
      s"Java prints one value per call: the $count printed values are written as one text joined with spaces and stay so.",
      s"Java gibt je Aufruf einen Wert aus: Die $count ausgegebenen Werte werden als ein mit Leerzeichen verbundener Text geschrieben und bleiben es.", s"Java affiche une valeur par appel : les $count valeurs affichées sont écrites comme un seul texte joint par des espaces et le restent."))
  }

  /** Java's loop variable exists only in its loop, while the shared tree (as Python) keeps it: a loop whose variable is
    * declared before it (or used after it, which is then declared before the loop with a default) counts with a fresh
    * variable (`i2`) copied into the variable at the start of each pass; Java's reader reads the copy back as the loop
    * over the variable.
    */
  object LoopVariablesKept extends WritingPattern {
    override val id = "java-loop-variable-kept"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Java's loop variable exists only in its loop: a variable also used outside it is set from a fresh counter (i2) in each pass.",
      "Javas Schleifenvariable gibt es nur in ihrer Schleife: Eine auch außerhalb genutzte Variable wird in jedem Durchlauf aus einem neuen Zähler (i2) gesetzt.", "La variable de boucle de Java n’existe que dans sa boucle : une variable aussi utilisée en dehors est affectée depuis un nouveau compteur (i2) à chaque passage.")

    /** The loop over `name` counting with `counter`. */
    def counted(name: String, counter: String): PipelineDiagnostic = applied(PipelineMessage(
      s"Java's loop variable exists only in its loop: $name, also used outside it, is set from the counter $counter in each pass.",
      s"Javas Schleifenvariable gibt es nur in ihrer Schleife: $name, auch außerhalb genutzt, wird in jedem Durchlauf aus dem Zähler $counter gesetzt.", s"La variable de boucle de Java n’existe que dans sa boucle : $name, aussi utilisée en dehors, est affectée depuis le compteur $counter à chaque passage."))
  }

  /** Java's keywords and library names among the program's names ([[NamesKeptApart]]): a class `math` is `Math_`. */
  val NamesKeptApart: NamesKeptApart = new NamesKeptApart("java-names-kept-apart", Java, "Java", "new", "Math")

  /** Java's patterns, in the order the catalogue lists them. */
  val all: Vector[WritingPattern] = Vector(PrintedValuesJoined, LoopVariablesKept, NamesKeptApart)
}
