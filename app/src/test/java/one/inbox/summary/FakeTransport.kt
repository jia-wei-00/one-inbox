package one.inbox.summary

import one.inbox.summary.http.HttpResponse
import one.inbox.summary.http.HttpTransport

/** Records requests and replays queued responses; a Throwable in the queue is thrown. */
class FakeTransport(vararg responses: Any) : HttpTransport {
    data class Request(val method: String, val url: String, val headers: Map<String, String>, val body: String?)

    val requests = mutableListOf<Request>()
    private val queue = ArrayDeque(responses.toList())

    override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
        requests += Request(method, url, headers, body)
        return when (val next = queue.removeFirst()) {
            is HttpResponse -> next
            is Throwable -> throw next
            else -> error("unexpected $next")
        }
    }
}
