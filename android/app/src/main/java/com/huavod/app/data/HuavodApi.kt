package com.huavod.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object HuavodApi {
    const val BASE_URL = "https://huavod.com"
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val list = cookieStore.getOrPut(url.host) { mutableListOf() }
                synchronized(list) {
                    for (c in cookies) {
                        list.removeAll { it.name == c.name && it.path == c.path }
                        list.add(c)
                    }
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val list = cookieStore[url.host] ?: return emptyList()
                synchronized(list) {
                    val now = System.currentTimeMillis()
                    list.removeAll { it.expiresAt < now }
                    return list.toList()
                }
            }
        })
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .build()
            chain.proceed(req)
        }
        .build()

    suspend fun home(): List<Section> = withContext(Dispatchers.IO) {
        HtmlParser.parseHome(get("$BASE_URL/"))
    }

    suspend fun category(typeId: Int, page: Int): PagedList = withContext(Dispatchers.IO) {
        HtmlParser.parseList(get("$BASE_URL/vodshow/$typeId/page/$page.html"))
    }

    suspend fun search(wd: String, page: Int): PagedList = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(wd.trim(), "UTF-8").replace("+", "%20")
        HtmlParser.parseSearch(get("$BASE_URL/vodsearch/page/$page/wd/$encoded.html"))
    }

    suspend fun detail(id: String): VodDetail = withContext(Dispatchers.IO) {
        HtmlParser.parseDetail(get("$BASE_URL/voddetail/$id.html"), id)
    }

    suspend fun playerConfig(id: String, sid: Int, nid: Int): PlayerConfig =
        withContext(Dispatchers.IO) {
            val episode = "$id-$sid-$nid"
            val html = get(
                url = "$BASE_URL/Player/ec?episode=$episode",
                referer = "$BASE_URL/vodplay/$episode.html"
            )
            HtmlParser.parsePlayerConfig(html)
        }

    suspend fun resolveUrl(mt: String, episode: String): String = withContext(Dispatchers.IO) {
        var lastError = "解析失败"
        repeat(5) { attempt ->
            val body = FormBody.Builder().add("token", mt).build()
            val req = Request.Builder()
                .url("$BASE_URL/Player/resolveUrl")
                .post(body)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Origin", BASE_URL)
                .header("Referer", "$BASE_URL/Player/ec?episode=$episode")
                .build()

            val respText = client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (HtmlParser.isCloudflareChallenge(resp.code, text)) {
                    throw IOException("网站开启了人机验证，请稍后再试")
                }
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                text
            }

            val json = JSONObject(respText)
            if (json.optInt("code", 0) == 1) {
                val url = json.optJSONObject("data")?.optString("url", "")?.trim().orEmpty()
                if (url.isNotEmpty()) return@withContext HtmlParser.resolveUrl(url)
                lastError = "未返回播放地址"
            } else {
                val errorKind = json.optString("error_kind", "")
                val msg = json.optString("msg", "解析失败")
                lastError = if (errorKind == "too_early") "解析尚未就绪" else msg
                if (errorKind != "too_early") throw IOException(lastError)
            }
            if (attempt < 4) delay(1500L)
        }
        throw IOException(lastError)
    }

    private fun get(url: String, referer: String? = null): String {
        val builder = Request.Builder().url(url).get()
        if (!referer.isNullOrEmpty()) builder.header("Referer", referer)
        return client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (HtmlParser.isCloudflareChallenge(resp.code, text)) {
                throw IOException("网站开启了人机验证，请稍后再试")
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            text
        }
    }
}
