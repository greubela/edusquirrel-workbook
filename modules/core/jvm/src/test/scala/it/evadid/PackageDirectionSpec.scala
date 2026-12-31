package it.evadid

import munit.FunSuite

import java.nio.file.{Files, Path}

/** Package dependencies point downwards only ([package structure](docs/architecture/package-structure.md)): every
  * mention of `it.evadid.<root>` in a code line of main code (imports and qualified names, not comments) counts as a
  * dependency of the file's root package. A root depends only on roots of a lower rank; roots of one rank (the engines,
  * the applications) depend on none of each other. Between the sub-packages of the `vm` engine, no package and its
  * dependency depend on each other, except the cycles listed in [[knownVmCycles]], which the spec keeps exact.
  */
class PackageDirectionSpec extends FunSuite {
  /** The rank of each root package: a root depends only on roots of a lower rank. */
  private val rank: Map[String, Int] = Map(
    "core" -> 0, "facades" -> 1, "distribution" -> 2, "vm" -> 3, "evacuation" -> 3, "workbook" -> 4,
    "homepage" -> 5, "server" -> 5, "worker" -> 5)

  /** Dependencies against the rank, each with the reason it stays for now. */
  private val knownAgainstRank: Map[(String, String), String] = Map(
    ("facades", "vm") -> "CodeMirror's runtime in core.facades (code completion, highlighting) belongs to the client's editor")

  /** Pairs of `vm` sub-packages that depend on each other, to be resolved one by one; a package that is not a
    * sub-package (`it.evadid.vm.BeProgram`) is `vm`.
    */
  private val knownVmCycles: Set[Set[String]] = Set(
    Set("analysis", "conversion"), Set("code", "conversion"), Set("code", "io"), Set("code", "modules"), Set("code", "types"),
    Set("conversion", "diagnostics"), Set("conversion", "editing"), Set("conversion", "execution"), Set("conversion", "modules"),
    Set("conversion", "state"), Set("conversion", "uml"), Set("editing", "state"), Set("execution", "modules"),
    Set("execution", "state"), Set("execution", "worker"))

  private val packageClause = "(?m)^package it\\.evadid\\.([\\w.]+)".r
  private val mention = "\\bit\\.evadid\\.(\\w+)(?:\\.(\\w+))?".r
  private val lineComment = "\\s//.*$".r

  /** A dependency of `from` on `to` (package names below `it.evadid`) at a place in a file. */
  private final case class Dependency(from: String, to: String, at: String)

  private lazy val dependencies: Seq[Dependency] = RepositorySources.main.flatMap { path =>
    val text = Files.readString(path)
    packageClause.findFirstMatchIn(text).map(_.group(1)).toSeq.flatMap(from => dependenciesIn(path, text, from))
  }

  private def dependenciesIn(path: Path, text: String, from: String): Seq[Dependency] =
    text.linesIterator.zipWithIndex.toSeq.collect { case (line, index) if !RepositorySources.comment(line) && !line.trim.startsWith("package ") =>
      mention.findAllMatchIn(lineComment.replaceFirstIn(line, "")).map { found =>
        Dependency(from, Option(found.group(2)).fold(found.group(1))(sub => s"${found.group(1)}.$sub"), RepositorySources.at(path, index, line))
      }.toSeq
    }.flatten

  private def root(name: String): String = name.takeWhile(_ != '.')

  /** The sub-package of `vm` that `name` lies in, `vm` itself for the root and its types; none outside `vm`. */
  private def vmPackage(name: String): Option[String] = name.split('.').toList match {
    case "vm" :: sub :: _ if sub.headOption.exists(_.isLower) => Some(sub)
    case "vm" :: _ => Some("vm")
    case _ => None
  }

  test("root packages depend only on roots of a lower rank") {
    assert(dependencies.size > 1000, s"found only ${dependencies.size} dependencies under ${RepositorySources.root}")
    val unranked = (dependencies.map(dependency => root(dependency.from)) ++ dependencies.map(dependency => root(dependency.to))).distinct.filterNot(rank.contains)
    assert(unranked.isEmpty, s"Give these root packages a rank: ${unranked.mkString(", ")}")
    val against = dependencies.filter(dependency => root(dependency.from) != root(dependency.to) && rank(root(dependency.to)) >= rank(root(dependency.from)))
    val (known, violations) = against.partition(dependency => knownAgainstRank.contains(root(dependency.from) -> root(dependency.to)))
    assert(violations.isEmpty, violations.map(_.at).mkString("Dependencies against the package direction:\n", "\n", ""))
    val resolved = knownAgainstRank.keySet -- known.map(dependency => root(dependency.from) -> root(dependency.to)).toSet
    assert(resolved.isEmpty, s"Remove the resolved exceptions from knownAgainstRank: ${resolved.mkString(", ")}")
  }

  test("vm sub-packages depend on each other only in the listed cycles") {
    val edges = dependencies.flatMap(dependency => vmPackage(dependency.from).zip(vmPackage(dependency.to)).filter(_ != _).map(_ -> dependency.at))
    val pairs = edges.map(_._1).toSet
    val cycles = pairs.collect { case (from, to) if pairs.contains(to -> from) => Set(from, to) }
    val added = cycles -- knownVmCycles
    assert(added.isEmpty, added.toSeq.map { cycle =>
      val Seq(one, other) = cycle.toSeq.sorted: @unchecked
      edges.collect { case ((from, to), at) if Set(from, to) == cycle => s"  $from -> $to: $at" }.mkString(s"$one <-> $other:\n", "\n", "")
    }.mkString("New cycles between vm sub-packages:\n", "\n", ""))
    val resolved = knownVmCycles -- cycles
    assert(resolved.isEmpty, s"Remove the resolved cycles from knownVmCycles: ${resolved.map(_.toSeq.sorted.mkString(" <-> ")).mkString(", ")}")
  }
}
