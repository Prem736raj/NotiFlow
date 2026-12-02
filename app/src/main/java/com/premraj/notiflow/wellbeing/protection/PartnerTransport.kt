package com.premraj.notiflow.wellbeing.protection

import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Only an explicitly consented disable event can reach this transport. */
object PartnerTransport {
    fun post(endpoint: String, open: (String) -> HttpsURLConnection = {
        URL(it).openConnection() as HttpsURLConnection
    }): Int {
        require(WebhookPolicy.valid(endpoint))
        val connection = open(endpoint)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000; connection.readTimeout = 8000
            connection.useCaches = false
            connection.requestMethod = "POST"; connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            val body = WebhookPolicy.payload().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            return connection.responseCode
        } finally { connection.disconnect() }
    }
}
