package it.evadid.workbook.content.wip

import it.evadid.workbook.interactions.basic.NumberInteraction
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.WorkbookElement

import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.SharedHeadings
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.{ContentDisplay, LabeledWorkbookElement}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.display.LabeledWorkbookElement.StoryLabel
import it.evadid.workbook.interactions.basic.TextInteraction.{ContentForLlmInteraction, LlmHelp, TextCheck}
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.{Number, Spelling}
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, BaseUnit, MeasureUnit, NumberMode, NumberUnit, SiPrefix}
import it.evadid.workbook.interactions.flowChain.{FlowChainInteraction, FlowChainPart}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.abstractions.WorkbookContentLabel

/** The learner edition of Till Favier's Bitcoin workbook (`20260908WorkbookBitcoin.zip`), adopted one to one: one
  * section per chapter of the source (its introductory tasks are section 0, so the task numbers match the source's),
  * one box per task, the source's texts word for word, its help cards as hint cards and its suggested solutions as
  * teacher boxes; an LLM grades the free text answers of solved tasks against them (`gradedAnswer`). The external web
  * tools are replaced by the SHA-256 and blockchain interactions, the payment flowchart by a flowchart chain.
  * See [the workbook notes](docs/lookandfeel/workbooks/blockchain.md).
  */
case class CreateBlockchainWorkbook() extends WorkbookFactory {

  import CreateBlockchainWorkbook.*

  override val workbookId = WorkbookId("workbookBlockchain")

  private val key = WorkbookContentLabel.BlockchainWorkbook

  /** The prompt `prompt` followed by its answer field `answerId`, which an LLM grades by the criterion `<taskKey>Criterion`
    * of the solved task `taskKey` against the task's suggested solution. One criterion covers all parts of a task; the
    * prompt tells the LLM which part the field answers. */
  private def gradedAnswer(answerId: ElementId, taskKey: String, prompt: String, hints: String*): List[WorkbookElement] =
    TextInteraction.question(key(prompt), answerId, hintCards = hints.map(key(_)), llm = Some(llmHelp(taskKey, prompt)))

  /** The answer field of `gradedAnswer`, for prompts with more than their text before the field. */
  private def gradedField(answerId: ElementId, taskKey: String, prompt: String, hints: String*): WorkbookElement =
    TextInteraction(answerId, llm = Some(llmHelp(taskKey, prompt)), hintCards = hints.map(key(_)))

  private def llmHelp(taskKey: String, prompt: String): LlmHelp =
    LlmHelp(key(prompt), Some(key(taskKey + "Solution")), criteria = List(ContentForLlmInteraction(key(taskKey + "Criterion"), Map.empty)))

  /** The prompt `prompt` followed by its answer field `answerId`, checked against `accepted`. */
  private def checkedAnswer(answerId: ElementId, prompt: String, accepted: AcceptedAnswer*): List[WorkbookElement] =
    NumberInteraction.question(key(prompt), answerId, NumberMode.Decimal, TextCheck(accepted))

  override def createWorkbook: Workbook = workbook(key("title"), List(intro, trust, ledger, privacy, hash, pow, energy, summary),
    User("Till Favier", UserId("author-blockchain-till-favier"), ""))

  private def intro = {
    WorkbookSection.titled(ElementId("blockchain-intro"), key("introTitle"), List(
      ExerciseContainer(ElementId("blockchain-intro-video-box"), key("videoTitle"),
        ContentDisplay.text(ElementId("blockchain-intro-video"), key("video"))
        :: TextInteraction.question(key("videoCore"), ElementId("blockchain-intro-video-core-answer"))
        ++ TextInteraction.question(key("videoConvincing"), ElementId("blockchain-intro-video-convincing-answer"))),
      ExerciseContainer.solved(ElementId("blockchain-intro-claims-box"), key("claimsTitle"), key("solutionTitle"), key("claimsSolution"), List(
        ContentDisplay.text(ElementId("blockchain-intro-claims-intro"), key("claimsIntro")),
        ContentDisplay.text(ElementId("blockchain-intro-claims"), key("claims")), claimsTable))))
  }

  private def trust = {
    WorkbookSection.titled(ElementId("blockchain-trust"), key("trustTitle"), List(
      ExerciseContainer(ElementId("blockchain-trust-photo-storage-box"), key("photoStorageTitle"), TextInteraction.question(key("photoStorage"), ElementId("blockchain-trust-photo-storage-answer"), hintCards = List(key("photoStorageHint")))),
      ExerciseContainer(ElementId("blockchain-trust-cloud-bankruptcy-box"), key("cloudBankruptcyTitle"),
        ContentDisplay.text(ElementId("blockchain-trust-cloud-bankruptcy"), key("cloudBankruptcy"))
        :: TextInteraction.question(key("cloudBankruptcyPhotos"), ElementId("blockchain-trust-cloud-bankruptcy-photos-answer"))
        ++ TextInteraction.question(key("cloudBankruptcyRealistic"), ElementId("blockchain-trust-cloud-bankruptcy-realistic-answer"))),
      ExerciseContainer(ElementId("blockchain-trust-cloud-trust-box"), key("cloudTrustTitle"), TextInteraction.question(key("cloudTrust"), ElementId("blockchain-trust-cloud-trust-answer"), hintCards = List(key("cloudTrustReliance"), key("cloudTrustAdvantages")))),
      ExerciseContainer(ElementId("blockchain-trust-money-box"), key("moneyQuestion"), List(ContentDisplay.text(ElementId("blockchain-trust-money-text"), key("moneyText")))),
      ExerciseContainer.solved(ElementId("blockchain-trust-last-payment-box"), key("lastPaymentTitle"), key("solutionTitle"), key("lastPaymentSolution"),
        ContentDisplay.text(ElementId("blockchain-trust-last-payment"), key("lastPayment"))
        :: TextInteraction.question(key("lastPaymentHow"), ElementId("blockchain-trust-last-payment-how-answer"))
        ++ List(ContentDisplay.text(ElementId("blockchain-trust-last-payment-flow"), key("lastPaymentFlow")), paymentFlow)),
      ExerciseContainer.solved(ElementId("blockchain-trust-cash-or-online-box"), key("cashOrOnlineTitle"), key("solutionTitle"), key("cashOrOnlineSolution"), List(ContentDisplay.text(ElementId("blockchain-trust-cash-or-online"), key("cashOrOnline")), paymentComparison)),
      ExerciseContainer(ElementId("blockchain-trust-third-party-box"), key("thirdPartyTitle"), List(
        ContentDisplay.text(ElementId("blockchain-trust-third-party-text"), key("thirdPartyText")),
        LabeledWorkbookElement.term(ElementId("blockchain-trust-term-third-party-box"), key("termThirdParty")),
        LabeledWorkbookElement.term(ElementId("blockchain-trust-third-party-example-box"), key("thirdPartyExample")))),
      ExerciseContainer.solved(ElementId("blockchain-trust-third-party-pros-cons-box"), key("thirdPartyProsConsTitle"), key("solutionTitle"), key("thirdPartyProsConsSolution"), List(ContentDisplay.text(ElementId("blockchain-trust-third-party-pros-cons"), key("thirdPartyProsCons")), paymentArguments)),
      ExerciseContainer(ElementId("blockchain-trust-section1-end-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("blockchain-trust-section1-end"), key("section1End"))))))
  }

  private def ledger = {
    WorkbookSection.titled(ElementId("blockchain-ledger"), key("ledgerTitle"), List(
      ExerciseContainer(ElementId("blockchain-ledger-opening-box"), key("ledgerOpeningTitle"), List(
        ContentDisplay.text(ElementId("blockchain-ledger-intro"), key("ledgerIntro")),
        LabeledWorkbookElement.text(ElementId("blockchain-ledger-story-box"), key("storyTitle"), key("ledgerStory"), StoryLabel),
        LabeledWorkbookElement.term(ElementId("blockchain-ledger-term-ledger-box"), key("termLedger")))),
      ExerciseContainer.solved(ElementId("blockchain-ledger-hut-balances-box"), key("hutBalancesTitle"), key("solutionTitle"), key("hutBalancesSolution"), List(ContentDisplay.text(ElementId("blockchain-ledger-hut-balances"), key("hutBalances")), balanceTable)),
      ExerciseContainer.solved(ElementId("blockchain-ledger-implicit-totals-box"), key("implicitTotalsTitle"), key("solutionTitle"), key("implicitTotalsSolution"), gradedAnswer(ElementId("blockchain-ledger-implicit-totals-answer"), "implicitTotals", "implicitTotals")),
      ExerciseContainer.solved(ElementId("blockchain-ledger-overspending-box"), key("overspendingTitle"), key("solutionTitle"), key("overspendingSolution"), gradedAnswer(ElementId("blockchain-ledger-overspending-answer"), "overspending", "overspending", "overspendingHint")),
      ExerciseContainer.solved(ElementId("blockchain-ledger-cheating-box"), key("ledgerCheatingTitle"), key("solutionTitle"), key("ledgerCheatingSolution"),
        ContentDisplay.text(ElementId("blockchain-ledger-cheating"), key("ledgerCheating"))
        :: ContentDisplay.text(ElementId("blockchain-ledger-cheating-reminder"), key("ledgerCheatingReminder"))
        :: gradedField(ElementId("blockchain-ledger-cheating-answer"), "ledgerCheating", "ledgerCheating", "ledgerCheatingHint")
        :: Nil),
      ExerciseContainer.solved(ElementId("blockchain-ledger-signed-cheating-box"), key("signedCheatingTitle"), key("solutionTitle"), key("signedCheatingSolution"), gradedAnswer(ElementId("blockchain-ledger-signed-cheating-answer"), "signedCheating", "signedCheating", "signedCheatingHint")),
      ExerciseContainer.solved(ElementId("blockchain-ledger-proposals-box"), key("ledgerProposalsTitle"), key("solutionTitle"), key("ledgerProposalsSolution"), List(ContentDisplay.text(ElementId("blockchain-ledger-proposals"), key("ledgerProposals")), storageComparison)),
      ExerciseContainer(ElementId("blockchain-ledger-central-or-decentral-box"), key("centralOrDecentralTitle"), TextInteraction.question(key("centralOrDecentral"), ElementId("blockchain-ledger-central-or-decentral-answer"), hintCards = List(key("centralOrDecentralHint")))),
      ExerciseContainer(ElementId("blockchain-ledger-decentralized-claim-box"), key("decentralizedClaimTitle"), List(ContentDisplay.text(ElementId("blockchain-ledger-decentralized-claim"), key("decentralizedClaim")))),
      ExerciseContainer.solved(ElementId("blockchain-ledger-hut-points-vs-bitcoin-box"), key("hutPointsVsBitcoinTitle"), key("solutionTitle"), key("hutPointsVsBitcoinSolution"), List(ContentDisplay.text(ElementId("blockchain-ledger-hut-points-vs-bitcoin"), key("hutPointsVsBitcoin")), bitcoinLedger)),
      ExerciseContainer(ElementId("blockchain-ledger-section2-end-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("blockchain-ledger-section2-end"), key("section2End"))))))
  }

  private def privacy = {
    WorkbookSection.titled(ElementId("blockchain-privacy"), key("privacyTitle"), List(
      ExerciseContainer(ElementId("blockchain-privacy-opening-box"), key("privacyOpeningTitle"), List(
        LabeledWorkbookElement.text(ElementId("blockchain-privacy-story-box"), key("storyTitle"), key("privacyStory"), StoryLabel))),
      ExerciseContainer(ElementId("blockchain-privacy-pseudonym-sense-box"), key("pseudonymSenseTitle"), TextInteraction.question(key("pseudonymSense"), ElementId("blockchain-privacy-pseudonym-sense-answer"))),
      ExerciseContainer(ElementId("blockchain-privacy-pseudonym-ledger-box"), key("pseudonymLedgerTitle"), List(ContentDisplay.text(ElementId("blockchain-privacy-pseudonym-ledger"), key("pseudonymLedger")))),
      ExerciseContainer.solved(ElementId("blockchain-privacy-timon-joins-box"), key("timonJoinsTitle"), key("solutionTitle"), key("timonJoinsSolution"), List(ContentDisplay.text(ElementId("blockchain-privacy-timon-joins"), key("timonJoins")), ContentDisplay.text(ElementId("blockchain-privacy-timon-joins-reminder"), key("timonJoinsReminder")),
        gradedField(ElementId("blockchain-privacy-timon-joins-answer"), "timonJoins", "timonJoins", "timonJoinsHint"), timonEntries)),
      ExerciseContainer.solved(ElementId("blockchain-privacy-timon-anonymity-box"), key("timonAnonymityTitle"), key("solutionTitle"), key("timonAnonymitySolution"), gradedAnswer(ElementId("blockchain-privacy-timon-anonymity-answer"), "timonAnonymity", "timonAnonymity", "timonAnonymityHint")),
      ExerciseContainer.solved(ElementId("blockchain-privacy-bitcoin-pseudonyms-box"), key("bitcoinPseudonymsTitle"), key("solutionTitle"), key("bitcoinPseudonymsSolution"), List(ContentDisplay.text(ElementId("blockchain-privacy-bitcoin-pseudonyms"), key("bitcoinPseudonyms")), ContentDisplay.text(ElementId("blockchain-privacy-bitcoin-pseudonyms-research"), key("bitcoinPseudonymsResearch")), bitcoinPrivacy)),
      ExerciseContainer.solved(ElementId("blockchain-privacy-wallet-anonymity-box"), key("walletAnonymityTitle"), key("solutionTitle"), key("walletAnonymitySolution"), gradedAnswer(ElementId("blockchain-privacy-wallet-anonymity-answer"), "walletAnonymity", "walletAnonymity")),
      ExerciseContainer.solved(ElementId("blockchain-privacy-bank-privacy-box"), key("bankPrivacyTitle"), key("solutionTitle"), key("bankPrivacySolution"), gradedAnswer(ElementId("blockchain-privacy-bank-privacy-answer"), "bankPrivacy", "bankPrivacy")),
      ExerciseContainer(ElementId("blockchain-privacy-anonymity-claim-box"), key("anonymityClaimTitle"), List(ContentDisplay.text(ElementId("blockchain-privacy-anonymity-claim"), key("anonymityClaim")))),
      ExerciseContainer(ElementId("blockchain-privacy-section3-end-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("blockchain-privacy-section3-end"), key("section3End"))))))
  }

  private def hash = {
    WorkbookSection.titled(ElementId("blockchain-hash"), key("hashTitle"), List(
      ExerciseContainer(ElementId("blockchain-hash-opening-box"), key("hashOpeningTitle"), List(
        ContentDisplay.text(ElementId("blockchain-hash-intro"), key("hashIntro")),
        LabeledWorkbookElement.term(ElementId("blockchain-hash-term-hash-box"), key("termHash")),
        ContentDisplay.text(ElementId("blockchain-hash-simpler"), key("hashSimpler")),
        LabeledWorkbookElement.term(ElementId("blockchain-hash-square-middle-example-box"), key("squareMiddleExample")))),
      ExerciseContainer.solved(ElementId("blockchain-hash-input-size-box"), key("hashInputSizeTitle"), key("solutionTitle"), key("hashInputSizeSolution"), gradedAnswer(ElementId("blockchain-hash-input-size-answer"), "hashInputSize", "hashInputSize")),
      ExerciseContainer.solved(ElementId("blockchain-hash-square-middle-practice-box"), key("squareMiddlePracticeTitle"), key("solutionTitle"), key("squareMiddlePracticeSolution"), List(ContentDisplay.text(ElementId("blockchain-hash-square-middle-practice"), key("squareMiddlePractice")), hashTable)),
      ExerciseContainer.solved(ElementId("blockchain-hash-collision-search-box"), key("collisionSearchTitle"), key("solutionTitle"), key("collisionSearchSolution"), List(ContentDisplay.text(ElementId("blockchain-hash-collision-search"), key("collisionSearch")),
        SquareMiddleHashInteraction(ElementId("blockchain-hash-collision"), key("collisionTitle"), FindHashCollision()))),
      ExerciseContainer.solved(ElementId("blockchain-hash-preimage-search-box"), key("preimageSearchTitle"), key("solutionTitle"), key("preimageSearchSolution"),
        ContentDisplay.text(ElementId("blockchain-hash-preimage-search"), key("preimageSearch"))
        :: List("22", "77").map(target =>
        SquareMiddleHashInteraction(ElementId(s"blockchain-hash-preimage-$target"), key(s"preimage${target}Title"), FindHashPreimage(target))) ++
        TextInteraction.question(key("preimageSearchApproach"), ElementId("blockchain-hash-preimage-search-approach-answer"))),
      ExerciseContainer(ElementId("blockchain-hash-sha-intro-box"), key("shaIntroTitle"), List(
        ContentDisplay.text(ElementId("blockchain-hash-sha-intro"), key("shaIntro")),
        LabeledWorkbookElement.term(ElementId("blockchain-hash-term-crypto-hash-box"), key("termCryptoHash")),
        LabeledWorkbookElement.term(ElementId("blockchain-hash-term-sha256-box"), key("termSha256")))),
      ExerciseContainer.solved(ElementId("blockchain-hash-sha256-experiments-box"), key("sha256ExperimentsTitle"), key("solutionTitle"), key("sha256ExperimentsSolution"),
        ContentDisplay.text(ElementId("blockchain-hash-sha256-experiments"), key("sha256Experiments"))
        :: Sha256Interaction(ElementId("blockchain-hash-sha-compare"), key("shaCompareTitle")) ::
        gradedAnswer(ElementId("blockchain-hash-sha256-experiments-text-answer"), "sha256Experiments", "sha256ExperimentsText", "sha256ExperimentsTextHint")
        ++ gradedAnswer(ElementId("blockchain-hash-sha256-experiments-letters-answer"), "sha256Experiments", "sha256ExperimentsLetters", "sha256ExperimentsLettersHint")
        ++ gradedAnswer(ElementId("blockchain-hash-sha256-experiments-similar-answer"), "sha256Experiments", "sha256ExperimentsSimilar")),
      ExerciseContainer.solved(ElementId("blockchain-hash-sha256-count-box"), key("sha256CountTitle"), key("solutionTitle"), key("sha256CountSolution"), List(ContentDisplay.text(ElementId("blockchain-hash-sha256-count"), key("sha256Count")), TextInteraction(ElementId("blockchain-hash-sha256-count-answer"), check = Some(TextCheck(AcceptedAnswer.spellings("2^256", "2**256", "2²⁵⁶", BigInt(2).pow(256).toString))), hintCards = List(key("sha256CountHint"))))),
      ExerciseContainer.solved(ElementId("blockchain-hash-sha-zero-prefix-box"), key("shaZeroPrefixTitle"), key("solutionTitle"), key("shaZeroPrefixSolution"),
        ContentDisplay.text(ElementId("blockchain-hash-sha-zero-prefix"), key("shaZeroPrefix")) ::
        Sha256Interaction(ElementId("blockchain-hash-sha-prefix-one"), key("shaPrefixOneTitle"), FindSha256Prefix(1))
        :: gradedAnswer(ElementId("blockchain-hash-sha-zero-prefix-longer-answer"), "shaZeroPrefix", "shaZeroPrefixLonger")),
      ExerciseContainer(ElementId("blockchain-hash-section4-end-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("blockchain-hash-section4-end"), key("section4End"))))))
  }

  private def pow = {
    WorkbookSection.titled(ElementId("blockchain-pow"), key("powTitle"), List(
      ExerciseContainer(ElementId("blockchain-pow-opening-box"), key("powOpeningTitle"), List(
        LabeledWorkbookElement.text(ElementId("blockchain-pow-story-box"), key("storyTitle"), key("powStory"), StoryLabel))),
      ExerciseContainer.solved(ElementId("blockchain-pow-anna-deletes-box"), key("annaDeletesTitle"), key("solutionTitle"), key("annaDeletesSolution"),
        ContentDisplay.text(ElementId("blockchain-pow-anna-deletes"), key("annaDeletes"))
        :: gradedAnswer(ElementId("blockchain-pow-anna-deletes-problem-answer"), "annaDeletes", "annaDeletesProblem")
        ++ gradedAnswer(ElementId("blockchain-pow-anna-deletes-other-answer"), "annaDeletes", "annaDeletesOther")),
      ExerciseContainer.solved(ElementId("blockchain-pow-copies-proposals-box"), key("copiesProposalsTitle"), key("solutionTitle"), key("copiesProposalsSolution"), gradedAnswer(ElementId("blockchain-pow-copies-proposals-answer"), "copiesProposals", "copiesProposals")),
      ExerciseContainer(ElementId("blockchain-pow-problem-box"), key("powProblemTitle"), List(
        ContentDisplay.text(ElementId("blockchain-pow-problem"), key("powProblem")),
        LabeledWorkbookElement.term(ElementId("blockchain-pow-concept-pow-box"), key("conceptPow")))),
      ExerciseContainer(ElementId("blockchain-pow-analogy-box"), key("powAnalogyTitle"), List(
        ContentDisplay.text(ElementId("blockchain-pow-analogy"), key("powAnalogy")),
        LabeledWorkbookElement.text(ElementId("blockchain-pow-blocks-story-box"), key("storyTitle"), key("powBlocksStory"), StoryLabel))),
      ExerciseContainer.solved(ElementId("blockchain-pow-bitcoin-block-size-box"), key("bitcoinBlockSizeTitle"), key("solutionTitle"), key("bitcoinBlockSizeSolution"), checkedAnswer(ElementId("blockchain-pow-bitcoin-block-size-answer"), "bitcoinBlockSize", Number(4000, 1000))),
      ExerciseContainer(ElementId("blockchain-pow-chain-box"), key("powStructureTitle"), List(
        LabeledWorkbookElement.text(ElementId("blockchain-pow-structure-box"), key("storyTitle"), key("powStructure"), StoryLabel),
        Slideshow(ElementId("blockchain-pow-chain-slides"), (1 to ChainSlides).map(i => ContentDisplay.text(ElementId(f"blockchain-pow-chain-slide$i%02d"), key(f"chainSlide$i%02d")))),
        LabeledWorkbookElement.term(ElementId("blockchain-pow-term-blockchain-box"), key("termBlockchain")))),
      ExerciseContainer.solved(ElementId("blockchain-pow-genesis-previous-box"), key("genesisPreviousTitle"), key("solutionTitle"), key("genesisPreviousSolution"), gradedAnswer(ElementId("blockchain-pow-genesis-previous-answer"), "genesisPrevious", "genesisPrevious")),
      ExerciseContainer(ElementId("blockchain-pow-nonce-box"), key("nonceIntroTitle"), List(
        ContentDisplay.text(ElementId("blockchain-pow-nonce-intro"), key("nonceIntro")),
        LabeledWorkbookElement.term(ElementId("blockchain-pow-term-nonce-box"), key("termNonce")),
        LabeledWorkbookElement.text(ElementId("blockchain-pow-nonce-rule-box"), key("storyTitle"), key("nonceRule"), StoryLabel))),
      ExerciseContainer.solved(ElementId("blockchain-pow-simulation-questions-box"), key("simulationQuestionsTitle"), key("solutionTitle"), key("simulationQuestionsSolution"),
        ContentDisplay.text(ElementId("blockchain-pow-simulation-questions"), key("simulationQuestions"))
        :: BlockchainInteraction(ElementId("blockchain-pow-simulation"), key("powSimulatorTitle"), emptyChain, sourceZeros) ::
        gradedAnswer(ElementId("blockchain-pow-simulation-questions-fields-answer"), "simulationQuestions", "simulationQuestionsFields")
        ++ gradedAnswer(ElementId("blockchain-pow-simulation-questions-changes-answer"), "simulationQuestions", "simulationQuestionsChanges")
        ++ gradedAnswer(ElementId("blockchain-pow-simulation-questions-colors-answer"), "simulationQuestions", "simulationQuestionsColors")
        ++ TextInteraction.question(key("simulationQuestionsMine"), ElementId("blockchain-pow-simulation-questions-mine-answer"))),
      ExerciseContainer(ElementId("blockchain-pow-mining-intro-box"), key("miningIntroTitle"), List(
        ContentDisplay.text(ElementId("blockchain-pow-mining-intro"), key("miningIntro")),
        LabeledWorkbookElement.term(ElementId("blockchain-pow-term-mining-box"), key("termMining")))),
      ExerciseContainer.solved(ElementId("blockchain-pow-mining-and-hashes-box"), key("miningAndHashesTitle"), key("solutionTitle"), key("miningAndHashesSolution"), gradedAnswer(ElementId("blockchain-pow-mining-and-hashes-answer"), "miningAndHashes", "miningAndHashes")),
      ExerciseContainer.solved(ElementId("blockchain-pow-mining-practice-box"), key("miningPracticeTitle"), key("solutionTitle"), key("miningPracticeSolution"),
        ContentDisplay.text(ElementId("blockchain-pow-mining-practice"), key("miningPractice"))
        :: BlockchainInteraction(ElementId("blockchain-pow-mining-lab"), key("powSimulatorTitle"), emptyChain, sourceZeros,
        MineChain(miningPracticeBlocks)) ::
        gradedAnswer(ElementId("blockchain-pow-mining-practice-change-answer"), "miningPractice", "miningPracticeChange")
        ++ gradedAnswer(ElementId("blockchain-pow-mining-practice-repair-answer"), "miningPractice", "miningPracticeRepair") ++
        checkedAnswer(ElementId("blockchain-pow-mining-practice-average-answer"), "miningPracticeAverage", averageAttempts*)
        ++ TextInteraction.question(key("miningPracticeAnna"), ElementId("blockchain-pow-mining-practice-anna-answer"))),
      LabeledWorkbookElement.text(ElementId("blockchain-pow-analogy-breaks-box"), key("storyTitle"), key("powAnalogyBreaks"), StoryLabel),
      ExerciseContainer.solved(ElementId("blockchain-pow-pages-per-day-box"), key("pagesPerDayTitle"), key("solutionTitle"), key("pagesPerDaySolution"), checkedAnswer(ElementId("blockchain-pow-pages-per-day-answer"), "pagesPerDay", Number(BigDecimal("2.4"), BigDecimal("0.6")))),
      ExerciseContainer.solved(ElementId("blockchain-pow-average-only-box"), key("averageOnlyTitle"), key("solutionTitle"), key("averageOnlySolution"), gradedAnswer(ElementId("blockchain-pow-average-only-answer"), "averageOnly", "averageOnly")),
      LabeledWorkbookElement.text(ElementId("blockchain-pow-longest-rule-box"), key("storyTitle"), key("longestRule"), StoryLabel),
      ExerciseContainer.solved(ElementId("blockchain-pow-longest-ledger-box"), key("longestLedgerTitle"), key("solutionTitle"), key("longestLedgerSolution"), gradedAnswer(ElementId("blockchain-pow-longest-ledger-answer"), "longestLedger", "longestLedger")),
      ExerciseContainer.solved(ElementId("blockchain-pow-anna-tampering-box"), key("annaTamperingTitle"), key("solutionTitle"), key("annaTamperingSolution"), gradedAnswer(ElementId("blockchain-pow-anna-tampering-answer"), "annaTampering", "annaTampering")),
      ExerciseContainer(ElementId("blockchain-pow-summary-box"), key("powSummaryTitle"), List(ContentDisplay.text(ElementId("blockchain-pow-summary"), key("powSummary")))),
      ExerciseContainer.solved(ElementId("blockchain-pow-majority-attack-box"), key("majorityAttackTitle"), key("solutionTitle"), key("majorityAttackSolution"),
        ContentDisplay.text(ElementId("blockchain-pow-majority-attack"), key("majorityAttack"))
        :: TextInteraction.question(key("majorityAttackGuess"), ElementId("blockchain-pow-majority-attack-guess-answer"))
        ++ gradedAnswer(ElementId("blockchain-pow-majority-attack-research-answer"), "majorityAttack", "majorityAttackResearch")),
      ExerciseContainer(ElementId("blockchain-pow-section5-end-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("blockchain-pow-section5-end"), key("section5End"))))))
  }

  private def energy = {
    WorkbookSection.titled(ElementId("blockchain-energy"), key("energyTitle"), List(
      ExerciseContainer.solved(ElementId("blockchain-energy-block-explorer-box"), key("blockExplorerTitle"), key("solutionTitle"), key("blockExplorerSolution"),
        ContentDisplay.text(ElementId("blockchain-energy-block-explorer"), key("blockExplorer"))
        :: TextInteraction.question(key("blockExplorerLatest"), ElementId("blockchain-energy-block-explorer-latest-answer"))
        ++ gradedAnswer(ElementId("blockchain-energy-block-explorer-genesis-answer"), "blockExplorer", "blockExplorerGenesis")),
      LabeledWorkbookElement.term(ElementId("blockchain-energy-term-reward-box"), key("termReward")),
      ExerciseContainer.solved(ElementId("blockchain-energy-block-reward-box"), key("blockRewardTitle"), key("solutionTitle"), key("blockRewardSolution"),
        TextInteraction.question(key("blockReward"), ElementId("blockchain-energy-block-reward-answer"))
        ++ (LabeledWorkbookElement.term(ElementId("blockchain-energy-term-coinbase-box"), key("termCoinbase")) :: gradedAnswer(ElementId("blockchain-energy-block-reward-difference-answer"), "blockReward", "blockRewardDifference"))
        ++ gradedAnswer(ElementId("blockchain-energy-block-reward-exact-answer"), "blockReward", "blockRewardExact")),
      ExerciseContainer.solved(ElementId("blockchain-energy-reward-purpose-box"), key("rewardPurposeTitle"), key("solutionTitle"), key("rewardPurposeSolution"), gradedAnswer(ElementId("blockchain-energy-reward-purpose-answer"), "rewardPurpose", "rewardPurpose")),
      ExerciseContainer.solved(ElementId("blockchain-energy-comparison-box"), key("energyComparisonTitle"), key("solutionTitle"), key("energyComparisonSolution"),
        ContentDisplay.text(ElementId("blockchain-energy-mining-energy"), key("miningEnergy")) ::
        ContentDisplay.text(ElementId("blockchain-energy-comparison"), key("energyComparison"))
        :: gradedAnswer(ElementId("blockchain-energy-comparison-electricity-answer"), "energyComparison", "energyComparisonElectricity")
        ++ gradedAnswer(ElementId("blockchain-energy-comparison-carbon-answer"), "energyComparison", "energyComparisonCarbon")
        ++ gradedAnswer(ElementId("blockchain-energy-comparison-water-answer"), "energyComparison", "energyComparisonWater")),
      ExerciseContainer.solved(ElementId("blockchain-energy-difficulty-box"), key("difficultyTitle"), key("solutionTitle"), key("difficultySolution"),
        ContentDisplay.text(ElementId("blockchain-energy-difficulty"), key("difficulty"))
        :: gradedAnswer(ElementId("blockchain-energy-difficulty-old-answer"), "difficulty", "difficultyOld")
        ++ gradedAnswer(ElementId("blockchain-energy-difficulty-popularity-answer"), "difficulty", "difficultyPopularity")
        ++ gradedAnswer(ElementId("blockchain-energy-difficulty-energy-answer"), "difficulty", "difficultyEnergy")),
      ExerciseContainer.solved(ElementId("blockchain-energy-throughput-box"), key("throughputTitle"), key("solutionTitle"), key("throughputSolution"),
        ContentDisplay.text(ElementId("blockchain-energy-throughput"), key("throughput"))
        :: checkedAnswer(ElementId("blockchain-energy-throughput-per-second-answer"), "throughputPerSecond", Number(7, 1))
        ++ gradedAnswer(ElementId("blockchain-energy-throughput-problem-answer"), "throughput", "throughputProblem")),
      ExerciseContainer(ElementId("blockchain-energy-speed-claim-box"), key("speedClaimTitle"), List(ContentDisplay.text(ElementId("blockchain-energy-speed-claim"), key("speedClaim")))),
      ExerciseContainer.solved(ElementId("blockchain-energy-transaction-energy-box"), key("transactionEnergyTitle"), key("solutionTitle"), key("transactionEnergySolution"),
        ContentDisplay.text(ElementId("blockchain-energy-transaction-energy"), key("transactionEnergy"))
        :: checkedAnswer(ElementId("blockchain-energy-transaction-energy-estimate-answer"), "transactionEnergyEstimate", Number(820, 80, Some(NumberUnit.Measure(MeasureUnit(Some(SiPrefix.Kilo), BaseUnit.WattHour)))))
        ++ gradedAnswer(ElementId("blockchain-energy-transaction-energy-everyday-answer"), "transactionEnergy", "transactionEnergyEveryday")
        ++ gradedAnswer(ElementId("blockchain-energy-transaction-energy-classic-answer"), "transactionEnergy", "transactionEnergyClassic")),
      ExerciseContainer(ElementId("blockchain-energy-justified-box"), key("energyJustifiedTitle"), TextInteraction.question(key("energyJustified"), ElementId("blockchain-energy-justified-answer")))))
  }

  private def summary = {
    WorkbookSection.titled(ElementId("blockchain-summary"), key("summaryTitle"), List(
      ExerciseContainer(ElementId("blockchain-summary-summary-box"), key("summaryBoxTitle"), List(ContentDisplay.text(ElementId("blockchain-summary-summary"), key("summary")))),
      ExerciseContainer(ElementId("blockchain-summary-outlook-box"), key("outlookTitle"), List(ContentDisplay.text(ElementId("blockchain-summary-outlook"), key("outlook"))))))
  }

  /** The source's flowchart: from the payer through the providers the learner enters to the recipient. */
  private val paymentFlow = FlowChainInteraction(ElementId("blockchain-trust-last-payment-flow-chain"),
    List(FlowChainPart.Fixed(WorkbookContent(key("paymentSender"))), FlowChainPart.Gap, FlowChainPart.Fixed(WorkbookContent(key("paymentRecipient")))),
    List(key("lastPaymentHint1"), key("lastPaymentHint2")))
  private val claimsTable = AnswerTableInteraction(ElementId("blockchain-intro-claims-table"), key("claimsTableTitle"),
    List("anonymous", "fast", "decentralized", "ownClaim", "ownClaim").map(key(_)),
    List("claimExplanation", "claimResearch", "claimLater").map(key(_)),
    List.fill(5)(List.fill(3)(EditableTableCell())), rowHeader = Some(key("claim")))
  private val paymentComparison = AnswerTableInteraction(ElementId("blockchain-trust-payment-comparison"), key("paymentComparisonTitle"),
    List(key("cash"), key("onlinePayment")), List(key("advantages"), key("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    hintCards = List(key("cashOrOnlineHint")))
  /** The source's example, buyer protection, is filled in. */
  private val paymentArguments = AnswerTableInteraction(ElementId("blockchain-trust-third-party-aspects"), key("paymentArgumentsTitle"),
    List("buyerProtection", "privacy", "singleFailure", "terms", "forgottenPin").map(key(_)), List(key("thirdPartyRating"), key("reason")),
    List(FixedTableCell(key("advantage")), FixedTableCell(key("buyerProtectionReason"))) :: List.fill(4)(List.fill(2)(EditableTableCell())))
  /** Task 2.1 asks for Anna's and Tom's balances. */
  private val balanceTable = AnswerTableInteraction(ElementId("blockchain-ledger-balances-anna-tom"), key("balanceTitle"),
    balancePeople.map(person => key(s"person$person")), List(key("balance")),
    balancePeople.map(person => List(EditableTableCell(Some(List(Number(BigDecimal(sourceBalances(person)))))))))
  private val storageComparison = AnswerTableInteraction(ElementId("blockchain-ledger-storage"), key("storageTitle"),
    List(key("proposalGuard"), key("proposalCopies")), List(key("advantages"), key("disadvantages")), List.fill(2)(List.fill(2)(EditableTableCell())),
    rowHeader = Some(key("proposal")), hintCards = List("ledgerProposalsHint1", "ledgerProposalsHint2", "ledgerProposalsHint3").map(key(_)))
  private val bitcoinLedger = AnswerTableInteraction(ElementId("blockchain-ledger-bitcoin-ledger"), key("bitcoinLedgerTitle"),
    List(key("signing"), key("storing")), List(key("hutPoints"), key("bitcoin")),
    List("signingHut", "storingHut").map(name => List(FixedTableCell(key(name)), EditableTableCell())), hintCards = List(key("hutPointsVsBitcoinHint")))
  private val timonEntries = AnswerTableInteraction(ElementId("blockchain-privacy-timon-entries"), key("timonTitle"),
    List(key("entry07"), key("entry08")), List(key("from"), key("to"), key("points")), List.fill(2)(List.fill(3)(EditableTableCell())))
  private val bitcoinPrivacy = AnswerTableInteraction(ElementId("blockchain-privacy-bitcoin-privacy"), key("bitcoinPrivacyTitle"),
    List(key("anonymizing"), key("acquiring")), List(key("hutPoints"), key("bitcoin")),
    List("anonymizingHut", "acquiringHut").map(name => List(FixedTableCell(key(name)), EditableTableCell())), hintCards = List(key("bitcoinPseudonymsHint")))
  private val hashTable = AnswerTableInteraction(ElementId("blockchain-hash-table"), key("hashTableTitle"),
    sourceInputs.map(n => key(s"number$n")), List(key("square"), key("hash")),
    sourceInputs.map(n => {
      val result = SquareMiddleHash.calculate(BigInt(n))
      List(EditableTableCell(Some(List(Number(BigDecimal(result.square))))), EditableTableCell(Some(List(Spelling(result.hash)))))
    }), rowHeader = Some(key("inputNumber")))
}

object CreateBlockchainWorkbook {
  /** The slides that build the source's chain figure block by block (`tools/dev/blockchain-chain-slides.py`). */
  private val ChainSlides = 5

  /** The source's rule: a block is valid when its hash starts with four zeros. */
  val sourceZeros = 4
  /** Task 5.7 enters the first seven hut point transactions into the first four blocks. */
  val miningPracticeBlocks = 4
  /** Like the source's web simulation, the blocks start empty: the learners enter the hut points themselves. */
  val emptyChain: TeachingChain = TeachingChain(List.fill(5)(TeachingBlock("")))
  /** 16⁴ hashes, written as a number or a power (`16^4`). */
  val averageAttempts: Seq[AcceptedAnswer] = List(Number(65536))
  val participants = List("Anna", "Lukas", "Sara", "Tom")
  val sourceTransfers = List(
    LedgerTransfer("Anna", "Lukas", 4), LedgerTransfer("Lukas", "Sara", 6), LedgerTransfer("Sara", "Tom", 2),
    LedgerTransfer("Anna", "Tom", 5), LedgerTransfer("Anna", "Sara", 1), LedgerTransfer("Tom", "Lukas", 12))
  val sourceBalances: Map[String, BigInt] = TeachingLedger.calculate(participants.map(_ -> BigInt(10)).toMap, sourceTransfers)
    .fold(error => throw new IllegalArgumentException(s"Invalid source ledger: $error"), identity)
  private val balancePeople = List("Anna", "Tom")
  val sourceInputs: Seq[Int] = List(42, 99, 13)
}
