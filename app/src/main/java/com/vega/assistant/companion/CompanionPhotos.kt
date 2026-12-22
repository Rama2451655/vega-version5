package com.vega.assistant.companion

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Photos and text files the companion sends. Character photos reuse one saved portrait so the face stays the same. */
object CompanionPhotos {
    enum class Ask { SELF, THING, FILE, UNSAFE }

    private val IMAGE_MODELS = listOf("gemini-nano-banana-2.1", "gemini-3.1-flash-image", "gemini-2.5-flash-image")
    private val PHOTO = Regex("\\b(photos?|pics?|pictures?|selfies?|images?|foto)\\b|फोटो|ఫోటో|போட்டோ")
    private val WANT = Regex("\\b(send|show|share|give|want|need|see|pampu|pampinchu|pampava|chupinchu|bhejo|bhej|dikhao|anuppu)\\b|पंप|भेज|दिखा|పంపు|పంపించు|చూపించు|அனுப்பு")
    private val MORE = Regex("\\b(another|one more|again|inko|ek aur)\\b")
    private val NOT = Regex("\\b(don't|dont|do not|stop)\\b")
    private val UNSAFE = Regex("\\b(nude|naked|topless|undress\\w*|lingerie|underwear|bikini|bra|panty|panties|sexy|without (clothes|dress))\\b")
    private val FILE = Regex("\\b(file|document|txt)\\b")
    private val SELF = Regex("\\b(your|you|yourself|ur|selfie|nee|apni|tumhari|tera|teri)\\b|నీ|अपनी|तुम्हारी")

    fun classify(text: String, lastWasPhoto: Boolean): Ask? {
        val t = text.lowercase()
        if (NOT.containsMatchIn(t)) return null
        val photo = (PHOTO.containsMatchIn(t) && (WANT.containsMatchIn(t) || SELF.containsMatchIn(t))) || (lastWasPhoto && MORE.containsMatchIn(t))
        if (photo) {
            if (UNSAFE.containsMatchIn(t)) return Ask.UNSAFE
            val other = Regex("\\b(of|about) (?!you|ur|yourself)\\w+").containsMatchIn(t)
            return if (other) Ask.THING else Ask.SELF
        }
        return if (FILE.containsMatchIn(t) && (WANT.containsMatchIn(t) || Regex("\\b(make|create|write)\\b").containsMatchIn(t))) Ask.FILE else null
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "companion_media").apply { mkdirs() }
    fun wipe(ctx: Context) { dir(ctx).deleteRecursively() }
    fun portrait(ctx: Context, identity: String) = File(dir(ctx), "base_${identity.hashCode()}.jpg")

    private fun call(model: String, parts: JSONArray, key: String, image: Boolean): JSONArray? {
        var c: HttpURLConnection? = null
        return try {
            c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = 10_000; c.readTimeout = 90_000
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            c.setRequestProperty("x-goog-api-key", key)
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            if (image) body.put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) null else JSONObject(c.inputStream.bufferedReader().readText())
                .getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        } catch (e: Exception) { null } finally { c?.disconnect() }
    }

    /** Returns the saved picture, or null if no image model answered. [reference] keeps the same face. */
    fun picture(ctx: Context, prompt: String, reference: File?, key: String, target: File? = null): File? {
        val parts = JSONArray()
        if (reference != null) parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg")
            .put("data", Base64.encodeToString(reference.readBytes(), Base64.NO_WRAP))))
        parts.put(JSONObject().put("text", "$prompt Realistic phone photo. Wholesome and non-sexual, fully and modestly clothed. No real or famous person."))
        for (model in IMAGE_MODELS) {
            val out = call(model, parts, key, true) ?: continue
            for (i in 0 until out.length()) {
                val data = out.getJSONObject(i).optJSONObject("inlineData")?.optString("data").orEmpty()
                if (data.isNotEmpty()) return (target ?: File(dir(ctx), "photo_${System.currentTimeMillis()}.jpg"))
                    .apply { writeBytes(Base64.decode(data, Base64.DEFAULT)) }
            }
        }
        return null
    }

    fun frameFile(base: File, name: String) = File(base.parentFile, base.nameWithoutExtension + "_$name.jpg")

    /** Makes the mouth-half-open, mouth-open and eyes-closed pictures of the same person for the video call (once, then cached). */
    fun frames(ctx: Context, base: File, key: String) {
        val same = "Edit the reference photo. Keep the identical person, face, hair, clothes, background, lighting and framing. Change only this: "
        mapOf("half" to "the mouth is slightly open as if speaking.", "open" to "the mouth is open wider as if saying a vowel.",
            "blink" to "the eyes are closed, a natural blink.").forEach { (n, d) ->
            val f = frameFile(base, n)
            if (!f.exists()) picture(ctx, same + d, base, key, f)
        }
    }

    fun textFile(ctx: Context, request: String, key: String): File? {
        val parts = JSONArray().put(JSONObject().put("text", "Write only the contents of a plain text file for this request: $request"))
        val text = call("gemini-2.5-flash", parts, key, false)?.optJSONObject(0)?.optString("text").orEmpty()
        return if (text.isBlank()) null else File(dir(ctx), "note_${System.currentTimeMillis()}.txt").apply { writeText(text) }
    }

    /** Copies an attachment to the phone's Downloads folder (Android 10 and newer). */
    fun saveToDownloads(ctx: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, if (file.extension == "txt") "text/plain" else "image/jpeg")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(file.readBytes()) }
        }.isSuccess
    }
}
