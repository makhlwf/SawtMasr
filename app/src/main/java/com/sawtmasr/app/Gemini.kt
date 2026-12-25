package com.sawtmasr.app

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class Chunk(val title: String, val source: String, val text: String, val link: String)

class ApiException(message: String) : Exception(message)

object Net {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
    const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36 SawtAkhbar/2.0"

    fun getText(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA)
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ApiException("HTTP ${r.code}")
            val bytes = r.body.bytes()
            // charset: honour header, else UTF-8 with Windows-1256 fallback check
            val ct = r.header("Content-Type") ?: ""
            val cs = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(1)
            return try { String(bytes, charset(cs ?: "UTF-8")) }
            catch (e: Exception) { String(bytes, charset("windows-1256")) }
        }
    }

    fun getHtml(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,*/*").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ApiException("HTTP ${r.code}")
            val all = r.body.bytes()
            val bytes = if (all.size > 2_000_000) all.copyOf(2_000_000) else all
            return String(bytes, Charsets.UTF_8)
        }
    }
}

object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models"

    private fun post(model: String, apiKey: String, body: JSONObject): JSONObject {
        val req = Request.Builder()
            .url("$BASE/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        Net.client.newCall(req).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) {
                val msg = try { JSONObject(text).getJSONObject("error").optString("message") } catch (e: Exception) { "" }
                throw ApiException(when (r.code) {
                    400 -> tr("Gemini رفض الطلب (400). ${msg.take(200)}",
                        "Gemini rejected the request (400). ${msg.take(200)}")
                    401, 403 -> tr("مفتاح الـ API اترفض (${r.code}). اتأكد إن المفتاح صح من الإعدادات. ${msg.take(160)}",
                        "The API key was rejected (${r.code}). Check that the key is correct in Settings. ${msg.take(160)}")
                    404 -> tr("النموذج '$model' مش موجود (404). اختر نموذج تاني من الإعدادات.",
                        "The model '$model' was not found (404). Choose another model in Settings.")
                    429 -> tr("وصلت لحد استخدام Gemini (429). استنى شوية وحاول تاني، أو استخدم نموذج أرخص.",
                        "You have reached the Gemini usage limit (429). Wait a little and try again, or use a cheaper model.")
                    else -> tr("خطأ من Gemini (${r.code}). ${msg.take(200)}",
                        "Error from Gemini (${r.code}). ${msg.take(200)}")
                })
            }
            return JSONObject(text)
        }
    }

    private fun firstText(resp: JSONObject): String {
        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: throw ApiException(tr("Gemini مرجعش أي محتوى.", "Gemini returned no content."))
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.optJSONObject(i)?.optString("text") ?: "")
        if (sb.isBlank()) throw ApiException(tr("Gemini رجع نص فاضي.", "Gemini returned an empty script."))
        return sb.toString()
    }

    /** Raw text completion (shared by the summarizer dispatcher). */
    fun complete(apiKey: String, model: String, prompt: String): String {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject()
                .put("responseMimeType", "application/json").put("temperature", 0.4))
        return firstText(post(model, apiKey, body))
    }

    /** Model list for test-connection / fetch-models (no generation cost). */
    fun fetchModels(apiKey: String): List<String> {
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200")
            .header("x-goog-api-key", apiKey).build()
        try {
            Net.client.newCall(req).execute().use { r ->
                val text = r.body.string()
                if (!r.isSuccessful)
                    throw ApiException(ProviderErrors.http("Gemini", "", r.code, text))
                val arr = JSONObject(text).optJSONArray("models") ?: JSONArray()
                return (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.optString("name")
                        ?.removePrefix("models/")?.takeIf { it.isNotBlank() }
                }.sorted()
            }
        } catch (e: ApiException) { throw e }
        catch (e: java.io.IOException) {
            throw ApiException(ProviderErrors.io("Gemini",
                "https://generativelanguage.googleapis.com", e))
        }
    }

    /** Stage 1: summarizer LLM -> structured spoken script chunks. */
    fun summarize(apiKey: String, model: String, stories: List<Story>, dialect: String, tone: String): List<Chunk> =
        parseScript(complete(apiKey, model, ScriptPrompts.briefing(stories.map { it.cleaned() }, dialect, tone)), stories.map { it.cleaned() })

    fun parseScript(raw: String, stories: List<Story>): List<Chunk> {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        try {
            val o = JSONObject(cleaned)
            val chunks = mutableListOf<Chunk>()
            o.optString("intro").takeIf { it.isNotBlank() }?.let { chunks.add(Chunk(tr("المقدمة", "Intro"), tr("صوت الأخبار", "Sawt Al-Akhbar"), FeedParser.cleanText(it), "")) }
            val arr = o.optJSONArray("stories") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val idx = item.optInt("index", i + 1) - 1
                val spoken = item.optString("spoken")
                if (spoken.isBlank()) continue
                val st = stories.getOrNull(idx)
                chunks.add(Chunk(st?.title ?: tr("خبر ${i + 1}", "Story ${i + 1}"), st?.source ?: "", FeedParser.cleanText(spoken), st?.link ?: ""))
            }
            o.optString("outro").takeIf { it.isNotBlank() }?.let { chunks.add(Chunk(tr("الخاتمة", "Outro"), tr("صوت الأخبار", "Sawt Al-Akhbar"), FeedParser.cleanText(it), "")) }
            if (chunks.size >= 2) return chunks
        } catch (e: Exception) { /* fall through to plain text */ }
        // Fallback: treat whole reply as one chunk so the user still hears something.
        return listOf(Chunk(tr("النشرة", "Briefing"), tr("صوت الأخبار", "Sawt Al-Akhbar"), FeedParser.cleanText(cleaned), ""))
    }

    /**
     * Stage 1 for ONE story (latest-news screen): a short spoken summary of a
     * single item, reusing the same dialect/tone rules as the daily briefing.
     * [story].description should already carry the best available text
     * (extracted article body when we have it, else the feed summary).
     */
    fun summarizeOne(apiKey: String, model: String, story: Story, dialect: String, tone: String): String =
        parseOneSummary(complete(apiKey, model, ScriptPrompts.one(story.cleaned(), dialect, tone)), story.cleaned(), dialect)

    /**
     * Parse a single-story summary reply; fall back to plain text, then to
     * the feed text. The spoken fallback prefix follows the output
     * language/dialect, not the UI language. Pure — unit-testable.
     */
    fun parseOneSummary(raw: String, story: Story, dialect: String = ""): String {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        try {
            val spoken = JSONObject(cleaned).optString("spoken").trim()
            if (spoken.isNotBlank()) return FeedParser.cleanText(spoken)
        } catch (e: Exception) { /* fall through */ }
        if (cleaned.isNotBlank() && !cleaned.startsWith("{")) return FeedParser.cleanText(cleaned)
        val cleanStory = story.cleaned()
        val body = if (cleanStory.description.isNotBlank()) "${cleanStory.title}. ${cleanStory.description}" else cleanStory.title
        val prefix = when (dialect) {
            "english" -> "According to"
            "french" -> "Selon"
            "spanish" -> "Según"
            "german" -> "Laut"
            "turkish" -> "Kaynak:"
            "urdu" -> "بمطابق"
            "hindi" -> "के अनुसार"
            "indonesian" -> "Menurut"
            "portuguese" -> "Segundo"
            else -> "بحسب"
        }
        return "$prefix ${cleanStory.source}: $body"
    }

    /** Local no-AI script (used when no API key yet, so stories/transcript still work). */
    fun localScript(stories: List<Story>, dialect: String = "msa",
                    greeting: String = "", signOff: String = ""): List<Chunk> {
        // Spoken defaults follow the output language/dialect, not the UI language.
        val appName = if (dialect in listOf("msa", "egyptian")) "صوت الأخبار" else "Sawt Al-Akhbar"
        val intro = greeting.ifBlank { when (dialect) {
            "english" -> "Welcome to Sawt Al-Akhbar. Here are today's top stories."
            "french" -> "Bienvenue sur Sawt Al-Akhbar. Voici les principaux titres du jour."
            "spanish" -> "Bienvenido a Sawt Al-Akhbar. Estas son las noticias más importantes de hoy."
            "german" -> "Willkommen bei Sawt Al-Akhbar. Hier sind die wichtigsten Nachrichten des Tages."
            "turkish" -> "Sawt Al-Akhbar'a hoş geldiniz. İşte günün öne çıkan haberleri."
            "urdu" -> "صوت الاخبار میں خوش آمدید۔ یہ آج کی اہم خبریں ہیں۔"
            "hindi" -> "सौत अल-अख़बार में आपका स्वागत है। ये हैं आज की प्रमुख खबरें।"
            "indonesian" -> "Selamat datang di Sawt Al-Akhbar. Berikut berita utama hari ini."
            "portuguese" -> "Bem-vindo ao Sawt Al-Akhbar. Estas são as principais notícias de hoje."
            else -> "أهلاً بيك في صوت الأخبار. دي أهم أخبار النهارده."
        } }
        val outro = signOff.ifBlank { when (dialect) {
            "english" -> "That was today's briefing from Sawt Al-Akhbar. Have a good day."
            "french" -> "C'était le bulletin du jour de Sawt Al-Akhbar. Bonne journée."
            "spanish" -> "Ese fue el boletín de hoy de Sawt Al-Akhbar. Que tenga un buen día."
            "german" -> "Das war die heutige Sendung von Sawt Al-Akhbar. Einen schönen Tag."
            "turkish" -> "Sawt Al-Akhbar'dan bugünün bülteni bu kadardı. İyi günler."
            "urdu" -> "یہ تھی آج کی نشریات صوت الاخبار سے۔ آپ کا دن اچھا گزرے۔"
            "hindi" -> "यह था सौत अल-अख़बार का आज का बुलेटिन। आपका दिन शुभ हो।"
            "indonesian" -> "Itulah buletin hari ini dari Sawt Al-Akhbar. Semoga hari Anda menyenangkan."
            "portuguese" -> "Esse foi o boletim de hoje do Sawt Al-Akhbar. Tenha um bom dia."
            else -> "دي كانت نشرة النهارده من صوت الأخبار. يومك سعيد."
        } }
        val introTitle = when (dialect) {
            "english" -> "Intro"; "french" -> "Introduction"; "spanish" -> "Introducción"
            "german" -> "Einleitung"; "turkish" -> "Giriş"; "urdu" -> "تعارف"
            "hindi" -> "परिचय"; "indonesian" -> "Pembuka"; "portuguese" -> "Introdução"
            else -> "المقدمة"
        }
        val outroTitle = when (dialect) {
            "english" -> "Outro"; "french" -> "Conclusion"; "spanish" -> "Cierre"
            "german" -> "Schluss"; "turkish" -> "Kapanış"; "urdu" -> "اختتام"
            "hindi" -> "समापन"; "indonesian" -> "Penutup"; "portuguese" -> "Encerramento"
            else -> "الخاتمة"
        }
        val chunks = mutableListOf(Chunk(introTitle, appName, intro, ""))
        for (s in stories) {
            val body = if (s.description.isNotBlank()) "${s.title}. ${s.description}" else s.title
            val prefix = when (dialect) {
                "english" -> "According to"; "french" -> "Selon"; "spanish" -> "Según"
                "german" -> "Laut"; "turkish" -> "Kaynak:"; "urdu" -> "بمطابق"
                "hindi" -> "के अनुसार"; "indonesian" -> "Menurut"; "portuguese" -> "Segundo"
                else -> "بحسب"
            }
            chunks.add(Chunk(s.title, s.source, "$prefix ${s.source}: $body", s.link))
        }
        chunks.add(Chunk(outroTitle, appName, outro, ""))
        return chunks
    }

    /**
     * Builds the Stage-2 TTS request. Style/director notes must NEVER be
     * spoken: Gemini 3.8 TTS treats `text` as a verbatim transcript and takes
     * turn-level delivery direction in the dedicated `speechMetadata.style`
     * field on the part (Google Gemini TTS prompting guide, Dec 2026), so the
     * style goes there and `text` contains ONLY the transcript. Older/manual
     * models without that field get the documented structured prompt
     * (director's notes, then a #### TRANSCRIPT heading; only what follows
     * the heading is spoken).
     */
    fun buildTtsRequest(model: String, voice: String, style: String, text: String): JSONObject {
        val part = if (model.contains("3.8")) {
            JSONObject().put("text", text).apply {
                if (style.isNotBlank())
                    put("speechMetadata", JSONObject().put("style", style.trim()))
            }
        } else {
            val prompt = if (style.isBlank()) text else
                "### DIRECTOR'S NOTES\n${style.trim()}\n" +
                "Only the transcript below is spoken aloud, verbatim. " +
                "Do not read these notes or any heading.\n" +
                "#### TRANSCRIPT\n$text"
            JSONObject().put("text", prompt)
        }
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject()
                .put("parts", JSONArray().put(part))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                    .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
    }

    /** Stage 2: TTS receives ONLY the finished script chunk + voice/style. Returns playable audio bytes (WAV). */
    fun synthesize(apiKey: String, model: String, voice: String, style: String, text: String): ByteArray {
        val resp = post(model, apiKey, buildTtsRequest(model, voice, style, text))
        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: throw ApiException(tr("خدمة الصوت مرجعتش أي صوت.", "TTS returned no audio."))
        for (i in 0 until parts.length()) {
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            val data = inline.optString("data"); if (data.isBlank()) continue
            val mime = inline.optString("mimeType")
            val bytes = Base64.decode(data, Base64.DEFAULT)
            return if (mime.contains("L16") || mime.contains("pcm", true) || mime.isBlank()) pcmToWav(bytes, sampleRate(mime)) else bytes
        }
        throw ApiException(tr("خدمة الصوت مرجعتش بيانات صوت. جرّب صوت أو نموذج صوت تاني.",
            "TTS returned no audio data. Try another voice or TTS model."))
    }

    private fun sampleRate(mime: String): Int =
        Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000

    fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun w32(v: Int) { out.write(v and 0xff); out.write(v shr 8 and 0xff); out.write(v shr 16 and 0xff); out.write(v shr 24 and 0xff) }
        fun w16(v: Int) { out.write(v and 0xff); out.write(v shr 8 and 0xff) }
        out.write("RIFF".toByteArray()); w32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); w32(16); w16(1); w16(1) // PCM, mono
        w32(sampleRate); w32(sampleRate * 2); w16(2); w16(16)
        out.write("data".toByteArray()); w32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}
