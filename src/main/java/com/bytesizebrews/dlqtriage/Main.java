package com.bytesizebrews.dlqtriage;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public final class Main {
    private static final String DEFAULT_MODEL = "claude-opus-5-5";
    private static final DateTimeFormatter FILE_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        String model = environmentVariable("AGENT_MODEL").orElse(DEFAULT_MODEL);
        String apiKey = environmentVariable("DLQ_AGENT_API_KEY")
                .orElseThrow(() -> new IllegalStateException("Set the DLQ_AGENT_API_KEY environment variable."));

        DlqStore store = DlqStore.createSynthetic();
        String ids = store.all().stream().map(DlqMessage::id).collect(Collectors.joining(", "));
        String prompt = "Triage these dead-letter-queue messages: " + ids + ". "
                + "Read each one, record a label with the classify tool, then give a short summary.";

        DlqTools tools = new DlqTools(store);
        Path tracePath = Path.of("logs", "trace-" + FILE_TIMESTAMP.format(Instant.now()) + ".jsonl");

        AnthropicClient client = AnthropicOkHttpClient.builder().apiKey(apiKey).build();
        try (TraceLog trace = new TraceLog(tracePath)) {
            AgentLoop.run(request -> client.messages().create(request), model, prompt, tools, trace);
        } finally {
            client.close();
        }

        tools.labels().forEach((id, category) -> System.out.println(id + ": " + category));

        // The model can end its turn early, and a shorter list of labels is easy to miss.
        List<String> unlabelled = tools.unlabelledIds();
        if (!unlabelled.isEmpty()) {
            System.out.println("Not labelled: " + String.join(", ", unlabelled));
        }
    }

    private static Optional<String> environmentVariable(String name) {
        return Optional.ofNullable(System.getenv(name)).filter(value -> !value.isBlank());
    }
}
