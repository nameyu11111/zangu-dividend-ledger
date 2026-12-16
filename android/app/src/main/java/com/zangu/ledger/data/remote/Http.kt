package com.zangu.ledger.data.remote

import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** 极简 HTTP GET：不引第三方库，避免给 16MB 的包再加重。超时统一 8s。 */
object Http {
    fun get(url: String, referer: String? = null, timeoutMs: Int = 8000, encoding: String = "UTF-8"): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            useCaches = false
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) ZanguLedger/3.0")
            setRequestProperty("Accept", "application/json,text/plain,*/*")
            if (referer != null) setRequestProperty("Referer", referer)
            instanceFollowRedirects = true
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            val raw = conn.inputStream
            val gz = if (conn.contentEncoding?.contains("gzip") == true) GZIPInputStream(raw) else raw
            return gz.bufferedReader(charset(encoding)).use(BufferedReader::readText)
        } finally {
            conn.disconnect()
        }
    }
}
