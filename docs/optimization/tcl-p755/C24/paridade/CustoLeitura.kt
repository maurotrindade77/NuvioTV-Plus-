package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.mockk.mockk
import java.lang.management.ManagementFactory
import org.junit.Test

/** DataSource da Media3 em memória. Mede CPU de uma thread, sem rede, decoder, histórico ou UI. */
class CustoLeitura {
    @Test fun leituras() {
        val clock = ManagementFactory.getThreadMXBean()
        check(clock.isCurrentThreadCpuTimeSupported)
        val bytes = ByteArray(2*1024*1024) { it.toByte() }
        val factory = DataSource.Factory { ByteArrayDataSource(bytes) }
        val uri = mockk<Uri>()
        val spec = DataSpec.Builder().setUri(uri).build()
        val progress = VodReadProgress()
        val base = factory.createDataSource()
        val measured = progress.wrap(factory,uri).createDataSource()
        for (size in listOf(188,4096,32768)) {
            val buf=ByteArray(size)
            for (pair in -6 until 24) {
                for (source in if (pair%2==0) listOf(base, measured) else listOf(measured,base)) {
                    var count=0L
                    var reads=0L
                    val start=clock.currentThreadCpuTime
                    repeat(16) {
                        if (source===measured) progress.reset()
                        source.open(spec)
                        while (true) {
                            val n=source.read(buf,0,size)
                            if (n<0) break
                            count+=n
                            reads++
                        }
                        source.close()
                        if (source===measured) check(progress.edge==bytes.size.toLong())
                    }
                    val ns=clock.currentThreadCpuTime-start
                    check(count==33554432L)
                    if (pair>=0) println("CPU,$size,$pair,${source===measured},$count,$reads,$ns")
                }
            }
        }
    }
}
