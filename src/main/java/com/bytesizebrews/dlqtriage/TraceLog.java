package com.bytesizebrews.dlqtriage;

import com.anthropic.core.ObjectMappers;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

// Writes request/response bodies to the console and a .jsonl file (one JSON object per line).
// Pass request and response bodies only, never headers: they can carry credentials.
public final class TraceLog implements AutoCloseable {
    // The SDK's own mapper turns its request and response objects into the wire format.
    private static final JsonMapper JSON = ObjectMappers.jsonMapper();

    private final Writer file;

    public TraceLog(Path path) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        file = Files.newBufferedWriter(path);
    }

    public void write(String kind, Object body) {
        ObjectNode entry = JSON.createObjectNode();
        entry.put("ts", Instant.now().toString());
        entry.put("kind", kind);
        entry.set("body", JSON.valueToTree(body));
        String line = entry.toString();

        try {
            file.write(line + "\n");
            file.flush();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write to the trace file.", exception);
        }
        System.out.println("[" + kind + "] " + line);
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}
