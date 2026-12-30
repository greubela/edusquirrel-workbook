package it.evadid.workbook.content.wip

import it.evadid.workbook.content.wip.CreatePrimmPythonWorkbook.*

/** The structure of the PRIMM Python course: each worksheet's program and tasks, with the checks of its programming
  * tasks; the texts stand in the language map `primmPythonWorkbook` under the keys [[CreatePrimmPythonWorkbook]] derives.
  */
object PrimmPythonCourse {
  /** The U4's stops, from Innsbrucker Platz to Nollendorfplatz (listen, task 4), and with the renamed stop. */
  private val u4 = Seq("Innsbrucker Platz", "Rathaus Schöneberg", "Bayerischer Platz", "Viktoria-Luise-Platz", "Nollendorfplatz")
  private val renamed = u4.updated(1, "Rathaus Partyberg")

  val sheets: Seq[PrimmSheet] = Seq(
    {
      val program = "a = 5\nb = 7\nc = a + b\nprint(c)\n"
      PrimmSheet("einstieg", program, helpers = 3, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(2), Set(0, 1, 2, 3)), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("42"), explained = true), phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 4, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Variablen", "variable", "Variable", "variablen"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Prints("difference", "5"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Prints("product", "50"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Prints("quotient", "7.0"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("swapped", "assert zahl1 == 5 and zahl2 == 10"))), phrasing = false, hints = 0, todos = Seq())))))
    },
    {
      val program = "from turtle import *\n\npencolor(\"red\")\nforward(100)\nright(90)\npencolor(\"blue\")\nforward(100)\nright(90)\npencolor(\"green\")\nforward(100)\nright(90)\npencolor(\"yellow\")\nforward(100)\nright(90)\n"
      PrimmSheet("turtleEinstieg", program, helpers = 4, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("Farbe", "Farbname", "Farbcode", "eine Farbe", "ein Farbname", "ein Farbcode", "Farbwert", "ein Farbwert"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Zahl", "Pixel", "eine Zahl", "ein Pixelwert", "Pixelwert"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Zahl", "Pixel", "eine Zahl", "eine Gradzahl", "Gradzahl", "Grad", "Winkel", "eine Winkelzahl", "Winkelzahl", "einen Winkel"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(100, Seq("red", "green", "blue")))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(50, Seq("red", "orange", "yellow", "green", "blue", "violet")))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.polygon(75, Seq("red", "orange", "yellow", "green", "blue", "indigo", "violet", "pink")))), phrasing = false, hints = 0, todos = Seq())))))
    },
    {
      val program = "from turtle import *\n\npencolor(\"blue\")\n\nlaenge = 5\nwhile laenge < 200:\n    forward(laenge)\n    right(90)\n    laenge = laenge + 2\n"
      PrimmSheet("turtleWhile", program, helpers = 7, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Choice(6, Seq(2), Set(0, 1, 2, 3, 4, 5)), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("Variable", "eine Variable", "variable"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Schleife", "eine Schleife", "loop", "While-Schleife", "eine While-Schleife", "While", "while", "while-Schleife", "while-schleife"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("kleiner als", "<", "kleiner"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 3, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq(), image = true)))))
    },
    {
      val program = "from turtle import *\n\npencolor(\"red\")\npensize(3)\n\nfor i in range(10):\n    left(90)\n    forward(15)\n    write(i)\n    right(90)\n    forward(15)\n"
      PrimmSheet("turtleFor", program, helpers = 7, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("10", "zehn", "Zehn", "10 mal", "zehn mal", "10x", "10x mal", "10 Mal", "zehn Mal", "Zehn Mal", "Zehn mal", "Zehnmal", "10-mal", "zehn-mal"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("Farbe", "eine Farbe", "color", "farbe", "eine farbe", "Eine Farbe", "Eine farbe", "Name einer Farbe", "Farbname", "ein Farbname", "Hexadezimalcode", "ein Hexadezimalcode", "Farbcode", "ein Farbcode"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Schleife", "eine Schleife", "loop", "For-Schleife", "eine For-Schleife", "for", "For", "for-Schleife", "For-schleife"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("0", "null"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("9", "neun"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws(program.replace("range(10)", "range(2)")))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("from turtle import *\n\npencolor(\"blue\")\npensize(2)\nfor i in range(4):\n    forward(100)\n    right(90)\n"), PrimmCheck.UsesLoop)), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Draws("from turtle import *\n\npencolor(\"magenta\")\nfor laenge in range(10, 221, 10):\n    forward(laenge)\n    right(90)\n"), PrimmCheck.UsesLoop)), phrasing = false, hints = 0, todos = Seq(), image = true)))))
    },
    {
      val program = "from turtle import *\npenup()\ngoto(-200, -200)\npensize(5)\npendown()\n\nfor i in range(10):\n    if i % 2 == 0:\n        pencolor(\"red\")\n    else:\n        pencolor(\"green\")\n\n    forward(40)\n    left(90)\n    forward(40)\n    right(90)\n"
      PrimmSheet("turtleVerzweigungen", program, helpers = 5, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("10", "zehn", "Zehn", "10 mal", "zehn mal", "10x", "10x mal", "10 Mal", "zehn Mal", "Zehn Mal", "Zehn mal", "Zehnmal", "10-mal", "zehn-mal"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Choice(4, Seq(2), Set(0, 1, 2, 3)), phrasing = false, hints = 3, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Koordinaten", "Position", "x- und y-Wert", "Zahlen", "Zahlenwerte", "Zahlenwerte für x und y", "Zahlenwerte für die Position", "Positionswerte", "Koordinatenwerte", "X- und Y-Koordinaten", "X- und Y-Wert"), explained = true), phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Bedingung", "if-Anweisung", "Bedingte Anweisung", "Bedingte Anweisung", "bedingung", "If-Anweisung", "bedingte Anweisung"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("modulo", "Modulo", "Modulus", "modulus", "Restwert", "Restwertoperator"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code("from turtle import *\n\nfor i in range(4):\n    # Fügen Sie hier Ihre Bedingung ein\n    \n    forward(100)\n    right(90)\n"), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq(), image = true))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code("from turtle import *\nfrom random import *\npenup()\nspeed(1000)\n\nfor i in range(100):\n    x = randint(-300, 300)\n    y = randint(-300, 300)\n    goto(x, y)\n\n    #...\n"), phrasing = false, hints = 0, todos = Seq(), image = true),
          PrimmSubtask(PrimmAnswer.Code("from turtle import *\n\nfor i in range(-200, 200, 20):\n    for j in range(-200, 200, 20):\n        goto(i, j)\n        #Fügen Sie hier Ihre Bedingung ein\n        pendown()\n        dot(15)\n        penup()\n"), phrasing = false, hints = 0, todos = Seq(), image = true)))))
    },
    {
      val program = "a = \"Montag\"\nif a == \"Samstag\" or a == \"Sonntag\":\n    print(\"Wochenende!\")\nelif a == \"Freitag\":\n    print(\"Fast Wochenende!\")\nelse:\n    print(\"Noch ein Arbeitstag.\")\n"
      PrimmSheet("verzweigungen", program, helpers = 5, notes = Seq("inputNote"), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Choice(3, Seq(1), Set(0, 1, 2)), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("input", "input()"), explained = true), phrasing = false, hints = 1, todos = Seq("todoInput")),
          PrimmSubtask(PrimmAnswer.Checked(Seq("or", "Or"), explained = false), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("and", "And"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("elif", "Elif", "else if", "Else if"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("print", "print()"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 1, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 3, todos = Seq()))),
        PrimmTask(description = false, helpers = 1, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq("todoInput")),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq("todoInput")),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq("todoInput")),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq("todoInput"))))))
    },
    {
      val program = "def berechne_preis(getraenk, menge):\n    if getraenk == \"wasser\":\n        preis = 1.00\n    elif getraenk == \"saft\":\n        preis = 1.50\n    elif getraenk == \"cola\":\n        preis = 2.00\n    else:\n        preis = 0\n\n    return preis * menge\n\nprint(berechne_preis(\"wasser\", 2))\nprint(berechne_preis(\"saft\", 1))\nprint(berechne_preis(\"cola\", 3))\n"
      PrimmSheet("funktionen", program, helpers = 2, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("4.5", "4,5", "4.50", "4,50"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("def"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("Argumente", "Argument", "Parameter", "Parameterwerte"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq("return"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = true, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Passes("negativeAmount", "assert berechne_preis(\"wasser\", -2) == 0\nassert berechne_preis(\"saft\", 2) == 3"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("zeige_preis", "getraenk", "menge"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq("todoInput")))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.Defines("einzahlen", "betrag"), PrimmCheck.Defines("abheben", "betrag"), PrimmCheck.Defines("kontostand_anzeigen"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(
            PrimmCheck.Defines("celsius_to_fahrenheit", "celsius"), PrimmCheck.Defines("fahrenheit_to_celsius", "fahrenheit"),
            PrimmCheck.Defines("km_to_m", "kilometer"), PrimmCheck.Defines("m_to_km", "meter"),
            PrimmCheck.Passes("conversions", "assert abs(celsius_to_fahrenheit(100) - 212) < 1e-9 and abs(celsius_to_fahrenheit(0) - 32) < 1e-9\n" +
              "assert abs(fahrenheit_to_celsius(212) - 100) < 1e-9\nassert abs(km_to_m(2) - 2000) < 1e-9 and abs(m_to_km(1500) - 1.5) < 1e-9"))), phrasing = false, hints = 0, todos = Seq())))))
    },
    {
      val program = "reservierungen = [24, 30, 28, 32, 26]\n\nprint(reservierungen[0])\n\nprint(reservierungen[2:])\n\nreservierungen.insert(3, 18)\nprint(reservierungen)\n\nreservierungen.remove(32)\nprint(reservierungen)\n\nreservierungen.append(29)\nprint(reservierungen[-1])\n\nreservierungen.pop()\nprint(reservierungen)\n"
      PrimmSheet("listen", program, helpers = 7, notes = Seq(), Seq(
        PrimmTask(description = true, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("24"), explained = true), phrasing = false, hints = 3, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Instruction(runsProgram = true), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 0, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Checked(Seq("[]", "eckige klammern", "eckige klammer", "eckige Klammern", "eckige Klammer", "Eckige Klammern", "Eckige Klammer", "[", "]", "[ ]"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Checked(Seq(",", "Komma", "komma"), explained = true), phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 2, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4 :+ "Wittenbergplatz"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4.filterNot(_ == "Viktoria-Luise-Platz") :+ "Wittenbergplatz"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(u4.filterNot(_ == "Viktoria-Luise-Platz")))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(renamed.filterNot(_ == "Viktoria-Luise-Platz")))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.holdsStops(renamed))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Text, phrasing = false, hints = 1, todos = Seq()))),
        PrimmTask(description = false, helpers = 0, Seq(
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.printsOfList("listSum", "builtins.sum(values)"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program, Seq(PrimmCheck.printsOfList("listProduct", "__import__(\"math\").prod(values)"))), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq()),
          PrimmSubtask(PrimmAnswer.Code(program), phrasing = false, hints = 0, todos = Seq())))))
    })
}
