package com.nuvio.tv.core.offline
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.data.local.LiveScope
import java.io.File
import kotlinx.coroutines.runBlocking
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
    } finally { root.deleteRecursively() }
} }
