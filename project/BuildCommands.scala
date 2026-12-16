import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*
import sbt.{given, *}
import sbt.Keys.*
import sbtassembly.AssemblyPlugin.autoImport.*

import java.io.{BufferedInputStream, FileInputStream}
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object BuildCommands {
  sealed trait BuildMode {
    def release: Boolean
  }

  object BuildMode {
    case object Dev extends BuildMode {
      val release = false
    }

    case object Deploy extends BuildMode {
      val release = true
    }
  }

  sealed trait ArtifactModule {
    def moduleName: String

    def projectRef: ProjectReference

    def distFileName: String
  }

  final case class JsArtifactModule(
                                     moduleName: String,
                                     projectRef: ProjectReference,
                                     distFileName: String
                                   ) extends ArtifactModule

  final case class JvmArtifactModule(
                                      moduleName: String,
                                      projectRef: ProjectReference,
                                      distFileName: String
                                    ) extends ArtifactModule

  final case class ArtifactBuildArchitecture(
                                              client: JsArtifactModule,
                                              worker: JsArtifactModule,
                                              server: JvmArtifactModule
                                            ) {
    val modules: Seq[ArtifactModule] = Seq(client, worker, server)
  }

  lazy val buildClientDev = taskKey[Unit]("Build the client with fastLinkJS and copy it to artifacts/newest")
  lazy val buildClientDeploy = taskKey[Unit]("Build the client with fullLinkJS and copy it to newest, stable, and history")
  lazy val buildWorkerDev = taskKey[Unit]("Build the web worker with fastLinkJS and copy it to artifacts/newest")
  lazy val buildWorkerDeploy = taskKey[Unit]("Build the web worker with fullLinkJS and copy it to newest, stable, and history")
  lazy val buildServerDev = taskKey[Unit]("Build the server assembly and copy it to artifacts/newest")
  lazy val buildServerDeploy = taskKey[Unit]("Build the server assembly and copy it to newest, stable, and history")
  lazy val buildAllDev = taskKey[Unit]("Build all modules for development")
  lazy val deployAll = taskKey[Unit]("Build all modules for deployment")

  lazy val buildClientFast = taskKey[Unit]("Deprecated alias for buildClientDev")
  lazy val buildWorkerFast = taskKey[Unit]("Deprecated alias for buildWorkerDev")
  lazy val buildServerFast = taskKey[Unit]("Deprecated alias for buildServerDev")
  lazy val build = taskKey[Unit]("Build the client anew")
  lazy val buildJS = taskKey[Unit]("Build client and worker JS artifacts to artifacts/newest")

  private val TimestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss")

  def buildCommandSettings(architecture: ArtifactBuildArchitecture): Seq[Setting[?]] = Seq(
    buildClientDev := buildJsModuleDev(architecture.client).value,
    buildClientDeploy := buildJsModuleDeploy(architecture.client).value,
    buildWorkerDev := buildJsModuleDev(architecture.worker).value,
    buildWorkerDeploy := buildJsModuleDeploy(architecture.worker).value,
    buildServerDev := buildJvmModule(architecture.server, BuildMode.Dev).value,
    buildServerDeploy := buildJvmModule(architecture.server, BuildMode.Deploy).value,
    // Keep the large Scala.js and JVM builds sequential so they do not compete
    // for heap; each individual build already uses sbt's incremental compiler.
    buildAllDev := Def.sequential(buildClientDev, buildWorkerDev, buildServerDev).value,
    deployAll := Def.sequential(buildClientDeploy, buildWorkerDeploy, buildServerDeploy).value,
    buildClientFast := buildClientDev.value,
    buildWorkerFast := buildWorkerDev.value,
    buildServerFast := buildServerDev.value,
    buildJS := Def.task {
      buildClientDev.value
      buildWorkerDev.value
      ()
    }.value
  )

  private def buildJsModuleDev(module: JsArtifactModule): Def.Initialize[Task[Unit]] = Def.taskDyn {
    val report = (module.projectRef / Compile / fastLinkJS).value.data
    val outputDir = (module.projectRef / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
    val output = outputDir / report.publicModules.head.moduleFileName
    publishArtifact(output, module, BuildMode.Dev)
  }

  private def buildJsModuleDeploy(module: JsArtifactModule): Def.Initialize[Task[Unit]] = Def.taskDyn {
    // Use the fullLinkJS result itself. scalaJSLinkedFile delegates to the
    // configured scalaJSStage (FastOpt by default), even when it is written as
    // `fullLinkJS / scalaJSLinkedFile`; reading it here would run both linkers.
    val report = (module.projectRef / Compile / fullLinkJS).value.data
    val outputDir = (module.projectRef / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
    val output = outputDir / report.publicModules.head.moduleFileName
    publishArtifact(output, module, BuildMode.Deploy)
  }

  private def buildJvmModule(module: JvmArtifactModule, mode: BuildMode): Def.Initialize[Task[Unit]] = Def.taskDyn {
    val assemblyJar = fileConverter.value.toPath((module.projectRef / assembly).value).toFile
    publishArtifact(assemblyJar, module, mode)
  }

  private def ensureDirectories(root: File): Unit = {
    IO.createDirectory(root / "artifacts")
    IO.createDirectory(root / "artifacts" / "newest")
    IO.createDirectory(root / "artifacts" / "stable")
    IO.createDirectory(root / "artifacts" / "history")
  }

  private def sha256(file: File): String = {
    val digest = MessageDigest.getInstance("SHA-256")
    val input = new BufferedInputStream(new FileInputStream(file))
    val buffer = new Array[Byte](64 * 1024)
    try {
      var read = input.read(buffer)
      while (read >= 0) {
        if (read > 0) digest.update(buffer, 0, read)
        read = input.read(buffer)
      }
    } finally input.close()
    digest.digest().map("%02x".format(_)).mkString
  }

  private def historyFileName(moduleName: String, distFileName: String, hash: String): String = {
    val timestamp = LocalDateTime.now().format(TimestampFormatter)
    val shortHash = hash.take(12)
    s"$timestamp-$moduleName-$shortHash-$distFileName"
  }

  private def newestHistoryFileFor(historyDir: File, distFileName: String): Option[File] =
    if (historyDir.exists) {
      IO.listFiles(historyDir)
        .filter(file => file.isFile && file.getName.endsWith(s"-$distFileName"))
        .sortBy(file => (file.lastModified, file.getName))
        .lastOption
    } else {
      None
    }

  private def newestHistoryFileHasHash(historyDir: File, distFileName: String, hash: String): Boolean = {
    val shortHash = hash.take(12)
    newestHistoryFileFor(historyDir, distFileName).exists(_.getName.contains(s"-$shortHash-"))
  }

  /** Copies `source` to `target` unless `target` already holds the same bytes, and reports which. Writing nothing for
    * an unchanged build keeps repeated deploys fast where every written file is scanned (Windows Defender) or synced.
    */
  private def copyIfChanged(source: File, sourceHash: String, target: File): Boolean = {
    val unchanged = target.isFile && target.length == source.length && sha256(target) == sourceHash
    if (!unchanged) IO.copyFile(source, target)
    !unchanged
  }

  private def publishArtifact(
                               sourceFile: File,
                               module: ArtifactModule,
                               mode: BuildMode
                             ): Def.Initialize[Task[Unit]] = Def.task { Def.uncached {
    // Uncached: sbt 2 caches task results by their inputs, not by what lies in artifacts/. A dev build overwriting
    // newest/, or a deleted artifacts/ folder, must still be replaced on the next run; comparing hashes takes
    // milliseconds, while the linking and assembly it reads stay cached.
    val log = streams.value.log
    val root = (ThisBuild / baseDirectory).value
    val artifactHash = sha256(sourceFile)
    val historyDir = root / "artifacts" / "history" / module.moduleName

    ensureDirectories(root)
    IO.createDirectory(historyDir)

    def publish(folder: String, label: String): Unit = {
      val path = s"artifacts/$folder/${module.distFileName}"
      if (copyIfChanged(sourceFile, artifactHash, root / "artifacts" / folder / module.distFileName))
        log.info(s"Copied $label ${module.moduleName} build to $path")
      else log.info(s"Kept $path: it already holds this ${module.moduleName} build")
    }

    publish("newest", "current")

    if (mode.release) {
      publish("stable", "release")
      if (newestHistoryFileHasHash(historyDir, module.distFileName, artifactHash)) {
        log.info(s"Skipped history copy for ${module.moduleName} because newest history entry already has hash $artifactHash")
      } else {
        val historyFile = historyDir / historyFileName(module.moduleName, module.distFileName, artifactHash)
        IO.copyFile(sourceFile, historyFile)
        log.info(s"Copied ${module.moduleName} release to ${historyFile.relativeTo(root).getOrElse(historyFile)}")
      }
    }
  }}
}
