package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.content.wip.CreatePrimmPythonWorkbook.*

/** The structure of Max's PRIMM course: each worksheet's program and tasks, with the checks of its programming tasks;
  * the texts stand in the language map `primmPythonWorkbook` under the keys [[CreatePrimmPythonWorkbook]] derives.
  */
object PrimmPythonCourse {
  /** The U4's stops, from Innsbrucker Platz to Nollendorfplatz (listen, task 4), and with the renamed stop. */
  private val u4 = Seq("Innsbrucker Platz", "Rathaus Schöneberg", "Bayerischer Platz", "Viktoria-Luise-Platz", "Nollendorfplatz")
  private val renamed = u4.updated(1, "Rathaus Partyberg")

  val sheets: Seq[PrimmSheet] = Seq(
    {
      val program = "a = 5\nb = 7\nc = a + b\nprint(c)\n"
      PrimmSheet("einstieg", program, helpers = 3, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(2), Set(0, 1, 2, 3)), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Number(42), phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 4),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Prints("difference", "5"))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Prints("product", "50"))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Prints("quotient", "7.0"))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("swapped", "assert zahl1 == 5 and zahl2 == 10"))), phrasing = false, hints = 2)))), programIntro = true)
    },
    {
      val program = "import turtle\n\nturtle.pencolor(\"red\")\nturtle.forward(100)\nturtle.right(90)\nturtle.pencolor(\"blue\")\nturtle.forward(100)\nturtle.right(90)\nturtle.pencolor(\"green\")\nturtle.forward(100)\nturtle.right(90)\nturtle.pencolor(\"yellow\")\nturtle.forward(100)\nturtle.right(90)\n"
      PrimmSheet("turtleEinstieg", program, helpers = 4, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.PredictedRun(), phrasing = true, hints = 2))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = false), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(100, Seq("yellow", "green", "blue", "red")))), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(100, Seq("red", "green", "blue")))), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(50, Seq("red", "orange", "yellow", "green", "blue", "violet")))), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(75, Seq("red", "orange", "yellow", "green", "blue", "indigo", "violet", "pink")))), phrasing = false, hints = 1)))))
    },
    {
      val program = "import turtle\n\nturtle.pencolor(\"blue\")\n\nlaenge = 5\nwhile laenge < 200:\n    turtle.forward(laenge)\n    turtle.right(90)\n    laenge = laenge + 2\n"
      PrimmSheet("turtleWhile", program, helpers = 7, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Choice(6, Seq(2), Set(0, 1, 2, 3, 4, 5)), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.PredictedRun(), phrasing = true, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = false), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.numberTable(Seq(5, 7), Seq(7, 9), Seq(9, 11), Seq(199, 201)), phrasing = false, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("import turtle\n\nturtle.pencolor(\"blue\")\n\nlaenge = 199\nwhile laenge > 3:\n    turtle.forward(laenge)\n    turtle.right(90)\n    laenge = laenge - 2\n"))), phrasing = false, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("right(90)", "right(120)").replace("+ 2", "+ 10")))), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("right(90)", "right(60)")))), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code("import turtle\n\n", Seq(PrimmCheck.Draws("import turtle\n\nwinkel = 0\nwhile winkel < 360:\n    turtle.forward(5)\n    turtle.right(5)\n    winkel = winkel + 5\n"), PrimmCheck.UsesLoop)), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code("import turtle\n\n", Seq(PrimmCheck.Draws("import turtle\n\nturtle.pencolor(\"magenta\")\n\nlaenge = 300\nwhile laenge >= 10:\n    for i in range(3):\n        turtle.forward(laenge)\n        turtle.right(120)\n    turtle.right(10)\n    laenge = laenge - 10\n"))), phrasing = false, hints = 3)))))
    },
    {
      val program = "import turtle\n\nturtle.pencolor(\"red\")\nturtle.pensize(3)\n\nfor i in range(10):\n    turtle.left(90)\n    turtle.forward(15)\n    turtle.write(i)\n    turtle.right(90)\n    turtle.forward(15)\n"
      PrimmSheet("turtleFor", program, helpers = 7, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Number(10), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.PredictedRun(), phrasing = true, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = false), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Number(0), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Number(9), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.numberTable(Seq(0, 1), Seq(1, 2), Seq(2, 3), Seq(9, 10)), phrasing = false, hints = 2))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("range(10)", "range(2)")))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("import turtle\n\nturtle.pencolor(\"red\")\nturtle.pensize(3)\n\nfor i in range(10):\n    turtle.forward(15)\n    turtle.write(i)\n    turtle.right(90)\n    turtle.forward(15)\n    turtle.left(90)\n"))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("import turtle\n\nturtle.pencolor(\"blue\")\nturtle.pensize(2)\nfor i in range(4):\n    turtle.forward(100)\n    turtle.right(90)\n"), PrimmCheck.UsesLoop)), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("import turtle\n\nturtle.pencolor(\"magenta\")\nfor laenge in range(10, 220, 10):\n    turtle.forward(laenge)\n    turtle.right(90)\n"), PrimmCheck.UsesLoop)), phrasing = false, hints = 5)))))
    },
    {
      val program = "import turtle\nturtle.penup()\nturtle.goto(-200, -200)\nturtle.pensize(5)\nturtle.pendown()\n\nfor i in range(10):\n    if i % 2 == 0:\n        turtle.pencolor(\"red\")\n    else:\n        turtle.pencolor(\"green\")\n\n    turtle.forward(40)\n    turtle.left(90)\n    turtle.forward(40)\n    turtle.right(90)\n"
      PrimmSheet("turtleVerzweigungen", program, helpers = 5, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.PredictedRun(Seq(program.replace("i % 2 == 0", "i < 5"), program, program.replace("i % 2 == 0", "i < 10"))), phrasing = false, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = false), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Number(10), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(2), Set(0, 1, 2, 3)), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("i % 2 == 0", "i % 3 == 0")))), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("i % 2 == 0", "i < 5")))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("i % 2 == 0", "i % 2 != 0")))), phrasing = false, hints = 5),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("i % 2 == 0", "i % 2 == 0 and i % 3 == 0")))), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("    else:\n", "    elif i % 3 == 0:\n        turtle.pencolor(\"blue\")\n    else:\n")))), phrasing = false, hints = 4))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code("import turtle\n\nfor i in range(4):\n    # Füge hier deine Bedingung ein\n    \n    turtle.forward(100)\n    turtle.right(90)\n", Seq(PrimmCheck.Draws("import turtle\n\nfor i in range(4):\n    if i % 2 == 0:\n        turtle.pencolor(\"green\")\n    else:\n        turtle.pencolor(\"red\")\n    turtle.forward(100)\n    turtle.right(90)\n"))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("import turtle\n\nfor laenge in range(10, 200, 5):\n    if laenge < 100:\n        turtle.pencolor(\"blue\")\n    else:\n        turtle.pencolor(\"orange\")\n    turtle.forward(laenge)\n    turtle.right(90)\n"))), phrasing = false, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code("import turtle\nfrom random import *\nturtle.penup()\nturtle.speed(1000)\n\nfor i in range(100):\n    x = randint(-300, 300)\n    y = randint(-300, 300)\n    turtle.goto(x, y)\n\n    #...\n"), phrasing = false, hints = 0, image = true),
          PrimmSubtask(PrimmAnswer.Code("import turtle\n\nturtle.penup()\nfor i in range(-150, 200, 50):\n    for j in range(-150, 200, 50):\n        turtle.goto(i, j)\n        #Füge hier deine Bedingung ein\n        turtle.dot(30)\n", Seq(PrimmCheck.Draws("import turtle\n\nturtle.penup()\nfor i in range(-150, 200, 50):\n    for j in range(-150, 200, 50):\n        turtle.goto(i, j)\n        if i > j:\n            turtle.pencolor(\"red\")\n        else:\n            turtle.pencolor(\"green\")\n        turtle.dot(30)\n"))), phrasing = false, hints = 1)))))
    },
    {
      val program = "a = input(\"Gib hier einen Wochentag ein:\")\nif a == \"Samstag\" or a == \"Sonntag\":\n    print(\"Wochenende!\")\nelif a == \"Freitag\":\n    print(\"Fast Wochenende!\")\nelse:\n    print(\"Noch ein Arbeitstag.\")\n"
      PrimmSheet("verzweigungen", program, helpers = 5, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Choice(3, Seq(1), Set(0, 1, 2)), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Reads("weekdays",
            "assert len({run_program(lines=[day])[\"output\"] for day in\n" +
              "    [\"Montag\", \"Dienstag\", \"Mittwoch\", \"Donnerstag\", \"Freitag\", \"Samstag\", \"Sonntag\"]}) == 7")), lines = Seq("Montag")), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3))),
        PrimmTask(description = false, helpers = 1, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Reads("grades",
            "assert \"sehr gut\" in run_program(lines=[\"15\"])[\"output\"].lower()\n" +
              "assert \"befriedigend\" in run_program(lines=[\"8\"])[\"output\"].lower()\n" +
              "assert \"mangelhaft\" in run_program(lines=[\"2\"])[\"output\"].lower()")), lines = Seq("8", "16", "exit")), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, lines = Seq("8", "16", "exit")), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Code(program, lines = Seq("8", "16", "exit")), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, lines = Seq("60", "45")), phrasing = false, hints = 1)))), lines = Seq("Freitag"))
    },
    {
      val program = "def berechne_preis(getraenk, menge):\n    if getraenk == \"wasser\":\n        preis = 1.00\n    elif getraenk == \"saft\":\n        preis = 1.50\n    elif getraenk == \"cola\":\n        preis = 2.00\n    else:\n        preis = 0\n\n    return preis * menge\n\nprint(berechne_preis(\"wasser\", 2))\nprint(berechne_preis(\"saft\", 1))\nprint(berechne_preis(\"cola\", 3))\n"
      PrimmSheet("funktionen", program, helpers = 2, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Number(4.5), phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("negativeAmount", "assert berechne_preis(\"wasser\", -2) == 0\nassert berechne_preis(\"saft\", 2) == 3"))), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("zeige_preis", "getraenk", "menge"))), phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 3))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("einzahlen", "betrag"), PrimmCheck.Defines("abheben", "betrag"), PrimmCheck.Defines("kontostand_anzeigen"))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(
            PrimmCheck.Defines("celsius_to_fahrenheit", "celsius"), PrimmCheck.Defines("fahrenheit_to_celsius", "fahrenheit"),
            PrimmCheck.Defines("km_to_m", "kilometer"), PrimmCheck.Defines("m_to_km", "meter"),
            PrimmCheck.Passes("conversions", "assert abs(celsius_to_fahrenheit(100) - 212) < 1e-9 and abs(celsius_to_fahrenheit(0) - 32) < 1e-9\n" +
              "assert abs(fahrenheit_to_celsius(212) - 100) < 1e-9\nassert abs(km_to_m(2) - 2000) < 1e-9 and abs(m_to_km(1500) - 1.5) < 1e-9"))), phrasing = false, hints = 0)))))
    },
    {
      val program = "reservierungen = [24, 30, 28, 32, 26]\n\nprint(reservierungen[0])\n\nprint(reservierungen[2:])\n\nreservierungen.insert(3, 18)\nprint(reservierungen)\n\nreservierungen.remove(32)\nprint(reservierungen)\n\nreservierungen.append(29)\nprint(reservierungen[-1])\n\nreservierungen.pop()\nprint(reservierungen)\n"
      PrimmSheet("listen", program, helpers = 7, Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Number(24), phrasing = false, hints = 3),
          PrimmSubtask(PrimmAnswer.Table(Seq(PrimmAnswer.printedList(28, 32, 26), PrimmAnswer.printedList(24, 30, 28, 18, 32, 26),
            PrimmAnswer.printedList(24, 30, 28, 18, 26), AcceptedAnswer.spellings("29"), PrimmAnswer.printedList(24, 30, 28, 18, 26)).map(Seq(_))),
            phrasing = false, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, sharedHints = comparePrediction))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Short, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4 :+ "Wittenbergplatz"))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4.filterNot(_ == "Viktoria-Luise-Platz") :+ "Wittenbergplatz"))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4.filterNot(_ == "Viktoria-Luise-Platz")))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(renamed.filterNot(_ == "Viktoria-Luise-Platz")))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(renamed))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.printsOfList("listSum", "builtins.sum(values)"))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.printsOfList("listProduct", "__import__(\"math\").prod(values)"))), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 3)))))
    })
}
