package com.nuvio.tv.core.offline
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.data.local.LiveScope
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
fun main() { runBlocking {
    val root = java.nio.file.Files.createTempDirectory("probe").toFile()
    val media = File("sample.mp4").readBytes()
    val store = LocalVideos(root,LiveScope(2,"local","testing",0))
    try {
        for (path in listOf("good","forward","unsafe","short","unknown","half","cancel","owner","gateway")) {
            val request = Stream(null,null,null,"https://127.0.0.1:18472/$path",null,null,null,null,null,"test",null)
            var active = true
            val transfer = VideoTransfer()
            val result = runCatching { transfer.download(store, path, request, {active}) {_,_ ->
                if (path == "cancel") transfer.cancel()
                if (path == "owner") active = false
            } }
            val ex = result.exceptionOrNull()
            println("$path " + (ex?.javaClass?.simpleName ?: "ok"))
            if (path in listOf("good","forward")) {
                val video = result.getOrThrow()
                check(store.list().single().file.readBytes().contentEquals(media))
                check(store.remove(video))
            } else check(ex is java.io.IOException || ex is java.util.concurrent.CancellationException)
            check(root.walk().none { it.name.startsWith(".part-") })
            check(store.list().isEmpty())
        }
        for (path in listOf("pause","resume","changed","overlap","whole","stop")) {
            val request = Stream(null,null,null,"https://127.0.0.1:18472/$path",null,null,null,null,null,"test",null)
            val transfer = VideoTransfer()
            var asked = false
            val send = async {
                runCatching { transfer.download(store, path, request, {true}) {_,_ ->
                    if (!asked && path=="pause") {
                        asked = true
                        transfer.pause()
                    }
                } }
            }
            withTimeout(20_000) {
                transfer.control.state.first {
                    it == if (path=="pause") TransferPhase.PAUSED else TransferPhase.INTERRUPTED
                }
                if (path=="stop") transfer.cancel() else {
                    transfer.control.resume()
                    transfer.control.resume()
                }
            }
            val result = send.await()
            val ex = result.exceptionOrNull()
            println("$path " + (ex?.javaClass?.simpleName ?: "ok"))
            when (path) {
                "pause","resume" -> {
                    val video = result.getOrThrow()
                    check(store.list().single().file.readBytes().contentEquals(media))
                    check(store.remove(video))
                }
                "stop" -> check(ex is CancellationException)
                else -> check(ex is SaveFailure && ex.issue==SaveIssue.CHANGED)
            }
            check(root.walk().none { it.name.startsWith(".part-") })
            check(store.list().isEmpty())
        }
    } finally { root.deleteRecursively() }
} }
