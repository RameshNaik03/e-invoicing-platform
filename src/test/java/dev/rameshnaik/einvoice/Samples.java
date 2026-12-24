package dev.rameshnaik.einvoice;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Samples {

    private Samples() {
    }

    public static byte[] bytes(String name) {
        try {
            return Files.readAllBytes(Path.of("samples", name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The valid UBL sample with one piece of text replaced. Fails if the text is not in the file. */
    public static byte[] validWith(String oldText, String newText) {
        return with("valid.xml", oldText, newText);
    }

    /** A sample with one piece of text replaced. Fails if the text is not in the file. */
    public static byte[] with(String name, String oldText, String newText) {
        String xml = new String(bytes(name), StandardCharsets.UTF_8);
        if (!xml.contains(oldText)) {
            throw new IllegalArgumentException("Not in the sample: " + oldText);
        }
        return xml.replace(oldText, newText).getBytes(StandardCharsets.UTF_8);
    }
}
