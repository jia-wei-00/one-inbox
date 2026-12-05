package one.inbox.summary.http

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

data class HttpResponse(val code: Int, val body: String)

/** The few HTTP calls the providers need. Throws [IOException] when the request can't complete. */
interface HttpTransport {
    suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse
}

class UrlConnectionTransport @Inject constructor() : HttpTransport {
    override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse =
        withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                // A redirect would carry the key to a host the owner never configured.
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 20_000
                // A large catch-up on a slow or reasoning model can take minutes to write.
                connection.readTimeout = 300_000
                headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val stream = if (code >= 400) connection.errorStream else connection.inputStream
                HttpResponse(code, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
            } finally {
                connection.disconnect()
            }
        }
}
