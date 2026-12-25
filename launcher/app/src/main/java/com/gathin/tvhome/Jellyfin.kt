package com.gathin.tvhome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Small Jellyfin client. Everything here talks only to YOUR Jellyfin server. */
class Jellyfin(ctx: Context) {

    private val prefs = ctx.getSharedPreferences("jellyfin", Context.MODE_PRIVATE)

    @Volatile
    var token: String? = null

    @Volatile
    var userId: String? = null

    fun server(): String = (prefs.getString("server", "http://192.168.1.55:8096") ?: "").trim().trimEnd('/')

    fun user(): String = prefs.getString("user", "alpho") ?: ""

    private fun pass(): String = prefs.getString("pass", "") ?: ""

    fun configured(): Boolean = server().isNotEmpty() && user().isNotEmpty() && pass().isNotEmpty()

    fun save(server: String, user: String, pass: String) {
        val e = prefs.edit()
            .putString("server", server.trim().trimEnd('/'))
            .putString("user", user.trim())
        if (pass.isNotEmpty()) e.putString("pass", pass)
        e.apply()
        token = null
        userId = null
    }

    fun statusJson(): String {
        val o = JSONObject()
        o.put("configured", configured())
        o.put("server", server())
        o.put("user", user())
        return o.toString()
    }

    private fun request(method: String, path: String, body: String?): String {
        val c = URL(server() + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 25000
            var auth = "MediaBrowser Client=\"ALVeON TV\", Device=\"Android TV\", DeviceId=\"alveon-tv-app\", Version=\"1.0\""
            val t = token
            if (t != null) auth += ", Token=\"$t\""
            c.setRequestProperty("X-Emby-Authorization", auth)
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw JfHttpError(code, text)
            return text
        } finally {
            c.disconnect()
        }
    }

    class JfHttpError(val code: Int, text: String) : Exception("Jellyfin answered " + code + " " + text.take(120))

    @Synchronized
    fun ensureAuth() {
        if (token != null && userId != null) return
        if (!configured()) throw Exception("Jellyfin is not set up yet. Open the profile menu and choose Jellyfin settings.")
        val body = JSONObject()
        body.put("Username", user())
        body.put("Pw", pass())
        val text: String
        try {
            token = null
            text = request("POST", "/Users/AuthenticateByName", body.toString())
        } catch (e: JfHttpError) {
            if (e.code == 401 || e.code == 400) throw Exception("Jellyfin refused the login. Check the username and password in Jellyfin settings.")
            throw Exception(e.message)
        } catch (e: java.io.IOException) {
            throw Exception("Cannot reach Jellyfin at " + server() + ". Is the server running and on the same Wi-Fi?")
        }
        val o = JSONObject(text)
        token = o.getString("AccessToken")
        userId = o.getJSONObject("User").getString("Id")
    }

    /** Runs a request, logs in again once if the token has expired. */
    private fun call(method: String, path: String, body: String?): String {
        ensureAuth()
        try {
            return request(method, path, body)
        } catch (e: JfHttpError) {
            if (e.code == 401) {
                token = null
                userId = null
                ensureAuth()
                return request(method, path, body)
            }
            throw Exception(e.message)
        } catch (e: java.io.IOException) {
            throw Exception("Cannot reach Jellyfin at " + server() + ". Is the server running and on the same Wi-Fi?")
        }
    }

    private fun wrap(items: JSONArray?): String {
        val res = JSONObject()
        res.put("server", server())
        res.put("token", token ?: "")
        res.put("userId", userId ?: "")
        res.put("items", items ?: JSONArray())
        return res.toString()
    }

    /** Movies and shows on the server, newest first. */
    fun itemsJson(): String {
        ensureAuth()
        val path = "/Users/" + userId + "/Items?Recursive=true&IncludeItemTypes=Movie,Series" +
            "&SortBy=DateCreated&SortOrder=Descending&Limit=400" +
            "&Fields=Overview,ProductionYear,CommunityRating,RunTimeTicks&EnableUserData=true&ImageTypeLimit=1"
        val text = call("GET", path, null)
        return wrap(JSONObject(text).optJSONArray("Items"))
    }

    fun episodesJson(seriesId: String): String {
        ensureAuth()
        val path = "/Shows/" + seriesId + "/Episodes?UserId=" + userId +
            "&Fields=Overview,RunTimeTicks&EnableUserData=true&ImageTypeLimit=1"
        val text = call("GET", path, null)
        return wrap(JSONObject(text).optJSONArray("Items"))
    }

    /** Asks Jellyfin to look for new files on disk (same as "Scan All Libraries"). */
    fun refresh() {
        call("POST", "/Library/Refresh", null)
    }
}
