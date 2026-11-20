package padeladapter.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalJarTest {

    @TempDir
    Path folder;

    @AfterEach
    void clearProperty() {
        System.clearProperty(LocalJar.JAR_PROPERTY);
    }

    @Test
    void copiesOnceThenReuses() throws Exception {
        Path jar = LocalJar.ensure(folder);
        assertTrue(Files.isRegularFile(jar));
        assertEquals("PadelService-" + LocalJar.embeddedVersion() + ".jar", jar.getFileName().toString());
        long size = Files.size(jar);
        assertTrue(size > 1_000_000, "the embedded jar is the full service, got " + size + " bytes");

        FileTime old = FileTime.fromMillis(System.currentTimeMillis() - 86_400_000L);
        Files.setLastModifiedTime(jar, old);
        assertEquals(jar, LocalJar.ensure(folder));
        assertEquals(old, Files.getLastModifiedTime(jar), "a complete jar must not be copied again");
    }

    @Test
    void replacesATruncatedJar() throws Exception {
        Path jar = LocalJar.ensure(folder);
        long size = Files.size(jar);
        Files.write(jar, new byte[100]);
        LocalJar.ensure(folder);
        assertEquals(size, Files.size(jar));
    }

    @Test
    void deletesOtherVersionsAndOldTemporaryFiles() throws Exception {
        Path oldJar = Files.write(folder.resolve("PadelService-0.9.0.jar"), new byte[10]);
        Path oldTmp = Files.write(folder.resolve("PadelService-0.9.0.jar.tmp-abc"), new byte[10]);
        Files.setLastModifiedTime(oldTmp, FileTime.fromMillis(System.currentTimeMillis() - 7_200_000L));
        Path freshTmp = Files.write(folder.resolve("PadelService-1.0.0.jar.tmp-def"), new byte[10]);
        Path other = Files.write(folder.resolve("padel-service.log"), new byte[10]);

        LocalJar.ensure(folder);
        assertFalse(Files.exists(oldJar));
        assertFalse(Files.exists(oldTmp));
        assertTrue(Files.exists(freshTmp), "a recent temporary file may be a copy in progress in another process");
        assertTrue(Files.exists(other));
    }

    @Test
    void propertyOverridesTheEmbeddedJar() throws Exception {
        Path custom = Files.write(folder.resolve("custom.jar"), new byte[10]);
        System.setProperty(LocalJar.JAR_PROPERTY, custom.toString());
        Path sub = folder.resolve("sub");
        assertEquals(custom, LocalJar.ensure(sub));
        assertFalse(Files.exists(sub), "nothing must be copied when the jar is given");

        System.setProperty(LocalJar.JAR_PROPERTY, folder.resolve("missing.jar").toString());
        assertThrows(java.io.IOException.class, () -> LocalJar.ensure(folder));
    }
}
