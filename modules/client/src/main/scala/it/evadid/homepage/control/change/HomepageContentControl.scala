package it.evadid.homepage.control.change

import it.evadid.workbook.elements.display.ResourceLocation

import it.evadid.core.datastructures.file.*
import it.evadid.core.datastructures.file.CopyrightInfo.unknownCopyrightInfo
import it.evadid.homepage.control.change.HomepageContentControl.HomepageFileFactory
import it.evadid.homepage.control.change.LanguageMapStorageControl.STARTUP_STRATEGY.CONTINUE_AFTER_LOCAL_CACHE_SUCCESS
import it.evadid.homepage.control.model.FullInfo
import it.evadid.util.logging.Logger
import it.evadid.util.{DownloadToDisc, FetchFromRemote, FileFactory, PostToRemote}
import org.scalajs.dom
import org.scalajs.dom.URL

import scala.concurrent.*

case class HomepageContentControl(fullInfo: FullInfo, contentControlLogger: Logger, fileStorageLogger: Logger) {

  private given ec: ExecutionContext = ExecutionContext.global

  lazy val languageStorage: LanguageMapStorageControl = LanguageMapStorageControl(fullInfo, contentControlLogger, ec)

  lazy val downloadToDisc: DownloadToDisc = DownloadToDisc(contentControlLogger)
  lazy val postToRemote: PostToRemote = PostToRemote(contentControlLogger)
  lazy val fileFactory: HomepageFileFactory = HomepageFileFactory(fullInfo, fetchFromRemote)

  private[control] val fetchFromRemote: FetchFromRemote = FetchFromRemote(fileStorageLogger, ExecutionContext.global)

}

object HomepageContentControl {

  case class HomepageFileFactory(fullInfo: FullInfo, ffr: FetchFromRemote) extends FileFactory(ffr) {

    def relativeToArtifactsFolder(pathRelativeToResourceFolder: String, copyrightInfo: CopyrightInfo = unknownCopyrightInfo): FileDescription = {
      relativeToLocalDir("../../artifacts/", pathRelativeToResourceFolder, copyrightInfo)
    }

    def relativeToLocalDir(localDir: String, pathRelativeToIt: String, copyrightInfo: CopyrightInfo = unknownCopyrightInfo): FileDescription = {
      val str = if (pathRelativeToIt.startsWith("/")) pathRelativeToIt.substring(1) else pathRelativeToIt
      val url = new URL(localDir + str, dom.window.location.href)
      fromUrl(url, copyrightInfo)
    }

    def relativeToTechnicalResources(pathRelativeToResourceFolder: String, copyrightInfo: CopyrightInfo = unknownCopyrightInfo): FileDescription = {
      relativeToLocalDir("../../resources/", pathRelativeToResourceFolder, copyrightInfo)
    }

    def asDirectoryRelativeToResources(pathRelativeToResourceFolder: String, copyrightInfo: CopyrightInfo = unknownCopyrightInfo): FileDescription = {
      val str = if (pathRelativeToResourceFolder.startsWith("/")) pathRelativeToResourceFolder.substring(1) else pathRelativeToResourceFolder
      val url = new URL(s"../../resources" + str, dom.window.location.href)
      url.pathname = url.pathname + "/" + pathRelativeToResourceFolder
      fromUrl(url, copyrightInfo)
    }

    def resolve(location: ResourceLocation, path: String): FileDescription = location match {
      case ResourceLocation.TechnicalResources => relativeToTechnicalResources(path)
      case ResourceLocation.WorkbookResources => relativeToTechnicalResources("/workbookresources/" + path)
      case ResourceLocation.Absolute => fromUrl(URL(path))
    }
  }


}