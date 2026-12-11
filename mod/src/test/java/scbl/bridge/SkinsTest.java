package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** MOD-17: skin file and name checks. Free of Cobblemon types so they run without a server. */
class SkinsTest {
    @TempDir Path dir;

    /** A PNG signature plus an IHDR chunk of the given size; the checks look at nothing else. */
    static byte[] png(int w, int h) {
        ByteBuffer b = ByteBuffer.allocate(33);
        b.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        b.putInt(13).put(new byte[] {'I', 'H', 'D', 'R'}).putInt(w).putInt(h);
        b.put(new byte[] {8, 6, 0, 0, 0}).putInt(0);
        return b.array();
    }

    private final List<String> logs = new ArrayList<>();

    private Optional<Skins.Skin> load(String key) {
        return Skins.load(dir, key, logs::add);
    }

    @Test
    void valid64x64BecomesSkinWithBytesAndClassicModel() throws IOException {
        byte[] bytes = png(64, 64);
        Files.write(dir.resolve("claude-sonnet.png"), bytes);
        Skins.Skin s = load("claude-sonnet").orElseThrow();
        assertArrayEquals(bytes, s.bytes());
        assertFalse(s.slim());
        assertEquals(dir.resolve("claude-sonnet.png"), s.file());
        assertTrue(logs.isEmpty());
    }

    @Test
    void oldFormat64x32IsAccepted() throws IOException {
        Files.write(dir.resolve("k.png"), png(64, 32));
        assertTrue(load("k").isPresent());
    }

    @Test
    void slimMarkerFileMakesItSlim() throws IOException {
        Files.write(dir.resolve("k_1.png"), png(64, 64));
        Files.write(dir.resolve("k_1.slim"), new byte[0]);
        assertTrue(load("k_1").orElseThrow().slim());
    }

    @Test
    void missingFileFallsBackWithOneLine() {
        assertTrue(load("nobody").isEmpty());
        assertEquals(List.of("[scbl] skin for nobody not used: no file"), logs);
    }

    @Test
    void notAPngFallsBackWithOneLine() throws IOException {
        Files.write(dir.resolve("k.png"), "GIF89a not a png at all, but long enough to read".getBytes());
        assertTrue(load("k").isEmpty());
        assertEquals(1, logs.size());
        assertEquals("[scbl] skin for k not used: not a PNG", logs.get(0));
    }

    @Test
    void emptyAndTruncatedFilesFallBack() throws IOException {
        Files.write(dir.resolve("e.png"), new byte[0]);
        Files.write(dir.resolve("t.png"), java.util.Arrays.copyOf(png(64, 64), 12));
        assertTrue(load("e").isEmpty());
        assertTrue(load("t").isEmpty());
        assertEquals(2, logs.size());
    }

    @Test
    void wrongSizeFallsBackWithOneLine() throws IOException {
        Files.write(dir.resolve("k.png"), png(128, 128));
        assertTrue(load("k").isEmpty());
        assertEquals(List.of("[scbl] skin for k not used: size is 128x128, need 64x64 or 64x32"), logs);
    }

    @Test
    void fileAbove64KbFallsBackWithOneLine() throws IOException {
        byte[] big = new byte[Skins.MAX_BYTES + 1];
        System.arraycopy(png(64, 64), 0, big, 0, 33);
        Files.write(dir.resolve("k.png"), big);
        assertTrue(load("k").isEmpty());
        assertEquals(List.of("[scbl] skin for k not used: file is above 64 KB"), logs);
    }

    @Test
    void fileOfExactly64KbIsAccepted() throws IOException {
        byte[] max = new byte[Skins.MAX_BYTES];
        System.arraycopy(png(64, 64), 0, max, 0, 33);
        Files.write(dir.resolve("k.png"), max);
        assertTrue(load("k").isPresent());
    }

    @Test
    void keysWithPathCharactersAreRefusedAndNeverTouchTheDisk() throws IOException {
        Path outside = dir.resolveSibling("evil.png");
        Files.write(outside, png(64, 64));
        try {
            for (String key : new String[] {"../evil", "a/b", "..", "a\\b", "a.b", "", "k\u0000", "ké"}) {
                logs.clear();
                assertTrue(load(key).isEmpty(), key);
                assertEquals(1, logs.size(), key);
                assertTrue(logs.get(0).endsWith("not used: bad model key"), logs.get(0));
            }
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void nullKeyAndMissingFolderFallBack() {
        assertTrue(Skins.load(dir, null, logs::add).isEmpty());
        assertTrue(Skins.load(dir.resolve("nope"), "k", logs::add).isEmpty());
        assertEquals(2, logs.size());
    }

    @Test
    void aDirectoryNamedLikeTheSkinFallsBack() throws IOException {
        Files.createDirectory(dir.resolve("k.png"));
        assertTrue(load("k").isEmpty());
        assertEquals(1, logs.size());
    }

    @Test
    void keyNameRule() {
        assertTrue(Skins.validKey("claude-sonnet_4"));
        assertFalse(Skins.validKey("a.b"));
        assertFalse(Skins.validKey("../x"));
    }
}
