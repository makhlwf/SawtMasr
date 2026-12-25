package com.sawtmasr.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** v2.0.0: provider wire formats, regions, migration defaults, customization. */
class ProvidersTest {

    @Test fun googleNewsUrlsPerRegionAndCategory() {
        val eg = Regions.byId("eg")
        assertEquals("https://news.google.com/rss?hl=ar&gl=EG&ceid=EG:ar",
            GoogleNews.url(eg, Categories.byId("top")))
        assertEquals(
            "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=ar&gl=EG&ceid=EG:ar",
            GoogleNews.url(eg, Categories.byId("sports")))
        val gb = Regions.byId("gb_en")
        assertEquals("https://news.google.com/rss?hl=en-GB&gl=GB&ceid=GB:en",
            GoogleNews.url(gb, Categories.byId("top")))
        val ly = Regions.byId("ly")
        assertTrue(GoogleNews.url(ly, Categories.byId("nation")).contains("gl=LY"))
        // All required Arabic countries + English + extra languages exist.
        val ids = Regions.all.map { it.id }.toSet()
        listOf("eg", "ly", "sa", "ae", "qa", "kw", "om", "bh", "jo", "ps", "lb",
            "sy", "iq", "ye", "sd", "ma", "dz", "tn", "mr", "global_ar",
            "us_en", "gb_en", "ca_en", "au_en", "in_en", "global_en",
            "fr_fr", "es_es", "de_de", "tr_tr", "ur_pk", "hi_in", "id_id", "pt_br")
            .forEach { assertTrue("missing region $it", it in ids) }
        assertEquals(9, Categories.all.size)
    }

    @Test fun migrationDefaultsPreserveExistingInstalls() {
        // Existing (onboarded) install: Egypt, Egyptian dialect, curated
        // sources only (Google News off) — exactly the v1.1.0 behaviour.
        assertEquals("eg", MigrationDefaults.regionId(true, null))
        assertEquals("egyptian", MigrationDefaults.dialect(true, null))
        assertFalse(MigrationDefaults.googleNewsEnabled(true, null))
        assertTrue(MigrationDefaults.style(true, null).contains("Egyptian"))
        // New install: general defaults, Google News on, فصحى/عام.
        assertEquals("msa", MigrationDefaults.dialect(false, null))
        assertTrue(MigrationDefaults.googleNewsEnabled(false, null))
        assertFalse(MigrationDefaults.style(false, null).contains("Egyptian"))
        // Stored values always win.
        assertEquals("ly", MigrationDefaults.regionId(true, "ly"))
        assertEquals("english", MigrationDefaults.dialect(true, "english"))
        assertTrue(MigrationDefaults.googleNewsEnabled(true, true))
    }

    @Test fun chatRequestAndResponseParsing() {
        val body = OpenAiWire.chatRequestBody("gpt-4o-mini", "prompt text", 0.2, 0.9, 500)
        assertEquals("gpt-4o-mini", body.getString("model"))
        assertEquals("user", body.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals(0.2, body.getDouble("temperature"), 0.001)
        assertEquals(0.9, body.getDouble("top_p"), 0.001)
        assertEquals(500, body.getInt("max_tokens"))
        val plain = OpenAiWire.chatRequestBody("m", "p")
        assertFalse(plain.has("top_p")); assertFalse(plain.has("max_tokens"))

        val resp = JSONObject("""{"choices":[{"message":{"role":"assistant",
            "content":"{\"intro\":\"hi\"}"}}]}""")
        assertEquals("{\"intro\":\"hi\"}", OpenAiWire.parseChatText(resp))
        // Content-parts array form (some gateways).
        val parts = JSONObject("""{"choices":[{"message":{"content":
            [{"type":"text","text":"abc"},{"type":"text","text":"def"}]}}]}""")
        assertEquals("abcdef", OpenAiWire.parseChatText(parts))
        try {
            OpenAiWire.parseChatText(JSONObject("{}")); fail("should throw")
        } catch (e: ApiException) { assertTrue(e.message!!.isNotBlank()) }
    }

    @Test fun modelsListParsing() {
        val resp = JSONObject("""{"data":[{"id":"llama3.1"},{"id":"gpt-4o-mini"},
            {"id":"llama3.1"},{"name":"no-id"}]}""")
        assertEquals(listOf("gpt-4o-mini", "llama3.1"), OpenAiWire.parseModels(resp))
        assertEquals(emptyList<String>(), OpenAiWire.parseModels(JSONObject("{}")))
    }

    @Test fun speechAndElevenLabsRequestBodies() {
        val body = OpenAiWire.speechRequestBody(
            "gpt-4o-mini-tts", "coral", "hello", 1.25f, "calm presenter")
        assertEquals("mp3", body.getString("response_format"))
        assertEquals("coral", body.getString("voice"))
        assertEquals(1.25, body.getDouble("speed"), 0.001)
        assertEquals("calm presenter", body.getString("instructions"))
        // tts-1 rejects instructions: must be omitted.
        val legacy = OpenAiWire.speechRequestBody("tts-1", "alloy", "hi", 1.0f, "calm")
        assertFalse(legacy.has("instructions"))
        assertFalse(legacy.has("speed"))
        val wav = OpenAiWire.speechRequestBody("tts-1", "alloy", "hi", 1.0f, "", "wav")
        assertEquals("wav", wav.getString("response_format"))

        val eleven = OpenAiWire.elevenLabsBody("مرحبا", "eleven_multilingual_v2")
        assertEquals("مرحبا", eleven.getString("text"))
        assertEquals("eleven_multilingual_v2", eleven.getString("model_id"))
        assertTrue(eleven.has("voice_settings"))
    }

    @Test fun extraHeadersParsing() {
        assertEquals(mapOf("X-Api-Version" to "2", "HTTP-Referer" to "https://x"),
            OpenAiWire.parseExtraHeaders("X-Api-Version: 2\nHTTP-Referer: https://x"))
        assertEquals(mapOf("X-Test" to "1"),
            OpenAiWire.parseExtraHeaders("""{"X-Test":"1"}"""))
        assertEquals(emptyMap<String, String>(), OpenAiWire.parseExtraHeaders(""))
        assertEquals(emptyMap<String, String>(), OpenAiWire.parseExtraHeaders("garbage"))
    }

    @Test fun providerErrorMappingArabic() {
        val badKey = ProviderErrors.http("OpenAI", "gpt-4o-mini", 401,
            """{"error":{"message":"Incorrect API key"}}""")
        assertTrue(badKey.contains("المفتاح") || badKey.contains("مفتاح"))
        assertTrue(badKey.contains("Incorrect API key"))
        val notFound = ProviderErrors.http("Groq", "nope-model", 404, "{}")
        assertTrue(notFound.contains("nope-model"))
        assertTrue(ProviderErrors.http("DeepSeek", "m", 429, "{}").contains("حد استخدام"))
        assertTrue(ProviderErrors.http("Mistral", "m", 503, "{}").contains("503"))
        val local = ProviderErrors.io("Ollama (محلي)", "http://localhost:11434/v1",
            java.net.ConnectException("refused"))
        assertTrue(local.contains("السيرفر المحلي"))
        assertTrue(local.contains("localhost"))
    }

    @Test fun customFeedsMigrationAndRoundTrip() {
        val migrated = CustomFeeds.parse("[]", "https://example.com/rss")
        assertEquals(1, migrated.size)
        assertEquals("https://example.com/rss", migrated[0].url)
        assertTrue(migrated[0].on)
        val feeds = listOf(
            CustomFeed("a", "مصدر أ", "https://a.example/rss", true),
            CustomFeed("b", "مصدر ب", "https://b.example/feed", false))
        val back = CustomFeeds.parse(CustomFeeds.serialize(feeds), "")
        assertEquals(feeds, back)
    }

    @Test fun opmlRoundTrip() {
        val feeds = listOf(
            CustomFeed("a", "بي بي سي & أخبار", "https://feeds.bbci.co.uk/arabic/rss.xml", true),
            CustomFeed("b", "DW", "https://rss.dw.com/xml/rss-ar-all", true))
        val opml = Opml.build(feeds)
        val parsed = Opml.parse(opml)
        assertEquals(2, parsed.size)
        assertEquals("بي بي سي & أخبار", parsed[0].name)
        assertEquals(feeds[1].url, parsed[1].url)
        // Folder outlines without xmlUrl are ignored.
        val nested = """<opml><body><outline text="Folder">
            <outline type="rss" text="X" xmlUrl="https://x.example/rss"/>
            </outline></body></opml>"""
        assertEquals(1, Opml.parse(nested).size)
        assertEquals(0, Opml.parse("not opml").size)
    }

    @Test fun promptTemplatingAndContract() {
        val rendered = PromptTemplates.render(
            "Write in {dialect}, tone {tone}, region {region}. Items: {items}",
            mapOf("dialect" to "MSA", "tone" to "calm", "region" to "ليبيا",
                "items" to "1. خبر"))
        assertEquals("Write in MSA, tone calm, region ليبيا. Items: 1. خبر", rendered)
        val ensured = PromptTemplates.ensureBriefingContract("custom prompt")
        assertTrue(ensured.contains("\"stories\""))
        assertEquals("has {\"stories\":[]}",
            PromptTemplates.ensureBriefingContract("has {\"stories\":[]}"))
        assertTrue(PromptTemplates.ensureOneContract("x").contains("\"spoken\""))
    }

    @Test fun urlTemplatesAndGoogleSearch() {
        val ly = Regions.byId("ly")
        assertEquals("https://example.com/rss?hl=ar&gl=LY&q=%D8%A7%D9%84%D8%B0%D9%83%D8%A7%D8%A1",
            UrlTemplates.resolve("https://example.com/rss?hl={lang}&gl={country}&q={query}",
                ly, "الذكاء"))
        val feed = UrlTemplates.googleSearchFeed("الذكاء الاصطناعي", ly)
        assertTrue(feed.url.startsWith("https://news.google.com/rss/search?q="))
        assertTrue(feed.url.contains("gl=LY"))
        assertTrue(feed.name.contains("الذكاء الاصطناعي"))
    }

    @Test fun fallbackSelectionOrder() {
        val profiles = listOf(
            ProviderProfile("p1", "أول", "openai", "https://a", "m1"),
            ProviderProfile("p2", "ثاني", "groq", "https://b", "m2"),
            ProviderProfile("p3", "ثالث", "custom", "https://c", "m3"))
        val order = ProviderProfiles.fallbackOrder("", listOf("p2", "p1", "p2", "missing"),
            profiles)
        assertEquals(listOf("p2", "p1"), order.map { it.id })
        // Round-trip serialization.
        val back = ProviderProfiles.parse(ProviderProfiles.serialize(profiles))
        assertEquals(profiles.map { it.id }, back.map { it.id })
        assertEquals("https://b", back[1].baseUrl)
    }

    @Test fun extraBodyMerging() {
        val base = JSONObject().put("model", "m").put("temperature", 0.4)
        val merged = BodyMerge.merge(base, """{"reasoning_effort":"low","temperature":0}""")
        assertEquals("low", merged.getString("reasoning_effort"))
        assertEquals(0, merged.getInt("temperature"))
        assertEquals("m", merged.getString("model"))
        // Invalid extra JSON leaves the body untouched.
        val untouched = BodyMerge.merge(JSONObject().put("a", 1), "not json")
        assertEquals(1, untouched.getInt("a"))
    }

    @Test fun settingsExportImportRoundTripNoKeysByDefault() {
        val values = mapOf<String, Any?>(
            "regionId" to "ly", "storyCount" to 15, "daily" to true, "speed" to 1.25f)
        val exported = SettingsBackup.build(values, includeKeys = false,
            keys = mapOf("gemini" to "SECRET-KEY"))
        assertFalse(exported.contains("SECRET-KEY"))
        val parsed = SettingsBackup.parse(exported)!!
        assertEquals("ly", parsed.values["regionId"])
        assertEquals(15, (parsed.values["storyCount"] as Number).toInt())
        assertEquals(true, parsed.values["daily"])
        assertTrue(parsed.keys.isEmpty())
        val withKeys = SettingsBackup.build(values, includeKeys = true,
            keys = mapOf("gemini" to "SECRET-KEY"))
        assertEquals("SECRET-KEY", SettingsBackup.parse(withKeys)!!.keys["gemini"])
        assertNull(SettingsBackup.parse("""{"format":"other"}"""))
        assertNull(SettingsBackup.parse("garbage"))
    }

    @Test fun chunkSplitting() {
        val text = (1..10).joinToString(" ") { "دي جملة رقم $it في النشرة الطويلة." }
        val parts = ChunkSplitter.splitText(text, 60)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 70 })
        assertEquals(listOf(text), ChunkSplitter.splitText(text, 0))
        val chunks = ChunkSplitter.splitChunks(
            listOf(Chunk("خبر", "مصدر", text, "")), 60)
        assertTrue(chunks.size > 1)
        assertTrue(chunks[0].title.contains("(1/"))
    }

    @Test fun errorLogScrubbing() {
        val scrubbed = ErrorLog.scrub(
            "failed with api_key=sk-1234567890abcdef and Bearer abcdefghij")
        assertFalse(scrubbed.contains("sk-1234567890abcdef"))
        assertFalse(scrubbed.contains("abcdefghij"))
        assertFalse(ErrorLog.scrub("key AIzaSyD1234567890abcdefghij")
            .contains("AIzaSyD1234567890abcdefghij"))
    }

    @Test fun providerConfigReadiness() {
        val ollama = ProviderConfig("ollama", "Ollama", "http://localhost:11434/v1",
            "", "llama3.1", keyOptional = true)
        assertTrue(ollama.ready("sum")); assertTrue(ollama.isLocal)
        val noKey = ProviderConfig("openai", "OpenAI", "https://api.openai.com/v1",
            "", "gpt-4o-mini")
        assertFalse(noKey.ready("sum"))
        assertTrue(noKey.missingAr("sum").contains("مفتاح"))
        val android = ProviderConfig("android", "صوت الجهاز", "", "", "",
            keyOptional = true)
        assertTrue(android.ready("tts"))
        val elevenNoVoice = ProviderConfig("elevenlabs", "ElevenLabs",
            "https://api.elevenlabs.io/v1", "key", "eleven_multilingual_v2", voice = "")
        assertFalse(elevenNoVoice.ready("tts"))
        assertTrue(elevenNoVoice.missingAr("tts").contains("Voice ID"))
    }

    @Test fun stringResourcesCompleteAcrossLocales() {
        // Guard: values-en must define exactly the same keys as values.
        val resDir = listOf(
            java.io.File("src/main/res"), java.io.File("app/src/main/res"))
            .firstOrNull { it.exists() } ?: return
        fun keys(dir: String): Set<String> {
            val f = java.io.File(resDir, "$dir/strings.xml")
            if (!f.exists()) return emptySet()
            return Regex("""<string name="([^"]+)"""").findAll(f.readText())
                .map { it.groupValues[1] }.toSet()
        }
        assertEquals(keys("values"), keys("values-en"))
        assertTrue(keys("values").isNotEmpty())
    }

    @Test fun catalogSourcesAreGroupedAndUnique() {
        val ids = Sources.presets.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(Sources.presets.all { it.group in listOf("eg", "ar", "en") })
        assertTrue(Sources.presets.count { it.group == "ar" } >= 10)
        assertTrue(Sources.presets.count { it.group == "en" } >= 15)
        // Dead feeds are not shipped.
        assertFalse(ids.contains("youm7_breaking"))
        // Original Egypt defaults unchanged.
        assertTrue(Sources.presets.first { it.id == "masrawy_egypt" }.defaultOn)
        assertTrue(Sources.presets.first { it.id == "masrawy_economy" }.defaultOn)
    }
}
