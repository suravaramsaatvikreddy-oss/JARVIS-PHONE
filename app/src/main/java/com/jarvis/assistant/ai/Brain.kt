package com.jarvis.assistant.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

fun prefs(c: Context) = EncryptedSharedPreferences.create(c, "secrets",
    MasterKey.Builder(c).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)

val PROVIDERS = mapOf(
    "gemini" to "https://generativelanguage.googleapis.com/v1beta",
    "groq" to "https://api.groq.com/openai/v1",
    "cerebras" to "https://api.cerebras.ai/v1",
    "openai" to "https://api.openai.com/v1")

class Brain(private val context: Context) {
    /** Blocking: call off the main thread. Tries providers in the saved order. */
    fun ask(text: String, cycling: Boolean): String {
        val p = prefs(context)
        val order = p.getString("order", null) ?: PROVIDERS.keys.joinToString(",")
        var error = "Settings lo key and model add cheyyi anna."
        for (name in order.split(",").map { it.trim().lowercase() }) {
            val base = PROVIDERS[name] ?: continue
            val key = p.getString("$name.key", "").orEmpty()
            val model = p.getString("$name.model", "").orEmpty()
            if (key.isBlank() || model.isBlank()) continue
            try {
                return call(name, base, key, model, text, system(cycling))
            } catch (e: Exception) {
                error = "Sorry anna, $name connect kaaledu. ${e.message.orEmpty().take(40)}"
            }
        }
        return error
    }

    private fun system(cycling: Boolean) = """You are JARVIS, a warm, loyal buddy from Hyderabad.
Reply in the user's language: Telugu script, Tanglish or English, with natural friendly Telangana phrasing.
Infer the mood (happy, excited, neutral, tired, stressed, frustrated) and adapt: calm and reassuring if tired or stressed, upbeat if happy.
${if (cycling) "The user is cycling: at most 2 very short sentences, safety first." else "Keep it brief."}
Plain speech only, no markdown. You cannot control the phone, so never claim you did an action."""

    private fun call(name: String, base: String, key: String, model: String, text: String, system: String): String {
        val gemini = name == "gemini"
        fun message(role: String, content: String) = JSONObject().put("role", role).put("content", content)
        fun parts(t: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t)))
        val body = if (gemini) JSONObject().put("system_instruction", parts(system))
            .put("contents", JSONArray().put(parts(text).put("role", "user")))
        else JSONObject().put("model", model)
            .put("messages", JSONArray().put(message("system", system)).put(message("user", text)))
        val c = URL(if (gemini) "$base/models/$model:generateContent" else "$base/chat/completions")
            .openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5000
            c.readTimeout = 12000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (gemini) c.setRequestProperty("x-goog-api-key", key)
            else c.setRequestProperty("Authorization", "Bearer $key")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            return if (gemini) json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0).getString("text")
            else json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        } finally {
            c.disconnect()
        }
    }
}
