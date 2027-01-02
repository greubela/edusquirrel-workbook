# Live mode

The live mode ([`LiveBench`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/live/LiveBench.scala),
[how it runs](../architecture/program-analysis-and-execution.md#live-mode)) follows **BlueJ**, which many teachers and
students know: classes on top, objects on a bench below, everything through their context menus.

1. **Classes** are the class diagram as the UML mode draws it. A click or right click on a class opens its menu: a new
   object, and its static methods (for the global code, the program's functions).
2. **Objects** are red rounded cards with the underlined UML title `abc: Konto`. A click or right click opens the
   menu: the own methods, the inherited ones under "inherited from Konto", then Inspect and Remove. A double click
   inspects. A card whose object another card already shows says so (`= abc`).
3. **Inspectors** stay open below the bench and follow every click. A field holding an object of the bench is an arrow
   that opens that object's inspector.
4. **The dialog** asks for a new object's name and one expression per parameter, and shows the line of code they make
   while it is typed. A `@dataclass`'s parameters are its fields (with
   options that change them, such as `field(…)` or `kw_only=True`, no object is offered); a class whose
   constructor comes from a library's base class is offered without parameters. An object's name can be typed as a parameter. A method without parameters and result runs at once.
5. **Beside them, the clicks as code**, so that the bench explains itself: the same lines typed below the program give
   the same objects. Undo takes the last line back, Restart all of them. A line that raises an error is shown with its
   error and not kept. After a change of the program, a line that no longer runs is named the same way; Undo and
   Restart take it back.
6. **Output** and, for a turtle program, the drawing below show the whole program's, not only the last click's. A
   returned value is printed there, or saved under a name given in the dialog and listed below the cards.

Unlike in BlueJ, the program itself runs first, so objects it creates are already on the bench. The menu opens away
from the nearer window edge and beside the card, so it never covers the card a double click means.
