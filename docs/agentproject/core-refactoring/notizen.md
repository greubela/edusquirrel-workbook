# Core-Durchgang – Arbeitsnotizen (Claude)
Legende: [K] = klein, sofort umsetzen; [G] = größerer Kandidat (Liste)

## core/util, util, util/logging
- [K] CodeStringBuilderMutable: case class mit var-Zustand (equals/copy auf mutablem Builder sinnlos) -> class; changeForEach mit var -> foldLeft.
- [K] Logger.logFromExternal*: `other.replace("\\s+","")` ist literales replace (kein Regex), wirkungslos -> nur trim.nonEmpty; beide Varianten Duplikat -> eine private Methode.
- [K] Logger.logExceptionInfo: Parameter expectedBecause ungenutzt.
- [K] Logger.formatPerformance: "%"-Ausgabe ohne *100 (Bug), seltsamer Text.
- [K] TimeAndNamePrefixedLogger.prefixLevel = LoggingLevel.toString (Duplikat). SyncLogger: unerreichbarer `case _`, Tippfehler `''` in syncDestStr.
- [K] PrintToStdLogger: vier Map[LoggingLevel,Boolean] -> Set[LoggingLevel] (kleiner).
## vm/BeProgram
- [K] createSimpleFunc (2x), createOneParFunc, miniProgram, miniProgramExpression: ohne Aufrufer in main; PythonParserSpec hat eigene Kopie von miniProgramExpression -> entfernen.
## core/util/crypto: ok.
## datastructures/storage
- [K] EvaDataCache: getCurrentElementStatus(loadIfNotPresent ungenutzt), informAboutExistingFuture, getSyncIfInCache, loadAllAsFuture(2x)+loadEach, loadIntoVariable: ohne Aufrufer (auch Tests). statusSnapshot, cacheCopy, removeFromCache(+DeletedRequest, CacheElementStatus): nur Tests.
- [K] CacheFunction.canExecuteSync ungenutzt. CacheElementStatus: parameterlose case classes -> case objects (falls bleibt).
- [K] `lazy val syncLock = this` + verschachtelte cachedRequests.synchronized (zweites Lock-Objekt) -> ein Lock.
## datastructures/state
- [K] FailureInfo: auskommentierter Block; AsyncDataState: auskommentiertes mapTry; ObservableValueImpl: auskommentierte printlns.
- [K] CombinedObservableValue / CombinedSequenceObservableValue (/ DerivedObservableValue): identische 8 Weiterleitungen an outObs -> gemeinsamer Trait.
- [K] ObservableValue.addObserver/addNextChangeObserver: gleicher Try-Handler zweimal; Magic Priority 10000 an 5 Stellen -> Konstante.
## datastructures/user, chat, file, font
- [K] Bytes->Hex zweimal implementiert (Sha256.hex inline, User.SingleAccessToken.generateSecureToken) -> eine Funktion.
- [K] FileDescription.scala: großer auskommentierter Block am Ende; MessengerModel: auskommentierte Zeilen.
- [K] User.createNewUser(firstName,lastName,mail) prüfen; AppFont.AnonymousPro def vs val.
## datastructures/graph: nur Evakuierung -> ausgelassen (Eva-Thread)
## datastructures/tree, uml
- [K] Tree.entries mit mutable.Set; mapWithEnrichedContext ohne Aufrufer; TreeContext.accessParentResult ohne Aufrufer.
- [K] NodeBasedTreeImpl.removePosition/getSubtreeInclLevel: gleiche Filter-Rekursion -> private filterNodes.
- [K] UmlClassDiagram: `classes.find(_.name == key.className)` 4x -> private classOf(key).
## datastructures/matrix: nur Evakuierung (eva2) -> nach Eva-Umbau: Direction vs Neighbourhood doppelte Nachbar-Offsets; PositionInMatrix `unused`-Parameter + handgeschriebener hashCode; auskommentierter Code.
## datastructures/geometry
- [K] Point.fromDoublePoint(x: Double, y: Int) ohne Aufrufer; doubleToT: Parameter divideBy ungenutzt; Bounds.cornerPoints/areaString, Dimension.withoutOffset, Point.asDimension ohne Aufrufer.
- [K] Bounds.thatContainsAll: println-Warnung bei leerer Liste statt Option.
## datastructures/color
- [K] AppColor-Objekt nur auskommentierter Code -> entfernen. RGBColor: auskommentierte Zeilen.
- [K] WebColorHexString / WebColorNamed: assert, webStyleHexString, toRGB, toHSB, toWebColor identisch -> in WebColor-Trait.
- [K] RGBColor.toHSB: var-lastig (min/max per Hand) -> vals; toHex per Nibble -> Hex-Hilfsfunktion.
## datastructures/language
- [K] Sprachkürzel dreifach: HumanLanguage.nameAbbr (ungenutzt, Russisch fälschlich "UK"), AppLanguage.turtleStitchLangMap (ungenutzt), LanguageMapInputSource.languageByEvaFileSuffix -> ein Feld am HumanLanguage (Dateikürzel), Map daraus ableiten.
- [K] AppLanguage.default() dupliziert LanguageSelection.defaultHuman (Aufrufer: JavaScopes, PythonScopes, client ultrichdemo).
- [K] LanguageMap.withFallback wiederholt die Gewinner-Regel von contentIn (covers + maxBy specificity) -> eine private Funktion. Doppelter Doc-Kommentar bei universal.
- [K] println statt Logger: LanguageMapSourceFileBased.forEvaFile, LanguageMapIdResolver.resolveEntry, WorkbookContent.apply(str) ("UGLY WARN").
## core/util/io
- [K] ConstructorLikeSerializer (Trait).deserialize wiederholt object.deserialize(str, reader, order, name) (gleiche require-Prüfung) -> Trait ruft Objekt-Funktion.
- [K] TypeConverter.singleValueMap ohne Aufrufer; Tippfehler outputAfterOpteration; trySerialize/tryDeserialize ≈ tryConvertToO/I.
- [G] Zwei verschiedene "constructor-like"-Formate: Serializer.constructorLikeSerializer (Name(text)) und ConstructorLikeSerializer (JSON-Felder) -> Benennung/Vereinheitlichung prüfen.
- zip/TarGz: sauber, teilen sich Helfer.
## vectorShapes/svg
- [K] Double->T dreifach: Point.doubleToT, SvgPathBuilderRelativeCoords.doubleToT (Kopie), SvgPathBuilder.fromDouble -> nur Point.doubleToT (ungenutzte Parameter divideBy/maxDiv weg).
- [K] num() (Zahl ohne Nullen) doppelt: SvgPathBuilderCommand und SvgPathBuilderImmutable.
- [K] SvgPathBuilder.scala: großer auskommentierter Block + markSpot-Kommentar; SvgPath auskommentierte Zeile.
- [K] SvgPathBuilderRelativeCoords: Warnung ohne s-Interpolator (Bug), quadratic checkDim mit vertauschten Argumenten; nur von Test-Fixtures benutzt.
- [K] TurtlePathBuilder.apply() wiederholt apply(start, cmds, heading).
## vectorShapes/abstractions, config, atomar
- [K] ohne Aufrufer: AppShapeCompositeControl.ResizingBehavior, minimumRenderingDimension, positionAligned; AppShapeElementConfig.turtleSegment; auskommentierte Zeilen (useCustomMargin, defaultMargin, renderPath).
- [K] AppShapeRenderingConfig: appFont ("Calibri", todo), renderingLanguage, colorPalette prüfen ob genutzt.
- [G] EvaDataCache: nach Entfernen von loadIntoVariable beobachtet niemand mehr den State[AsyncDataState] je Eintrag -> per-Eintrag-State (emptyAsyncState, getVariable, outputVar.set) ganz entfernen; statusSnapshot/cacheCopy/removeFromCache/DeletedRequest/CacheElementStatus nur von Tests benutzt.
## vectorShapes/blocks
- [G] BeExpressionBlocks.Keywords: Blocktexte ("if _", "repeat _ times", …) in 8 Sprachen fest im Code statt in den Sprachdateien (Language Maps).
- [G] Schichtung: core.datastructures.vectorShapes.blocks hängt von vm (BeExpression, ProgrammingStateConverter.fragment) ab -> Blockdarstellung der VM gehört nach vm (z. B. vm/blocks), datastructures bleibt generisch.
- [K] ohne Aufrufer: BlockPaths.buildCommandShape, buildCreateStructureShape, FlowDecorationPaths.controlArrowCrossDown.

## vm (code, controlflow, io, static, naming, types, test)
- [K, PR 2] toJavaStyleLines / BeSegmentedCodeElement / ControlFlowType / ControlFlowInfo / BeRenderingLine: ganzes Teilsystem nur von Tests benutzt -> entfernt.
- [K, PR 2] BeExpression: println("[WARN] ...") als Default für staticInformationExpression -> neutraler Default (BeExpressionStaticInformation.empty), 5 identische Overrides entfernt; getDefinitions (unbenutzt) entfernt.
- [K, PR 2] Auskommentierter Code (BeWhile, BeIfElse, BeDefineFunction, BeDataType, BeChildRole, CodeLexer), leere Companions, BeDefineClass.fromLanguageMap (Alias), no-op asInstanceOf.
- [K, PR 2] Unbenutzt: CoreLibrary.operatorDefinitionsBySymbolAndArity, SystemIntrinsics.printInline, BeTestResult.hasPassed, NamingStyle.stringToParts + AllcapsSchool (nur Tests).
- [G] vm.test.BeTestSuite/SampleBeTest hängen an workbook.interactions.programming (Schichtung vm -> workbook umgedreht). SampleBeTest ist persistiert (@key), daher nicht einfach löschbar.
- [G] CoreLibrary TODO: Membership-Operatoren (in / not in) "sobald Listen existieren" – Listen/Sets existieren inzwischen (ListContains, SetContains).
- [G] BeDataType.Error mit "// todo" ohne Beschreibung.
- [G] workbook/content/wip: reflections(...) und reflectionTable(...) dreifach kopiert (Blockchain, ImageRecognition, Phishing) -> gemeinsamer Helfer in WorkbookCreator / AnswerTableInteraction.editable(...).

## workbook, distribution, vm/conversion (Scans: println, Duplikate, Weiterleitungen, Unbenutztes)
- [K, PR 931] instructionLabeledPair (Alias), AnswerTableInteraction.editable, println in Bounds/WorkbookContent/ExecutionClient, Altkommentare, unbenutzte Member (toStringRegularJson, getInfoString, timestampLatestTest, ChoiceState.lastEvent/currentlySelected, hiddenCount, shapeNames, forIds, outerContext).
- [K, PR 929] Debug-println in BlockPaths und AppShapeElementConfig.
- [G] println ohne Logger: LanguageMapIdResolver.resolveEntry und LanguageMapSourceFileBased.forEvaFile haben keinen Logger zur Hand -> Logger durchreichen (Signaturänderung über mehrere Aufrufer).
- [G] Phasenwechsel-Kopien: NormalizeJava/AdjustJavaUnsupported und AdjustPythonUnsupported bauen jeden unveränderten Knoten von Hand neu (JavaComment(span, text) => JavaComment(span, text) …), weil JavaAstRewrite/PythonAstRewrite die Phase behalten. Ein generisches "rephase"-Traversal (Phase ist nur ein Typparameter) würde ~150 Zeilen je Sprache sparen.
- [G] WorkbookFactory: `private var id`-Zähler (State-Regel) und zwei "todo remove default value" (languages, estimatedDurations).
- [G] facades/internal: CodeMirrorChangeMarks und CodeMirrorStatementMarks teilen das StateField/Effect-Gerüst -> gemeinsamer Helfer für "Markierungen per Effect setzen".
- Bewusst gelassen: ProgrammingStateConverter leitet an private[conversion]-Objekte weiter (öffentliche Grenze der Pipeline, kein Alias).

## client, server, worker
- [K, PR 4] Unbenutzt: Timing, syncCacheLogger, debugFuncLogger, FullImage.DataSourceImage, SimpleWebEditor.editorId, lineCssStr x3 + getCssString, isInteraction, clsStringTitle, fitEditorToContainer + SnapCanvasLayout.fit. Server: AccountRows.parseDatabaseTimestamp (Weiterleitung auf SqlStatements.instant).
- [G] Snap-Bühnenspiegel: runGreenFlagOnStage / setGreenFlagStepMs werden nie aufgerufen -> SnapStageMirror (Stepping + Spiegeln auf Canvas) ist unerreichbar; entweder anschließen (Run-Panel) oder entfernen. Entscheidung Andre.
- [G] ultrichdemo: State-Regel verletzt (FeedbackSubmissionTracker mit private var revision/nextId/active; FeedbackDemoElement var feedbackContext/typingHandle; BlockFeedbackService var-Zähler), println-Logging (MlTrainingLogger, BlockFeedbackSignals), BlockFeedbackExerciseRegistry (~1500 Zeilen) mit stark wiederholten Konfigurationsblöcken.
- [G] server/BackendServer: Start-/Stopp-Meldungen per println statt Logger.
- [G] client HtmlExerciseContainerRenderer: Renderfehler per println("err: ...") statt Logger.
