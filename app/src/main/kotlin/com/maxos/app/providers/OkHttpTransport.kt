package com.maxos.app.providers

import java.io.IOException
import java.time.Duration
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Redirects are not followed: a key header must never travel to a host the user didn't choose. */
class OkHttpTransport(client: OkHttpClient) : Transport {
    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .readTimeout(Duration.ofSeconds(90))
        .build()

    override suspend fun send(call: HttpCall): HttpReply = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(call.url)
        call.headers.forEach { (name, value) -> request.header(name, value) }
        call.body?.let { request.post(it.toRequestBody("application/json".toMediaType())) }
        val pending = client.newCall(request.build())
        cont.invokeOnCancellation { pending.cancel() }
        pending.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                runCatching { response.use { HttpReply(it.code, it.body.string()) } }.fold(cont::resume, cont::resumeWithException)
            }
        })
    }
}
