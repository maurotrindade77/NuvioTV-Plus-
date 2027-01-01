package com.nuvio.tv.core.offline;

import com.nuvio.tv.data.local.LiveScope;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import kotlin.Unit;

public final class SaveProbe {
    public static void main(String[] args) throws Exception {
        File base = Files.createTempDirectory("c54-io").toFile();
        try {
            LocalVideos store = new LocalVideos(base, new LiveScope(1,"test","demo",0L), f -> Long.MAX_VALUE);
            byte[] body = new byte[16 * 1024 * 1024 + 333];
            new Random(2026).nextBytes(body);
            System.arraycopy(new byte[]{'f','t','y','p'}, 0, body, 4, 4);
            ByteArrayInputStream input = new ByteArrayInputStream(body) {
                public synchronized int read(byte[] b, int off, int len) {
                    return super.read(b, off, Math.min(len, 8192));
                }
            };
            LocalVideo v = store.save("Local test", body.length, input, () -> Unit.INSTANCE, (a,b) -> Unit.INSTANCE);
            if (!Arrays.equals(body, Files.readAllBytes(v.getFile().toPath()))) throw new AssertionError();
            if (!store.remove(v)) throw new AssertionError();
            System.out.println("bytes=" + body.length + " verified");
        } finally {
            kotlin.io.FilesKt.deleteRecursively(base);
        }
    }
}
