import sbt.{LocalProject, Project}

import BuildCommands.*

object BuildArchitecture {
  def workbookArtifactArchitecture(
      clientProject: Project,
      workerProject: Project,
      serverProject: Project
  ): ArtifactBuildArchitecture = ArtifactBuildArchitecture(
    client = JsArtifactModule("client", LocalProject(clientProject.id), "client.js"),
    worker = JsArtifactModule("worker", LocalProject(workerProject.id), "worker.js"),
    server = JvmArtifactModule("server", LocalProject(serverProject.id), "server.jar")
  )
}
