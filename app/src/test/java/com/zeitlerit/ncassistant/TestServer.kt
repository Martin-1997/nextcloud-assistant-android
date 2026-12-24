package com.zeitlerit.ncassistant

import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.di.buildRetrofit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * MockWebServer with per-route queued responses, plus a real Retrofit
 * [AssistantApi] pointing at it, so tests exercise the actual serialization.
 * Routes are matched as "METHOD /path" (without query string).
 */
class TestServer : AutoCloseable {
    private val server = MockWebServer()
    private val routes = mutableMapOf<String, ConcurrentLinkedQueue<MockResponse>>()
    private val sticky = mutableMapOf<String, MockResponse>()
    val requests = ConcurrentLinkedQueue<RecordedRequest>()

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val key = "${request.method} ${request.requestUrl!!.encodedPath}"
                    return routes[key]?.poll() ?: sticky[key]
                        ?: MockResponse().setResponseCode(404).setBody("""{"error":"no route $key"}""")
                }
            }
        server.start()
    }

    val api: AssistantApi = buildRetrofit(server.url("/").toString(), OkHttpClient()).create(AssistantApi::class.java)

    /** Queues a one-shot response for the route. */
    fun enqueue(
        route: String,
        body: String,
        code: Int = 200,
    ) {
        routes.getOrPut(route) { ConcurrentLinkedQueue() } += json(body, code)
    }

    /** Queues a one-shot response with custom headers or a binary body. */
    fun enqueueRaw(
        route: String,
        response: MockResponse,
    ) {
        routes.getOrPut(route) { ConcurrentLinkedQueue() } += response
    }

    /** Response used whenever the route has nothing queued. */
    fun always(
        route: String,
        body: String,
        code: Int = 200,
    ) {
        sticky[route] = json(body, code)
    }

    fun requestsTo(route: String): List<RecordedRequest> = requests.filter { "${it.method} ${it.requestUrl!!.encodedPath}" == route }

    private fun json(
        body: String,
        code: Int,
    ) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    override fun close() = server.shutdown()

    companion object {
        fun fixture(name: String): String =
            TestServer::class.java.classLoader!!
                .getResource("fixtures/$name")!!
                .readText()

        fun ocs(data: String) = """{"ocs":{"meta":{"status":"ok","statuscode":200,"message":"OK"},"data":$data}}"""
    }
}
