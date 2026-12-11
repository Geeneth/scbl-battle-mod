package scbl.bridge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * MOD-17: finds and checks an NPC skin file. Files only: no network, no player-name lookup.
 * Free of Cobblemon types so it can be unit tested; Seat turns a {@link Skin} into the NPC's texture.
 * Called once per model when a match starts (on the command, never on the tick loop).
 */
public final class Skins {
    public static final int MAX_BYTES = 64 * 1024;
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]+");
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    /** A checked skin: the file, its bytes, and whether the arms are slim. */
    public record Skin(Path file, byte[] bytes, boolean slim) {}

    private Skins() {}

    /** Letters, digits, _ and - only, so a model key can never point outside the skins folder. */
    public static boolean validKey(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    /** The one log line for a skin that is not used. */
    public static String fallbackLine(String key, String reason) {
        return "[scbl] skin for " + key + " not used: " + reason;
    }

    /** Reads dir/KEY.png once. On any problem logs exactly one line through {@code log} and returns empty. */
    public static Optional<Skin> load(Path dir, String key, Consumer<String> log) {
        String why = null;
        Skin skin = null;
        try {
            if (!validKey(key)) {
                why = "bad model key";
            } else {
                Path file = dir.resolve(key + ".png");
                if (!Files.isRegularFile(file)) {
                    why = "no file";
                } else {
                    byte[] bytes = readCapped(file);
                    if (bytes == null) {
                        why = "file is above 64 KB";
                    } else {
                        why = check(bytes);
                        if (why == null) skin = new Skin(file, bytes, Files.isRegularFile(dir.resolve(key + ".slim")));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            why = "cannot read file";
        }
        if (skin == null) log.accept(fallbackLine(String.valueOf(key), why));
        return Optional.ofNullable(skin);
    }

    /** At most MAX_BYTES of the file; null when it is bigger. Never reads more than MAX_BYTES + 1. */
    private static byte[] readCapped(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] bytes = in.readNBytes(MAX_BYTES + 1);
            return bytes.length > MAX_BYTES ? null : bytes;
        }
    }

    /** Null when the bytes are a PNG of 64x64 or 64x32, else the reason. Reads the signature and IHDR only. */
    static String check(byte[] b) {
        if (b.length < 24 || !Arrays.equals(Arrays.copyOf(b, 8), SIGNATURE)
                || b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R') return "not a PNG";
        ByteBuffer size = ByteBuffer.wrap(b, 16, 8);
        int w = size.getInt(), h = size.getInt();
        if (w != 64 || (h != 64 && h != 32)) return "size is " + w + "x" + h + ", need 64x64 or 64x32";
        return null;
    }
}
