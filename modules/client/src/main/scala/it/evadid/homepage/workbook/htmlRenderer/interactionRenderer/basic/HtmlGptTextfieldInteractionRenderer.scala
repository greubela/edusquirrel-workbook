package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic


import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.chat.{ChatParticipant, MessengerModel}
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.webElements.basic.{HtmlButtonElement, UiIcon}
import it.evadid.homepage.webElements.editor.SimpleChatEditor
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.basic.MessagingInteraction.MessengerModelScaffolding
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.gpt.{GptInteractionElement, ScaffoldingChat}
import it.evadid.workbook.sync.UpdateImportance.MAJOR

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

object HtmlGptTextfieldInteractionRenderer extends LineBasedRenderingFactory[GptInteractionElement] {

  /** Asks for the assistant's reply to `chat` and adds it; a failure only shows `failed` ([[ScaffoldingChat]]). */
  private def requestReply(fullInfo: FullInfo, chat: Var[MessengerModel], failed: Var[Option[LanguageMapContentId]]): Unit = {
    failed.set(None)
    ScaffoldingChat.reply(chat.now(), fullInfo.workbookContextInformation).onComplete {
      case Success(reply) => chat.update(_.addMessage(reply))
      case Failure(err) =>
        laminarHelper(fullInfo).uiAndDomLogger.logExceptionWarn("error while asking the LLM for a reply, the chat shows a notice", err)
        failed.set(Some(replyFailed))
    }(using ExecutionContext.global)
  }

  private val replyFailed: LanguageMapContentId = InteractionEditorLabel.ChatEditor("ReplyFailed")



  override protected def createRendering(fullInfo: FullInfo, workbookElement: GptInteractionElement): AtomarLineRendering = {

    // The chat button exists only for exercises with a scaffolding conversation.
    val elements: Seq[Element] = workbookElement.scaffoldingInteractionOp.toList.map { scaffolding =>
      val chat: Var[MessengerModel] = fullInfo.interactions.boundVar(scaffolding, MAJOR)
        .bimap(_.messengerModel)(MessengerModelScaffolding.apply)

      val failed = Var(Option.empty[LanguageMapContentId])

      // While the chat is open, every message the student adds asks the assistant for a reply.
      def openChat(): SimpleChatEditor = SimpleChatEditor(fullInfo, chat, notice = failed.signal, bindings = Seq(
        chat.signal.changes.filter(ScaffoldingChat.awaitsReply) --> (_ => requestReply(fullInfo, chat, failed))))

      val openChatButton = HtmlButtonElement.withIcon(UiIcon.Help, event => {

        val currentUser: ChatParticipant = fullInfo.current.userInfo.map(_.user).getOrElse(MessengerModel.pFallbackStudent)

        workbookElement.initScaffoldingIfEmpty(fullInfo.interactions, currentUser, fullInfo.workbookContextInformation.languageMapIdResolver.get).onComplete {
          case Success(bool) => if (bool) requestReply(fullInfo, chat, failed)
          case e: Any => fullInfo.loggerSystemInfo.workbookElementLogger.logWarn(s"HtmlGptTextfieldInteractionRenderer::createRendering -> error of some sort..: ${e.toString}")
        }(using ExecutionContext.global)
        fullInfo.displayControl.setFullscreen(openChat())
      })
      openChatButton.getDomElement()
    }

    AtomarLineRendering.basicLine(fullInfo, workbookElement, elements, "button-line")
  }

}
