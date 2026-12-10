package com.nuvio.tv.ui.screens.player

import java.io.IOException
import java.io.InterruptedIOException
import java.util.WeakHashMap
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.ForwardingSource
import okio.buffer

/** Fallback responses may outlive intercept(). Keep cancellation linked until the body closes. */
internal object PlaybackFallbackCalls {
    private val children = mutableMapOf<Call, MutableSet<Call>>()
    private val deadlines = WeakHashMap<Call, Long>()

    @Synchronized fun started(call: Call) {
        val timeout = call.timeout()
        if (timeout.timeoutNanos() > 0) deadlines[call] = System.nanoTime() + timeout.timeoutNanos()
    }

    fun cancel(parent: Call) {
        val active = synchronized(this) { children.remove(parent)?.toList().orEmpty() }
        active.forEach(Call::cancel)
    }

    @Synchronized private fun unlink(parent: Call, child: Call) {
        children[parent]?.let {
            it.remove(child)
            if (it.isEmpty()) children.remove(parent)
        }
    }

    @Synchronized private fun deadline(parent: Call): Long? {
        val timeout = parent.timeout()
        val explicit = if (timeout.hasDeadline()) timeout.deadlineNanoTime() else null
        return listOfNotNull(deadlines[parent], explicit).minOrNull()
    }

    fun expired(parent: Call): Boolean = deadline(parent)?.let { it - System.nanoTime() <= 0 } == true

    fun execute(parent: Call, factory: Call.Factory, request: Request): Response {
        val binding = PlaybackConnectionEvents.bindingOf(parent)
        val child = factory.newCall(if (binding == null) request else request.newBuilder()
            .tag(PlaybackConnectionEvents.TraceBinding::class.java, binding)
            .build())
        synchronized(this) {
            if (parent.isCanceled()) throw IOException("Playback call canceled")
            val deadline = deadline(parent)
            if (deadline != null) {
                if (deadline - System.nanoTime() <= 0) throw InterruptedIOException("Playback call timed out")
                child.timeout().deadlineNanoTime(deadline)
            }
            children.getOrPut(parent) { mutableSetOf() }.add(child)
        }
        var returnedBody = false
        try {
            val response = child.execute()
            if (parent.isCanceled()) {
                response.close()
                throw IOException("Playback call canceled")
            }
            val body = response.body ?: return response
            val source = object : ForwardingSource(body.source()) {
                override fun close() {
                    try { super.close() } finally { unlink(parent, child) }
                }
            }.buffer()
            val wrapped = object : ResponseBody() {
                override fun contentType() = body.contentType()
                override fun contentLength() = body.contentLength()
                override fun source() = source
            }
            val result = response.newBuilder().body(wrapped).build()
            returnedBody = true
            return result
        } finally {
            if (!returnedBody) unlink(parent, child)
        }
    }
}
