package ru.nasmenu.core.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
)

class HttpResponse(val status: Int, val body: ByteArray = ByteArray(0)) {
    val text: String get() = body.toString(Charsets.UTF_8)
}

/** Отправка HTTP-запроса. Отдельный интерфейс — чтобы клиент API тестировался без сети. */
fun interface HttpTransport {
    suspend fun send(request: HttpRequest): HttpResponse
}

/** Транспорт без cookie и кэша — токен передаётся только заголовком. Тело ответа — не больше [maxBodyBytes]. */
class OkHttpTransport(
    private val maxBodyBytes: Long = DEFAULT_MAX_BODY_BYTES,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .followRedirects(false)
        .cache(null)
        .build(),
) : HttpTransport {
    override suspend fun send(request: HttpRequest): HttpResponse {
        val okRequest = try {
            Request.Builder()
                .url(request.url)
                .apply { request.headers.forEach { (k, v) -> header(k, v) } }
                .method(request.method, request.body?.toRequestBody()
                    ?: if (request.method == "POST" || request.method == "PATCH") ByteArray(0).toRequestBody() else null)
                .build()
        } catch (e: IllegalArgumentException) {
            throw ApiError.Transport("Некорректный адрес сервера")
        }
        return suspendCancellableCoroutine { cont ->
            val call = client.newCall(okRequest)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isCancelled) cont.resumeWithException(ApiError.Transport(e.message ?: e.javaClass.simpleName))
                }

                override fun onResponse(call: Call, response: Response) {
                    // Чтение тела тоже может упасть (обрыв соединения, таймаут) — иначе корутина зависнет.
                    val result = try {
                        response.use { HttpResponse(it.code, readLimited(it)) }
                    } catch (e: IOException) {
                        if (!cont.isCancelled) cont.resumeWithException(ApiError.Transport(e.message ?: e.javaClass.simpleName))
                        return
                    } catch (e: ApiError) {
                        if (!cont.isCancelled) cont.resumeWithException(e)
                        return
                    }
                    cont.resume(result)
                }
            })
        }
    }

    private fun readLimited(response: Response): ByteArray {
        val body = response.body ?: return ByteArray(0)
        val declared = body.contentLength()
        if (declared > maxBodyBytes) throw ApiError.Transport("Слишком большой ответ сервера")
        val source = body.source()
        // request(n) возвращает true, если в буфере набралось больше лимита — дальше не читаем.
        if (source.request(maxBodyBytes + 1)) throw ApiError.Transport("Слишком большой ответ сервера")
        return source.buffer.readByteArray()
    }

    companion object {
        const val DEFAULT_MAX_BODY_BYTES: Long = 5L * 1024 * 1024
    }
}
