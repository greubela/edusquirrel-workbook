package it.evadid.homepage.webElements.editor.code.snap

/** What a student may do in the mounted Snap editor besides dragging blocks. Menu entries nothing allowed names are
  * never shown; a menu left empty does not open.
  */
final case class SnapInteractions(menuEntries: Set[SnapMenuEntry], features: Set[SnapFeature]):
  def allows(feature: SnapFeature): Boolean = features(feature)

  /** Esc only stops scripts and is always allowed; a key no feature names starts "when key pressed" scripts. */
  def allowsKey(key: String): Boolean =
    key == "esc" || SnapFeature.values.find(_.keys.contains(key)).fold(allows(SnapFeature.RunScripts))(allows)

  /** The `items` of a Snap menu that remain shown: allowed entries, separated by lines only between them. */
  def shownMenuItems[A](items: Seq[A], view: A => SnapMenuItem, localize: String => String): Seq[A] =
    val allowed = items.filter(item => view(item) match
      case SnapMenuItem.Line => true
      case entry: SnapMenuItem.Entry =>
        menuEntries.exists(_.names(entry, localize)) || features.exists(_.names(entry, localize)))
    allowed.foldLeft(Vector.empty[A]) { (kept, item) =>
      if view(item) == SnapMenuItem.Line && kept.lastOption.forall(view(_) == SnapMenuItem.Line) then kept
      else kept :+ item
    }.reverse.dropWhile(view(_) == SnapMenuItem.Line).reverse

object SnapInteractions:
  /** Building the program from blocks; running, exporting, showing code and project files stay closed. */
  val Building: SnapInteractions = SnapInteractions(
    menuEntries = Set(
      SnapMenuEntry.Duplicate, SnapMenuEntry.DuplicateThisBlock, SnapMenuEntry.Extract, SnapMenuEntry.Delete,
      SnapMenuEntry.RenameVariable, SnapMenuEntry.ScriptVariableSlots, SnapMenuEntry.InputSlots,
      SnapMenuEntry.DuplicateBlockDefinition, SnapMenuEntry.DeleteBlockDefinition, SnapMenuEntry.MakeBlock,
      SnapMenuEntry.CleanUp),
    features = Set(SnapFeature.BlockSearch, SnapFeature.UndoRedo, SnapFeature.KeyboardEntry))

  /** Every interaction named here; menu entries Snap offers beyond them stay hidden. */
  val All: SnapInteractions = SnapInteractions(SnapMenuEntry.values.toSet, SnapFeature.values.toSet)

/** A Snap menu item as the filter sees it: a separator, or an entry with its shown text (absent for a picture) and
  * Snap's untranslated hint.
  */
enum SnapMenuItem:
  case Line
  case Entry(text: Option[String], hint: Option[String])

/** Something Snap's menus show, recognised by Snap's English label keys (translated as Snap shows them, `...` also
  * appended to the translated key) or, for a picture entry, by its hint.
  */
sealed trait SnapMenuNames:
  def labels: Seq[String]

  def hints: Seq[String]

  def names(entry: SnapMenuItem.Entry, localize: String => String): Boolean =
    entry.text.exists(text => labels.exists(key => text == localize(key) ||
      (key.endsWith("...") && text == localize(key.stripSuffix("...")) + "..."))) ||
      entry.hint.exists(hints.contains)

/** Entries of Snap's right-click menus on blocks, comments, input slots, the scripts area and the palette. */
enum SnapMenuEntry(val labels: Seq[String], val hints: Seq[String] = Nil) extends SnapMenuNames:
  /** Copies a block with the blocks below it, or a comment. */
  case Duplicate extends SnapMenuEntry(Seq("duplicate"))
  /** Snap shows this entry as a picture of the block. */
  case DuplicateThisBlock extends SnapMenuEntry(Nil, Seq("only duplicate this block"))
  case Extract extends SnapMenuEntry(Seq("extract"))
  /** Deletes a block, a comment or a variable in the palette. */
  case Delete extends SnapMenuEntry(Seq("delete"))
  /** Recognised by its hints: German Snap shows "rename..." and [[Relabel]]'s "relabel..." both as "Umbenennen...". */
  case RenameVariable extends SnapMenuEntry(Nil, Seq("rename only\nthis reporter", "rename all blocks that\naccess this variable"))
  case ScriptVariableSlots extends SnapMenuEntry(Seq("insert a variable", "delete variable"))
  case InputSlots extends SnapMenuEntry(Seq("insert a slot", "delete slot"))
  /** Snap also offers this on its own blocks, where it opens an editor that redefines them. */
  case EditBlockDefinition extends SnapMenuEntry(Seq("edit..."))
  case DuplicateBlockDefinition extends SnapMenuEntry(Seq("duplicate block definition..."))
  case DeleteBlockDefinition extends SnapMenuEntry(Seq("delete block definition..."))
  case MakeBlock extends SnapMenuEntry(Seq("make a block..."))
  case CleanUp extends SnapMenuEntry(Seq("clean up"))
  case Help extends SnapMenuEntry(Seq("help..."))
  /** Swaps a block for a related one, which may be missing from the exercise's palette. */
  case Relabel extends SnapMenuEntry(Seq("relabel..."))
  case AddComment extends SnapMenuEntry(Seq("add comment"))
  case Ringify extends SnapMenuEntry(Seq("ringify", "unringify"))
  case Compile extends SnapMenuEntry(Seq("compile", "uncompile"))
  case Pictures extends SnapMenuEntry(Seq("script pic...", "scripts pic...", "comment pic..."))
  case Export extends SnapMenuEntry(Seq("export script", "export...", "export block definition..."))
  case ShowCode extends SnapMenuEntry(Seq("Lisp code...", "code...", "header mapping...", "code mapping...",
    "code list mapping...", "code item mapping...", "code delimiter mapping...", "code number mapping...",
    "code string mapping...", "code true mapping...", "code false mapping..."))
  case MessageUsers extends SnapMenuEntry(Seq("senders...", "receivers..."))
  case HideBlocks extends SnapMenuEntry(Seq("hide blocks..."))
  case Categories extends SnapMenuEntry(Seq("make a category...", "delete a category..."))
  case Inheritance extends SnapMenuEntry(Seq("inherited"))
  case TransientVariable extends SnapMenuEntry(Seq("transient"))

/** Features reachable by clicks, keys and menu entries. Each names its menu entries and the keys (as Snap's stage
  * names them) that reach it; [[SnapInteractionGuard]] also closes its other entry points.
  */
enum SnapFeature(val labels: Seq[String], val keys: Seq[String]) extends SnapMenuNames:
  def hints: Seq[String] = Nil

  /** Finding palette blocks by typing. */
  case BlockSearch extends SnapFeature(Seq("find blocks..."), Seq("ctrl f"))
  case UndoRedo extends SnapFeature(Seq("undrop", "redrop", "clear undrop queue"), Seq("ctrl z", "ctrl shift z", "ctrl y"))
  /** Snap's own undo and redo arrows in the scripts area; Eva's history (Back) takes their place. */
  case UndoArrows extends SnapFeature(Nil, Nil)
  /** Building scripts with the keyboard (shift-click, shift-enter, the keyboard button). */
  case KeyboardEntry extends SnapFeature(Nil, Seq("shift enter"))
  /** Running scripts in the editor: clicking a script, ctrl-enter, "when key pressed" scripts and result pictures.
    * Eva's own run panel is not affected.
    */
  case RunScripts extends SnapFeature(Seq("result pic..."), Seq("ctrl enter"))
  /** Snap's new/open/save shortcuts. */
  case ProjectFiles extends SnapFeature(Nil, Seq("ctrl n", "ctrl o", "ctrl s", "ctrl shift s"))
