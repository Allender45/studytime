package ru.studytime.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Минимальный HTTP-клиент для API сервера StudyTime.
 * Без внешних зависимостей: HttpURLConnection + org.json.
 * Все методы блокирующие — вызывать из фонового потока.
 */
object SyncApi {

    private const val TIMEOUT_MS = 20_000

    class ApiException(val code: Int, message: String) : Exception(message)

    data class PairResult(val childId: String, val deviceToken: String)

    /** POST /api/v1/device/pair — привязка по коду из веб-кабинета. */
    fun pair(serverUrl: String, code: String, deviceName: String, appVersion: String): PairResult {
        val body = JSONObject()
            .put("code", code.trim().uppercase())
            .put("deviceName", deviceName)
            .put("appVersion", appVersion)
        val resp = post("$serverUrl/api/v1/device/pair", body, token = null)
        val data = resp.getJSONObject("data")
        return PairResult(data.getString("childId"), data.getString("deviceToken"))
    }

    /** POST /api/v1/device/sync — отправка состояния/событий, получение настроек и бонусов. */
    fun sync(serverUrl: String, token: String, body: JSONObject): JSONObject {
        val resp = post("$serverUrl/api/v1/device/sync", body, token)
        return resp.getJSONObject("data")
    }

    private fun post(url: String, body: JSONObject, token: String?): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            val json = try { JSONObject(text) } catch (_: Exception) {
                throw ApiException(code, "Некорректный ответ сервера (HTTP $code)")
            }
            if (code !in 200..299) {
                val msg = json.optString("error").ifEmpty { "HTTP $code" }
                throw ApiException(code, msg)
            }
            return json
        } finally {
            conn.disconnect()
        }
    }
}
