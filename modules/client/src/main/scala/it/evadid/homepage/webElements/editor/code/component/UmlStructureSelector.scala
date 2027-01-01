package it.evadid.homepage.webElements.editor.code.component

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.{Owner, Subscription}
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.homepage.webElements.basic.ElementSize
import org.scalajs.dom
import scala.scalajs.js
import java.util.UUID
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.program.ProgramRunState
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.uml.*
import it.evadid.vm.conversion.layer.StructurePath

/** A language-independent UML model rendered as class boxes: name, attributes and functions.
  * It shows the `selection` it is given and reports clicks to `choose`; the owner decides what is selected.
  * Only the program's own classes are clickable and get the `classFooter`. Library classes are read-only boxes under a
  * stereotype, listing what the program uses (`unused`); the `unknown` classes (used, but defined nowhere) follow in their own style, marked pending while the
  * analysis that finds them runs, and their implied members are marked. Private
  * members, attributes and methods alike, are listed only while `showPrivateMembers` holds. Every class can collapse
  * to its title without changing selection. While not `editable` (e.g. while the source has unfinished brackets), the
  * entries cannot be chosen. A function's row ends in its buttons, at the right of its box: with `resets`, one
  * resetting the function to the exercise's template where it differs, and with `mainFlags`, a main method's green flag
  * running it, also then, as far as what running executes can run.
  */
case class UmlStructureSelector(diagram: Signal[UmlClassDiagram],
    selection: Signal[Option[UmlEntityKey]],
    choose: Observer[UmlEntityKey],
    classFooter: UmlClass => Modifier[HtmlElement] = _ => emptyMod,
    trailing: Modifier[HtmlElement] = emptyMod,
    showPrivateMembers: Signal[Boolean] = Val(true),
    labels: UmlStructureSelector.OriginLabels,

    /** Notes on entries, shown as a warning sign whose title holds them (e.g. what switching languages changes). */
    notes: Signal[Map[UmlEntityKey, Seq[String]]] = Val(Map.empty),

    /** Information on entries, no warning: only their accessible description holds it (the editors' gutters show it,
      * which assistive technology does not read), e.g. the shared built-ins their code means.
      */
    information: Signal[Map[UmlEntityKey, Seq[String]]] = Val(Map.empty),
    unknown: Signal[UmlStructureSelector.Unknown] = Val(UmlStructureSelector.Unknown.none),
    editable: Signal[Boolean] = Val(true),
    mainFlags: Option[UmlStructureSelector.MainFlags] = None,
    resets: Option[UmlStructureSelector.Resets] = None,

    /** What the program uses of its libraries, whose boxes list only that until the user opens them; without it, all. */
    unused: Option[UmlStructureSelector.Unused] = None,

    /** What a click or right click on a program class opens its menu with (the live mode), instead of choosing entries. */
    menu: Option[Observer[(UmlClass, dom.MouseEvent)]] = None) extends HtmlAppElement {

  import UmlRelationLayout.*

  private val root = Var(Option.empty[dom.Element])
  private val boxes = Var(Map.empty[String, Box])
  private val markerId = s"uml-${UUID.randomUUID()}"

  /** Box positions in the row's content coordinates, which the arrows share however far the row is scrolled. An
    * unknown box of a name the diagram also has (`turtle.spin` next to the library `turtle`) does not move its arrows.
    */
  private def measure(): Unit = root.now().foreach { parent =>
    val viewport = parent.getBoundingClientRect()
    val originLeft = viewport.left + parent.clientLeft - parent.scrollLeft
    val originTop = viewport.top + parent.clientTop - parent.scrollTop
    val nodes = parent.querySelectorAll(".uml-class")
    val next = (0 until nodes.length).map { index =>
      val node = nodes(index).asInstanceOf[dom.Element]
      val rect = node.getBoundingClientRect()
      node.getAttribute("data-uml-class") -> Box(rect.left - originLeft, rect.top - originTop, rect.width, rect.height)
    }.distinctBy(_._1).toMap
    if next != boxes.now() then boxes.set(next)
  }

  private def watch(node: dom.Element, owner: Owner): Unit = {
    ElementSize.observe(owner, node)(() => measure())
    measure()
  }

  private def relationships: SvgElement = svg.svg(svg.cls := "uml-relationships",
    svg.defs(
      svg.marker(svg.idAttr := s"$markerId-triangle", svg.viewBox := "0 0 12 12", svg.refX := "12", svg.refY := "6",
        svg.markerWidth := "12", svg.markerHeight := "12", svg.orient := "auto",
        svg.path(svg.d := "M 0 0 L 12 6 L 0 12 Z", svg.cls := "uml-relation-head uml-relation-head--hollow")),
      svg.marker(svg.idAttr := s"$markerId-open", svg.viewBox := "0 0 12 12", svg.refX := "12", svg.refY := "6",
        svg.markerWidth := "12", svg.markerHeight := "12", svg.orient := "auto",
        svg.path(svg.d := "M 0 1 L 12 6 L 0 11", svg.cls := "uml-relation-head"))),
    svg.g(children <-- diagram.combineWith(boxes.signal).map { (model, measured) =>
      model.relations.flatMap { relation =>
        for {
          from <- measured.get(relation.from)
          to <- measured.get(relation.to)
          arrow <- route(relation, from, to)
        } yield {
          val head = relation.kind match {
            case UmlRelation.Kind.Inheritance | UmlRelation.Kind.Realization => "triangle"
            case _ => "open"
          }
          svg.g(svg.cls := s"uml-relation uml-relation--${relation.kind.toString.toLowerCase}",
            svg.path(svg.d := arrow.path, svg.markerEnd := s"url(#$markerId-$head)"),
            Option.when(relation.kind == UmlRelation.Kind.Association)(svg.text(
              svg.x := arrow.labelX.toString, svg.y := arrow.labelY.toString,
              relation.role.getOrElse("") + (if relation.many then " *" else ""))))
        }
      }
    }))

  override def getDomElement(): Element = div(
    cls := "uml-structure-selector",
    onMountCallback { context => root.set(Some(context.thisNode.ref)); watch(context.thisNode.ref, context.owner) },
    onUnmountCallback(_ => {
      root.set(None);
      boxes.set(Map.empty)
    }),
    relationships,
    // A class whose origin changes (an edited library copy becomes the program's own) gets a new box.
    children <-- diagram.map(_.classes).split(umlClass => (umlClass.name, umlClass.origin))((key, _, umlClass) =>
      renderClass(umlClass, key._2)),
    div(cls := "uml-unknown-classes",
      cls("uml-unknown-classes--pending") <-- unknown.map(_.pending),
      aria.busy <-- unknown.map(_.pending),
      children <-- unknown.map(_.diagram.classes).split(_.name)((_, _, umlClass) => renderClass(umlClass, UmlClassOrigin.Unknown))),
    trailing)

  private def renderClass(umlClass: Signal[UmlClass], origin: UmlClassOrigin): Element = {
    val texts = labels.of(origin)
    val collapsed = Var(false)
    val toggleLabel = collapsed.signal.flatMapSwitch(value => if value then labels.expandClass else labels.collapseClass)
    sectionTag(
      cls := "uml-class",
      cls("uml-class--collapsed") <-- collapsed.signal,
      dataAttr("uml-class") <-- umlClass.map(_.name),
      onMountCallback(context => watch(context.thisNode.ref, context.owner)),
      origin match {
        case UmlClassOrigin.Program(_) => emptyMod
        case UmlClassOrigin.Library(_) => cls := "uml-class--library"
        case UmlClassOrigin.Unknown => cls := "uml-class--unknown"
      },
      cls("uml-class--selected") <-- umlClass.map(_.key).combineWith(selection).map((key, chosen) => chosen.contains(key)),
      texts.fold(emptyMod)((_, hint) => title <-- hint),
      menu.filter(_ => origin.editable).fold(emptyMod)(open => Seq(
        onClick.compose(_.withCurrentValueOf(umlClass).map(_.swap)) --> open,
        onContextMenu.preventDefault.compose(_.withCurrentValueOf(umlClass).map(_.swap)) --> open)),
      div(cls := "uml-class__header",
        child.maybe <-- umlClass.map(value => Option.when(value.isInterface)(span(cls := "uml-class__stereotype", "«interface»"))),
        texts.fold(emptyMod)((name, _) => span(cls := "uml-class__stereotype",
          Option.when(origin == UmlClassOrigin.Unknown)(UiIcon.Warning.element), child.text <-- name.map(value => s"«$value»"))),
        div(cls := "uml-class__title",
          entry(origin, umlClass.map(_.key), umlClass.map(_.name), cls("uml-entry--abstract") <-- umlClass.map(_.isAbstract)),
          button(tpe := "button", cls := "uml-class__toggle",
            aria.expanded <-- collapsed.signal.map(value => !value),
            aria.label <-- toggleLabel.combineWith(umlClass.map(_.name)).map((action, name) => s"$action: $name"),
            title <-- toggleLabel,
            child.text <-- collapsed.signal.map(value => if value then "+" else "−"),
            onClick.stopPropagation --> (_ => collapsed.update(!_))))),
      unused.filter(_ => origin.ofLibraries.nonEmpty).fold(compartments(origin, umlClass, visible(umlClass.map(_.members))))(libraryMembers(origin, umlClass, _)),
      Option.when(origin.editable && menu.isEmpty)(child <-- umlClass.map(value => div(cls := "uml-class__actions", classFooter(value)))))
  }

  /** The attributes and functions of `umlClass` among `listed`. */
  private def compartments(origin: UmlClassOrigin, umlClass: Signal[UmlClass], listed: Signal[Seq[UmlMember]]): Modifier[HtmlElement] = {
    val shown = umlClass.combineWith(listed).map((box, members) => box.withMembers(_.filter(members.contains)))
    Seq(compartment(origin, "uml-class__attributes", shown.map(_.attributes)), compartment(origin, "uml-class__functions", shown.map(_.functions)))
  }

  /** A library's members as [[LibraryMembers]] lists them, and the row that shows or hides the unused ones, for all
    * boxes of the library.
    */
  private def libraryMembers(origin: UmlClassOrigin, umlClass: Signal[UmlClass], use: UmlStructureSelector.Unused): Modifier[HtmlElement] = {
    val opened = use.shown.signal.map(_.exists(origin.ofLibraries)).distinct
    val members = visible(umlClass.map(_.members)).combineWith(use.paths, opened).map(LibraryMembers.of(_, _, _)).distinct
    Seq(compartments(origin, umlClass, members.map(_.listed)),
      child.maybe <-- members.map(found => Option.when(found.canHide)(found.unused)).distinct.map(_.map(count =>
        button(tpe := "button", cls := "uml-class__unused",
          aria.expanded <-- opened,
          child.text <-- opened.flatMapSwitch(open => if open then labels.hideUnused else labels.showUnused(count)),
          onClick.stopPropagation.compose(_.sample(opened)) --> (open =>
            use.shown.update(libraries => if open then libraries -- origin.ofLibraries else libraries ++ origin.ofLibraries))))))
  }

  /** `members` without the private ones, unless they are shown. */
  private def visible(members: Signal[Seq[UmlMember]]): Signal[Seq[UmlMember]] =
    members.combineWith(showPrivateMembers).map((all, showPrivate) => if showPrivate then all else all.filterNot(_.visibility == UmlVisibility.Private))

  private def compartment(origin: UmlClassOrigin, className: String, members: Signal[Seq[UmlMember]]): Element = ul(
    cls := s"uml-class__compartment $className",
    children <-- members.split(member => (member.key, member.implied))((key, _, member) => li(cls := "uml-class__member",
      if key._2 then span(cls := "uml-entry uml-entry--readonly uml-entry--implied", title <-- labels.impliedHint, child.text <-- member.map(_.label))
      else entry(origin, member.map(_.key), member.map(_.label),
        cls("uml-entry--static") <-- member.map(_.isStatic),
        cls("uml-entry--abstract") <-- member.map(_.isAbstract)),
      if key._2 || !origin.editable then emptyMod else Seq(reset(member), mainFlag(member.map(_.path))))))

  /** A function's button resetting it to the exercise's template, while it differs from it: before a main's flag, at the
    * far right of its row. A click resets it without choosing the row; it waits while the entries do (`editable`).
    */
  private def reset(member: Signal[UmlMember]): Modifier[HtmlElement] = resets.fold(emptyMod) { found =>
    val named = member.map(value => value.key -> value.path.fold(value.name)(_.label))
    child.maybe <-- named.combineWith(found.entries).map((key, name, offered) => Option.when(offered(key))(key -> name)).distinct
      .map(_.map { (key, name) =>
        button(tpe := "button", cls := "uml-entry__reset", UiIcon.ResetFunction.element,
          disabled <-- editable.map(!_),
          title <-- labels.resetFunction, aria.label <-- labels.resetFunction.map(text => s"$text: $name"),
          onClick.stopPropagation --> (_ => found.reset.onNext(key)))
      })
  }

  /** A main method's green flag at the far right of its row, after the return type: a click runs that main without
    * choosing the row. Like Run, it follows the run state: it warns (sign, tooltip, description) while running changes
    * code, and is disabled while what running executes is analysed or cannot run (the reason its tooltip
    * and description).
    */
  private def mainFlag(path: Signal[Option[StructurePath]]): Modifier[HtmlElement] = mainFlags.fold(emptyMod) { flags =>
    val flagged = path.combineWith(flags.paths).map((at, mains) => at.filter(mains.contains)).distinct
    Seq(cls("uml-class__member--main") <-- flagged.map(_.isDefined),
      child.maybe <-- flagged.map(_.map { main =>
        // Named by its label, the flag holds its description itself and stays its row's last element.
        val run = ProgramRunState.entry(flags.state, labels.runMain, labelShown = false, "uml-entry__run-warning")
        button(tpe := "button", cls := "uml-entry__run", UiIcon.Flag.element, run.button, run.description,
          aria.label <-- labels.runMain.map(text => s"$text: ${main.label}"),
          onClick.stopPropagation --> (_ => flags.run.onNext(main)))
      }))
  }

  private def entry(origin: UmlClassOrigin, key: Signal[UmlEntityKey], label: Signal[String], modifiers: Modifier[HtmlElement]*): HtmlElement =
    if !origin.editable then span(cls := "uml-entry uml-entry--readonly", child.text <-- label, modifiers)
    else {
      val selected = key.combineWith(selection).map((entryKey, chosen) => chosen.contains(entryKey))
      val entryNotes = key.combineWith(notes).map((entryKey, all) => all.getOrElse(entryKey, Nil))
      val entryInformation = key.combineWith(information).map((entryKey, all) => all.getOrElse(entryKey, Nil))
      button(tpe := "button", cls := "uml-entry",
        disabled <-- editable.map(!_),
        cls("uml-entry--selected") <-- selected,
        aria.pressed <-- selected.map(_.toString),
        child.text <-- label,
        // The note describes the entry without renaming it: the sign is hidden from its accessible name.
        htmlAttr("aria-description", StringAsIsCodec) <-- entryNotes.combineWith(entryInformation)
          .map(_ ++ _).map(_.mkString("\n")),
        child.maybe <-- entryNotes.map(found => Option.when(found.nonEmpty)(span(cls := "uml-entry__note", aria.hidden := true,
          title := found.mkString("\n"), UiIcon.Warning.element))),
        modifiers,
        onClick.compose(_.sample(key)) --> choose)
    }
}

object UmlStructureSelector {
  /** The «unknown» boxes of what a program implies but nothing defines, apart from its own and its libraries' classes;
    * `pending` while the analysis that finds them runs, the boxes then being the last analysis's.
    */
  final case class Unknown(diagram: UmlClassDiagram, pending: Boolean)

  object Unknown {
    val none: Unknown = Unknown(UmlClassDiagram(Nil), pending = false)
  }

  /** The program's main methods by their definition's path ([[it.evadid.vm.conversion.MainEntry.path]]), whose rows
    * end in a green flag, what a flag's click runs, and whether what running executes can run, which the flags follow.
    */
  final case class MainFlags(paths: Signal[Set[StructurePath]], run: Observer[StructurePath],
      state: Signal[ProgramRunState.Shown] = Val(ProgramRunState.Shown.ready))

  /** The functions whose rows end in a button resetting them to the exercise's template, and what a click resets. */
  final case class Resets(entries: Signal[Set[UmlEntityKey]], reset: Observer[UmlEntityKey])

  /** The library members the program uses ([[UmlMember.isUsed]]), and the libraries whose unused members show too, which a library box's row changes. */
  final case class Unused(paths: Signal[Set[Seq[String]]], shown: Var[Set[BeDependency]])

  /** Stereotypes and hints of read-only boxes, the hint of implied members and the diagram's button labels, by
    * `ClassDiagram` entry of the interaction-editor map.
    */
  final class OriginLabels(text: LanguageMapContentId => Signal[String]) {
    /** The stereotype shown above a read-only class's name, and the hint explaining it. */
    def of(origin: UmlClassOrigin): Option[(Signal[String], Signal[String])] = origin match {
      case UmlClassOrigin.Program(_) => None
      case UmlClassOrigin.Library(_) =>
        Some(text(InteractionEditorLabel.ClassDiagram("LibraryClass")) -> text(InteractionEditorLabel.ClassDiagram("LibraryClassHint")))
      case UmlClassOrigin.Unknown =>
        Some(text(InteractionEditorLabel.ClassDiagram("UnknownClass")) -> text(InteractionEditorLabel.ClassDiagram("UnknownClassHint")))
    }

    def impliedHint: Signal[String] = text(InteractionEditorLabel.ClassDiagram("ImpliedMemberHint"))

    def expandClass: Signal[String] = text(InteractionEditorLabel.ClassDiagram("ExpandClass"))

    def collapseClass: Signal[String] = text(InteractionEditorLabel.ClassDiagram("CollapseClass"))

    /** The row of a library box that shows its `count` unused members. */
    def showUnused(count: Int): Signal[String] =
      text(InteractionEditorLabel.ClassDiagram("ShowUnused")).map(_.filledIn(Seq(count.toString)))

    /** The row that hides them again. */
    def hideUnused: Signal[String] = text(InteractionEditorLabel.ClassDiagram("HideUnused"))

    /** A main method's green flag. */
    def runMain: Signal[String] = text(InteractionEditorLabel.ClassDiagram("RunMain"))

    /** A function's button resetting it to the exercise's template. */
    def resetFunction: Signal[String] = text(InteractionEditorLabel.ClassDiagram("ResetFunction"))
  }
}
