package com.xnotes.english

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishStudyTest {
    @Test fun studyRouterClassifiesCommonTasksAndKeepsDictionaryLocal() {
        assertEquals(StudyTask.WORD_LOOKUP, StudyAgentRouter.classify("自由提问", "running"))
        assertEquals(StudyTask.PHRASE_EXPLANATION, StudyAgentRouter.classify("短语查询", "in spite of"))
        assertEquals(StudyTask.SENTENCE_EXPLANATION, StudyAgentRouter.classify("自动讲解", "", "They left."))
        assertEquals(StudyTask.DOCUMENT_QUESTION, StudyAgentRouter.classify("资料问答", "why", hasDocumentSearch = true))
        assertEquals(StudyTask.IMAGE_QUESTION, StudyAgentRouter.classify("先给提示", "", hasImage = true))
        assertEquals(StudyTask.NOTE_ORGANIZATION, StudyAgentRouter.classify("总结笔记选文", "", generalNotes = true))
        val route = StudyAgentRouter.route(StudyTask.WORD_LOOKUP, localDictionaryHit = true)
        assertEquals(false, route.useModel)
        assertEquals("已使用离线词典", route.label)
    }

    @Test fun unifiedResponseParserSupportsOptionalFieldsAndPlainTextFallback() {
        val parsed = StudyResponseParser.parse("""```json
            {"intent":"sentence_explanation","answer":"核心","key_points":["主干"],
             "sources":[{"id":"doc-1","location":"p.2","quote":"text"}],
             "next_actions":["保存为笔记"],"confidence":"high"}
        ```""")
        assertEquals("sentence_explanation", parsed.intent)
        assertEquals(listOf("主干"), parsed.keyPoints)
        assertEquals("doc-1", parsed.sources.single().id)
        assertEquals(listOf("保存为笔记"), parsed.nextActions)
        assertEquals("offline answer", StudyResponseParser.parse("offline answer").fallback)
    }

    @Test fun citationValidatorRejectsMissingAndOutOfRangeSources() {
        val excerpts = listOf(
            StudyExcerpt("p1", "one", StudyRange(1, 0, 1, 3)),
            StudyExcerpt("p2", "two", StudyRange(2, 0, 2, 3)),
        )
        assertEquals(setOf(1, 2), StudyCitationValidator.validIds("[1] [2] [3]", excerpts))
        assertEquals(false, StudyCitationValidator.isValid(3, excerpts))
    }

    @Test fun memorySessionIdSeparatesMaterialQuestionAndTask() {
        val first = StudyMemoryKeys.sessionId("book-a", "question-1", "DOCUMENT_QUESTION")
        assertEquals(first, StudyMemoryKeys.sessionId("book-a", "question-1", "DOCUMENT_QUESTION"))
        assertTrue(first != StudyMemoryKeys.sessionId("book-b", "question-1", "DOCUMENT_QUESTION"))
        assertTrue(first != StudyMemoryKeys.sessionId("book-a", "question-2", "DOCUMENT_QUESTION"))
        assertTrue(first != StudyMemoryKeys.sessionId("book-a", "question-1", "WORD_LOOKUP"))
    }

    @Test fun localProviderEndpointsAllowHttpWithoutRequiringAKey() {
        assertTrue(isLocalAiHost("127.0.0.1"))
        assertTrue(isLocalAiHost("10.0.2.2"))
        assertTrue(isLocalAiHost("192.168.1.20"))
        assertTrue(!isLocalAiHost("api.example.com"))
        assertEquals("http://127.0.0.1:11434/v1/chat/completions",
            englishEndpoint("http://127.0.0.1:11434/v1").toString())
        assertEquals("https://api.example.com/v1/chat/completions",
            englishEndpoint("https://api.example.com/v1").toString())
    }

    @Test fun remoteHttpProviderIsRejected() {
        runCatching { englishEndpoint("http://api.example.com/v1") }
            .onSuccess { error("remote HTTP endpoint should be rejected") }
    }

    @Test fun toolRegistryAllowsReadsAndRequiresConfirmationForWrites() {
        val registry = StudyToolRegistry.default()
        assertEquals(StudyToolAccess.READ_ONLY, registry.definition("lookup_dictionary")?.access)
        assertTrue(registry.canInvoke("lookup_dictionary", org.json.JSONObject().put("term", "garden")))
        assertTrue(!registry.canInvoke("save_note", org.json.JSONObject().put("text", "note")))
        assertTrue(registry.canInvoke("save_note", org.json.JSONObject().put("text", "note"), confirmed = true))
        assertTrue(!registry.canInvoke("missing_tool", org.json.JSONObject()))
        assertTrue(!registry.canInvoke("lookup_dictionary", org.json.JSONObject().put("path", "file://private")))
    }

    @Test fun movedCitationRequiresAnExactAndUnambiguousMatch() {
        assertEquals(8, relocateStudyQuote("Preface\nA garden.", "A garden.", 0))
        assertEquals(11, relocateStudyQuote("A garden.  A garden.", "A garden.", 11))
        assertEquals(null, relocateStudyQuote("A garden.  A garden.", "A garden.", 1))
        assertEquals(null, relocateStudyQuote("A forest.", "A garden.", 0))
    }

    @Test fun vocabularyCardUsesTheSourceSentence() {
        val passage = EnglishPassage("garden", "Spring arrived. They planted a ", " near the house. It grew.")
        assertEquals("They planted a garden near the house.", vocabularyExample(passage))
        assertEquals("", vocabularyExample(EnglishPassage("garden")))
    }

    @Test fun bookIndexRevisionReflectsSourceTextAndChapterBoundaries() {
        val original = EnglishDocument("Book", listOf(EnglishSection("Chapter", "Garden")))
        val renamed = original.copy(title = "Renamed")
        val edited = original.copy(sections = listOf(EnglishSection("Chapter", "Forest")))
        val resegmented = original.copy(sections = listOf(EnglishSection("", "Chapter\n\nGarden")))
        val revision = studyBookRevision(original)
        assertEquals(revision, studyBookRevision(renamed))
        assertEquals(original.text, resegmented.text)
        assertTrue(revision != studyBookRevision(edited))
        assertTrue(revision != studyBookRevision(resegmented))
    }

    @Test fun longSelectionPrioritizesCurrentQuestionAndNewestConversationTurn() {
        val selection = "x".repeat(16_000)
        val question = "q".repeat(AI_QUESTION_LIMIT)
        val turns = List(50) { index ->
            EnglishAiTurn(EnglishQuestion("追问", "Q$index " + "a".repeat(400)), EnglishAiAnswer(emptyList(), "b".repeat(700)))
        }
        val body = studyPrompt(EnglishPassage(selection, "x".repeat(800), "x".repeat(800)),
            EnglishQuestion("追问", question), turns, "g".repeat(500), "p".repeat(500))
        val history = body.getJSONArray("history")
        assertEquals(selection, body.getString("selection"))
        assertEquals(question, body.getString("follow_up"))
        assertTrue(history.length() in 1..11)
        assertTrue(history.getJSONObject(history.length() - 1).getString("question").startsWith("Q49 "))
    }

    @Test fun documentQuestionSendsOnlyBoundedExcerptsWithCitationIds() {
        val excerpts = List(5) {
            StudyExcerpt("Private label", "Excerpt $it", StudyRange(7, 0, 7, 10), documentUri = "content://local/file/$it")
        }
        val body = studySourcesPrompt("Where is it?", excerpts)
        assertEquals(setOf("question", "sources"), body.keys().asSequence().toSet())
        val sources = body.getJSONArray("sources")
        assertEquals(4, sources.length())
        assertEquals(4, sources.getJSONObject(3).getInt("id"))
        assertEquals("Excerpt 3", sources.getJSONObject(3).getString("text"))
        for (index in 0 until sources.length()) {
            assertEquals(setOf("id", "text"), sources.getJSONObject(index).keys().asSequence().toSet())
        }
    }

    @Test fun vocabularyReviewSchedulesRememberedAndForgottenCards() {
        assertEquals(1 to 86_400_000L, vocabularySchedule(0, true, 0))
        assertEquals(4 to 30 * 86_400_000L, vocabularySchedule(4, true, 0))
        assertEquals(0 to 600_000L, vocabularySchedule(4, false, 0))
    }

    @Test fun learningPreferenceIsOptionalAndBounded() {
        val passage = EnglishPassage("Garden")
        val question = EnglishQuestion("自动讲解")
        assertTrue(!studyPrompt(passage, question, emptyList(), "").has("learning_preference"))
        assertEquals(500, studyPrompt(passage, question, emptyList(), "", "a".repeat(501))
            .getString("learning_preference").length)
    }

    @Test fun retrievalBuildsLiteralTermsAndPreservesLocation() {
        assertEquals("\"garden\" OR \"flowers\"", studySearchExpression("Where are the garden flowers?"))
        val source = "\n\n  " + "Content about a garden. ".repeat(110)
        val chunks = studyChunks(source, "Section 2", 1, { 200 + it }, { 200 + it }).toList()
        assertTrue(chunks.size > 1)
        chunks.forEach {
            assertEquals(1, it.range.startPage)
            assertEquals(source.substring(it.range.start - 200, it.range.end - 200), it.text)
            assertEquals(it.text.trim(), it.text)
        }
    }

    @Test fun selectionExpandsToSentenceOrParagraph() {
        val text = "First sentence. Second sentence.\r\n\r\nNext paragraph."
        val at = text.indexOf("Second")
        assertEquals("Second sentence.", text.substring(expandStudyText(text, at, at + 6, false)))
        assertEquals("First sentence. Second sentence.", text.substring(expandStudyText(text, at, at + 6, true)))
    }

    @Test fun typedCitationHighlightsOnlyAUniqueMatchOnItsPage() {
        val text = "A spring.\nA garden."
        val target = com.xnotes.core.search.SearchTarget.Flow(2)
        val first = com.xnotes.core.search.TypedText(target, text) { 1 }
        val second = com.xnotes.core.search.TypedText(target, text) { 2 }
        val hit = findTypedStudyHit(listOf(first, second), 2, "A spring. A garden.")
        assertEquals(2, hit?.page)
        assertEquals(0, hit?.sourceStart)
        assertEquals(text.length, hit?.sourceEnd)
        assertEquals(null, findTypedStudyHit(listOf(second, second), 2, "A garden."))
        assertEquals(null, findTypedStudyHit(listOf(first), 2, "A garden."))
    }

    @Test fun vocabularyExampleJoinsPdfLineWrappedSentences() {
        val passage = EnglishPassage(
            selection = "research",
            before = "The company invests heavily in ",
            after = " and development, and it purchases\nits own premium vehicles.\nA second sentence.",
            hasPdfLineWraps = true,
        )
        assertEquals(
            "The company invests heavily in research and development, and it purchases its own premium vehicles.",
            vocabularyExample(passage),
        )
    }

    @Test fun vocabularyExamplePreservesParagraphBoundariesAndHyphenation() {
        val passage = EnglishPassage(
            selection = "research",
            before = "The com\u00ad\npany invests in long-\nterm ",
            after = " today.\n\nA second paragraph.",
            hasPdfLineWraps = true,
        )
        assertEquals("The company invests in long-term research today.", vocabularyExample(passage))
    }

    @Test fun requestKeepsRecentTurnsAndOlderContext() {
        val turns = List(15) { EnglishAiTurn(EnglishQuestion("追问", "Q$it"), EnglishAiAnswer(listOf(EnglishAiSection("AI 回答", listOf("A$it"))))) }
        val body = studyPrompt(EnglishPassage("题目"), EnglishQuestion("先给提示", "怎么开始"), turns, "练习")
        assertEquals(12, body.getJSONArray("history").length())
        assertEquals("Q3", body.getJSONArray("history").getJSONObject(0).getString("question"))
        assertTrue(body.getString("summary").contains("Q0"))
        assertTrue(body.getString("summary").contains("A0"))
        assertEquals("题目", body.getString("selection"))
        assertEquals("练习", body.getString("goal"))
    }

    @Test fun visionDoesNotAttachImageToTextRequests() {
        assertEquals("question", studyUserContent("question", null))
        val image = "data:image/jpeg;base64,AA=="
        val content = studyUserContent("question", image) as org.json.JSONArray
        assertEquals(image, content.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test fun longSectionsKeepStableOffsetsAndBoundedParts() {
        val first = ("A paragraph with ordinary words.\n\n").repeat(1700)
        val book = EnglishDocument("Book", listOf(EnglishSection("First", first), EnglishSection("Next", "Last.")))
        assertEquals("Next", book.text.substring(book.chapterOffsets[1]).substringBefore('\n'))
        assertTrue(book.partOffsets.size > 2)
        assertTrue((book.partOffsets + book.text.length).zipWithNext().all { (start, end) -> end - start <= 24_002 })
    }

    @Test fun softWrapsDoNotDeleteRealHyphens() {
        assertEquals("continued\nwell-\nknown", joinPdfLines("con\u00ad\ntinued\nwell-\nknown"))
    }

    @Test fun responseUsesKnownSectionsAndHandlesPlainText() {
        val ai = EnglishStudyAi()
        val result = ai.parseEnglishAnswer("""{"explanation":"Meaning","examples":["Example",42],"other":"Ignore"}""")
        assertEquals(listOf(listOf("Meaning"), listOf("Example")), result.sections.map { it.lines })
        assertEquals("Plain reply", ai.parseEnglishAnswer("Plain reply").fallback)
    }
}
