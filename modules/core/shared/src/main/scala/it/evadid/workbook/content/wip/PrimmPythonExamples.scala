package it.evadid.workbook.content.wip

import it.evadid.workbook.content.wip.CreatePrimmPythonWorkbook.*

/** The structure of Max's PRIMM examples, a workbook of its own beside the course: each worksheet's program and tasks,
  * with the checks of its programming tasks; the texts stand in the language map `primmPythonExamplesWorkbook` under
  * the keys [[CreatePrimmPythonWorkbook]] derives.
  */
object PrimmPythonExamples {
  /** Max's examples, the worksheets his `examples.htm` loads, without the Vigenère worksheet. A choice among answers
    * that his worksheets offer as help for a text task is the task itself.
    */
  val sheets: Seq[PrimmSheet] = Seq(
    {
      val program = "def shift_character(char, shift):\n    if char.isalpha():\n        char = char.upper()\n        new_position = ord(char) + shift\n        return chr(new_position)\n    else:\n        return char\n\ndef caesar_encrypt(text, shift):\n    result = \"\"\n    for char in text:\n        result = result + shift_character(char, shift)\n    return result\n\nmessage = \"Hello, World!\"\nshift = 3\nencrypted = caesar_encrypt(message, shift)\nprint(encrypted)\n"
      PrimmSheet("caesar", program, helpers = 7, Seq(
        PrimmTask(description = true, helpers = 1, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(3), Set(0, 1, 2, 3)), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(1), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(0), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(1, 2), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(3), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(1), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(1), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(1), Set(0, 1, 2, 3)), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(3), Set(0, 1, 2, 3)), phrasing = false, hints = 2))),
        PrimmTask(description = false, helpers = 1, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("lettersOnly", "assert shift_character(\"A\", 26).isalpha()"))), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("wrapAround",
            "assert shift_character(\"A\", 104) == \"A\"\nassert shift_character(\"Z\", 1) == \"A\"\nassert shift_character(\"!\", 3) == \"!\""))), phrasing = false, hints = 3))),
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("caesar_decrypt", "text", "shift"),
            PrimmCheck.Passes("decrypt", "assert caesar_decrypt(\"KHOOR, ZRUOG!\", 3) == \"HELLO, WORLD!\""))), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 4),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 3))),
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("vigenere_encrypt", "text", "key"))), phrasing = false, hints = 3, image = true)))))
    },
    {
      val program = "def zeugnis_bewertung(noten):\n    gesamt = 0\n    for note in noten:\n        gesamt = gesamt + note\n    durchschnitt = gesamt / len(noten)\n\n    if durchschnitt <= 2:\n        return \"🥳\"\n    else:\n        if durchschnitt <= 4:\n            return \"😐\"\n        else:\n            return \"😭\"\n\nnoten = [1, 4, 3, 5, 2]\nprint(zeugnis_bewertung(noten))\n"
      PrimmSheet("noten", program, helpers = 9, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(3, Seq(0), Set(0, 1, 2)), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("5", "Fünf", "fünf", "5x", "5 mal", "Fünf mal"), explained = true), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Checked(Seq("1", "Eins", "eins", "1x", "1 mal", "Einmal"), explained = true), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Checked(Seq("15"), explained = true), phrasing = false, hints = 4),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3),
          PrimmSubtask(PrimmAnswer.Checked(Seq("2", "Zwei", "zwei", "Zwei mal", "zwei mal", "Zwei Mal", "zwei Mal", "2x", "2 mal", "2 Mal"), explained = true),
            phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("fourRatings",
            "assert zeugnis_bewertung([1]) == \"🥳\"\nassert zeugnis_bewertung([2, 3]) == \"🤓\"\nassert zeugnis_bewertung([3, 4]) == \"😐\"\nassert zeugnis_bewertung([5]) == \"😭\""))),
            phrasing = false, hints = 5),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("validGrades",
            "assert zeugnis_bewertung([2, 2, 9]) == \"🥳\"\nassert zeugnis_bewertung([5, 0, 0]) == \"😭\""))), phrasing = false, hints = 5))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("ausgaben_bewerten"), PrimmCheck.Passes("budget",
            "assert ausgaben_bewerten([5, 10, 3]) == \"Budget eingehalten\"\nassert ausgaben_bewerten([10, 15]) == \"Budget überschritten\"\n" +
              "assert ausgaben_bewerten([30, 20]) == \"Budget stark überschritten\""))), phrasing = false, hints = 4)))))
    })
}
