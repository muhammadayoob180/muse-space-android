package com.musespace.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class IpCheckResult(
    val ok: Boolean,
    val ip: String = "",
    val country: String = "",
    val city: String = "",
    val org: String = "",
    val isUs: Boolean = false,
    val error: String = ""
) {
    fun shortLabel(): String {
        if (!ok) return "IP Check Failed"
        val loc = listOf(city, country).filter { it.isNotBlank() }.joinToString(", ")
        return if (isUs) "US OK · $loc" else "$country · Not US!"
    }
}

object IpChecker {
    suspend fun check(): IpCheckResult = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("https://ipinfo.io/json").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext IpCheckResult(ok = false, error = "HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val country = json.optString("country", "").uppercase()
            val city = json.optString("city", "")
            val ip = json.optString("ip", "")
            val org = json.optString("org", "")
            IpCheckResult(
                ok = true,
                ip = ip,
                country = country,
                city = city,
                org = org,
                isUs = country == "US"
            )
        } catch (e: Exception) {
            IpCheckResult(ok = false, error = e.message ?: "Network error")
        }
    }
}
