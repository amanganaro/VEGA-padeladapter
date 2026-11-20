package padeladapter.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Provides the PadelService jar as a local file that can be launched with {@code java -jar}.
 * <p>
 * The jar is embedded in this library as a plain resource ({@code /padel-service/PadelService-<version>.jar}), never
 * on the classpath. It is copied once to a user folder ({@link #defaultFolder()}), keeping the version in the file
 * name, so it is copied only when that version is missing; an existing file is never overwritten (on Windows it may
 * be locked by a running service). The copy goes to a temporary file that is then atomically renamed, so a
 * half-written jar never appears under the final name. Older versions are deleted on a best-effort basis.
 * <p>
 * The system property {@value #JAR_PROPERTY} points to a jar to use as it is (e.g. inside a container image): in that
 * case nothing is copied.
 */
final class LocalJar {

    private static final Logger LOG = Logger.getLogger(LocalJar.class.getName());

    /** System property with the path of a service jar to use instead of the embedded one. */
    static final String JAR_PROPERTY = "vega.padel.service.jar";
    /** System property with the folder where the embedded jar is copied (default: {@link #defaultFolder()}). */
    static final String FOLDER_PROPERTY = "vega.padel.folder";

    static final String JAR_PREFIX = "PadelService-";
    private static final String RESOURCE_FOLDER = "/padel-service/";

    private LocalJar() { }

    /** Version of the embedded service jar, from the filtered {@code padel-service.properties}. */
    static String embeddedVersion() throws IOException {
        try (InputStream in = LocalJar.class.getResourceAsStream("/padel-service.properties")) {
            if (in == null)
                throw new IOException("padel-service.properties not found in the adapter");
            Properties p = new Properties();
            p.load(in);
            String v = p.getProperty("padel.service.version");
            if (v == null || v.isBlank() || v.contains("${"))
                throw new IOException("Invalid PadelService version in padel-service.properties: " + v);
            return v.trim();
        }
    }

    /**
     * User folder for the service files: the same OS-specific locations the core uses for {@code vega-models}, with
     * {@code vega-padel} as the last component.
     */
    static Path defaultFolder() {
        String override = System.getProperty(FOLDER_PROPERTY);
        if (override != null && !override.isBlank())
            return Paths.get(override);
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win"))
            return Paths.get(home, "AppData", "Local", "vega-padel");
        if (os.contains("mac"))
            return Paths.get(home, "Library", "Application Support", "vega-padel");
        return Paths.get(home, ".local", "share", "vega-padel");
    }

    /**
     * Returns the jar to launch, copying the embedded one to {@code folder} if that version is not there yet.
     *
     * @param folder destination folder (created if missing)
     * @return path of a complete, launchable jar
     * @throws IOException if the jar cannot be found or copied
     */
    static Path ensure(Path folder) throws IOException {
        String configured = System.getProperty(JAR_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            Path p = Paths.get(configured);
            if (!Files.isRegularFile(p))
                throw new IOException("PadelService jar set with -D" + JAR_PROPERTY + " not found: " + p);
            return p;
        }

        String version = embeddedVersion();
        String fileName = JAR_PREFIX + version + ".jar";
        URL resource = LocalJar.class.getResource(RESOURCE_FOLDER + fileName);
        if (resource == null)
            throw new IOException("Embedded PadelService jar not found: " + RESOURCE_FOLDER + fileName);
        long expectedSize = resourceSize(resource);

        Files.createDirectories(folder);
        Path target = folder.resolve(fileName);
        if (isComplete(target, expectedSize)) {
            deleteOtherVersions(folder, fileName);
            return target;
        }

        Path tmp = folder.resolve(fileName + ".tmp-" + UUID.randomUUID());
        try {
            try (InputStream in = resource.openStream()) {
                Files.copy(in, tmp);
            }
            if (expectedSize >= 0 && Files.size(tmp) != expectedSize)
                throw new IOException("Incomplete copy of " + fileName + ": " + Files.size(tmp) + " of "
                        + expectedSize + " bytes");
            // Another process may have completed the same copy in the meantime: its file is as good as ours
            if (isComplete(target, expectedSize))
                return target;
            try {
                // Here the target is missing or truncated (wrong size), so replacing it is safe. On Windows an atomic
                // move replaces an existing file anyway, and fails if that file is locked by a running service.
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                if (!isComplete(target, expectedSize))
                    throw e;
            }
            LOG.info("PadelService " + version + " copied to " + target);
        } finally {
            Files.deleteIfExists(tmp);
        }
        deleteOtherVersions(folder, fileName);
        return target;
    }

    /** True if the file exists and has the expected size (any size when the expected one is unknown). */
    private static boolean isComplete(Path p, long expectedSize) throws IOException {
        return Files.isRegularFile(p) && (expectedSize < 0 || Files.size(p) == expectedSize);
    }

    /** Size of the resource in bytes, or -1 if unknown. */
    private static long resourceSize(URL resource) {
        try {
            URLConnection c = resource.openConnection();
            c.setUseCaches(false);
            long size = c.getContentLengthLong();
            try (InputStream ignored = c.getInputStream()) {
                // opened only to release the connection
            }
            return size;
        } catch (IOException e) {
            return -1;
        }
    }

    /** Deletes the jars of other versions and leftover temporary files; files in use are left alone. */
    private static void deleteOtherVersions(Path folder, String keep) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder, JAR_PREFIX + "*")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (name.equals(keep))
                    continue;
                // Temporary files of a copy still in progress in another process are recent: leave them
                if (name.contains(".tmp-") && Files.getLastModifiedTime(p).toMillis() > System.currentTimeMillis() - 3_600_000)
                    continue;
                try {
                    Files.delete(p);
                    LOG.fine("Deleted old PadelService file " + p);
                } catch (IOException e) {
                    LOG.log(Level.FINE, "Unable to delete " + p + " (probably in use)", e);
                }
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "Unable to clean up " + folder, e);
        }
    }
}
