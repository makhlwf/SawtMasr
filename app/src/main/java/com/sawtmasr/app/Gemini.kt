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
    const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36 SawtMasr/1.0"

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
                    400 -> "Gemini رفض الطلب (400). ${msg.take(200)}"
                    401, 403 -> "مفتاح الـ API اترفض (${r.code}). اتأكد إن المفتاح صح من الإعدادات. ${msg.take(160)}"
                    404 -> "النموذج '$model' مش موجود (404). اختر نموذج تاني من الإعدادات."
                    429 -> "وصلت لحد استخدام Gemini (429). استنى شوية وحاول تاني، أو استخدم نموذج أرخص."
                    else -> "خطأ من Gemini (${r.code}). ${msg.take(200)}"
                })
            }
            return JSONObject(text)
        }
    }

    private fun firstText(resp: JSONObject): String {
        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: throw ApiException("Gemini returned no content.")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.optJSONObject(i)?.optString("text") ?: "")
        if (sb.isBlank()) throw ApiException("Gemini returned an empty script.")
        return sb.toString()
    }

    /** Stage 1: summarizer LLM -> structured spoken script chunks. */
    fun summarize(apiKey: String, model: String, stories: List<Story>, dialect: String, tone: String): List<Chunk> {
        val dialectText = if (dialect == "egyptian") "Egyptian Arabic dialect (العامية المصرية)" else "Modern Standard Arabic (الفصحى)"
        val items = stories.mapIndexed { idx, s ->
            "${idx + 1}. [${s.source} | ${s.category}] ${s.title}\n${s.description}"
        }.joinToString("\n\n")
        val prompt = """
You are the script writer for "Sawt Masr", a daily Egyptian news radio briefing.
Write a spoken bulletin script in $dialectText, tone: $tone.
Rules:
- Use ONLY facts present in the items below. Never invent details, numbers, or quotes.
- Name the source naturally for each story (e.g. "بحسب مصراوي").
- Write numbers, dates and currency the way they should be pronounced.
- Short, clear spoken sentences. 2-3 sentences per story.
- Return ONLY valid JSON, no markdown, in this exact shape:
{"intro":"...","stories":[{"index":1,"spoken":"..."}],"outro":"..."}
- "index" must match the item number each spoken story is based on. Include every item exactly once, in the given order.

Items:
$items
""".trimIndent()
        val body = JSONObject().put("contents", JSONArray().put(JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.4))
        val raw = firstText(post(model, apiKey, body))
        return parseScript(raw, stories)
    }

    /**
     * Stage 1 for one story: a short spoken summary the user can play from the
     * news screen. Same rules as the bulletin writer: facts only, source named,
     * nothing invented.
     */
    fun summarizeStory(apiKey: String, model: String, story: Story, dialect: String): String {
        val dialectText = if (dialect == "egyptian") "Egyptian Arabic dialect (العامية المصرية)" else "Modern Standard Arabic (الفصحى)"
        val prompt = """
You write one spoken news summary for "Sawt Masr", an Egyptian news app.
Story source: ${story.source}
Headline: ${story.title}
Details: ${story.description.ifBlank { "(no extra details)" }}

Rules:
- Write in $dialectText, as a calm radio presenter speaking to one listener.
- 2 to 4 short sentences, about 20 to 45 seconds when read aloud.
- Use ONLY the facts above. Never invent numbers, names, quotes or context.
- Say the source once, naturally (e.g. "بحسب ${story.source}").
- Write numbers and dates the way they are pronounced.
- Return only the spoken text. No headings, no markdown, no notes.
""".trimIndent()
        val body = JSONObject().put("contents", JSONArray().put(JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("temperature", 0.35))
        return firstText(post(model, apiKey, body)).trim()
    }

    fun parseScript(raw: String, stories: List<Story>): List<Chunk> {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        try {
            val o = JSONObject(cleaned)
            val chunks = mutableListOf<Chunk>()
            o.optString("intro").takeIf { it.isNotBlank() }?.let { chunks.add(Chunk("المقدمة", "صوت مصر", it, "")) }
            val arr = o.optJSONArray("stories") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val idx = item.optInt("index", i + 1) - 1
                val spoken = item.optString("spoken")
                if (spoken.isBlank()) continue
                val st = stories.getOrNull(idx)
                chunks.add(Chunk(st?.title ?: "خبر ${i + 1}", st?.source ?: "", spoken, st?.link ?: ""))
            }
            o.optString("outro").takeIf { it.isNotBlank() }?.let { chunks.add(Chunk("الخاتمة", "صوت مصر", it, "")) }
            if (chunks.size >= 2) return chunks
        } catch (e: Exception) { /* fall through to plain text */ }
        // Fallback: treat whole reply as one chunk so the user still hears something.
        return listOf(Chunk("النشرة", "صوت مصر", cleaned, ""))
    }

    /** Local no-AI script (used when no API key yet, so stories/transcript still work). */
    fun localScript(stories: List<Story>): List<Chunk> {
        val chunks = mutableListOf(Chunk("المقدمة", "صوت مصر", "أهلاً بيك في نشرة صوت مصر. دي أهم أخبار النهارده.", ""))
        for (s in stories) {
            val body = if (s.description.isNotBlank()) "${s.title}. ${s.description}" else s.title
            chunks.add(Chunk(s.title, s.source, "بحسب ${s.source}: $body", s.link))
        }
        chunks.add(Chunk("الخاتمة", "صوت مصر", "دي كانت نشرة النهارده من صوت مصر. يومك سعيد.", ""))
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
            ?.optJSONObject("content")?.optJSONArray("parts") ?: throw ApiException("TTS returned no audio.")
        for (i in 0 until parts.length()) {
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            val data = inline.optString("data"); if (data.isBlank()) continue
            val mime = inline.optString("mimeType")
            val bytes = Base64.decode(data, Base64.DEFAULT)
            return if (mime.contains("L16") || mime.contains("pcm", true) || mime.isBlank()) pcmToWav(bytes, sampleRate(mime)) else bytes
        }
        throw ApiException("TTS returned no audio data. Try another voice or TTS model.")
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
