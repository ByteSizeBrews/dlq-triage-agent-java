package com.bytesizebrews.dlqtriage;

import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.Tool;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class DlqTools {
    public static final List<String> CATEGORIES = List.of("transient", "poison", "code-bug", "unknown");

    private static final ObjectMapper JSON = new ObjectMapper();

    private final DlqStore store;
    private final Map<String, String> labels = new LinkedHashMap<>();

    public DlqTools(DlqStore store) {
        this.store = store;
    }

    public Map<String, String> labels() {
        return Collections.unmodifiableMap(labels);
    }

    public List<String> unlabelledIds() {
        return store.all().stream()
                .map(DlqMessage::id)
                .filter(id -> !labels.containsKey(id))
                .toList();
    }

    public static List<Tool> definitions() {
        return List.of(
                Tool.builder()
                        .name("get_dlq_message")
                        .description("Fetch one dead-letter-queue message by id: its last error, delivery count, and body.")
                        .inputSchema(Tool.InputSchema.builder()
                                .properties(Tool.InputSchema.Properties.builder()
                                        .putAdditionalProperty("id",
                                                stringProperty("Message id, for example msg-001."))
                                        .build())
                                .required(List.of("id"))
                                .build())
                        .build(),
                Tool.builder()
                        .name("classify")
                        .description("Record your triage label for one DLQ message. Call once per message.")
                        .inputSchema(Tool.InputSchema.builder()
                                .properties(Tool.InputSchema.Properties.builder()
                                        .putAdditionalProperty("id",
                                                stringProperty("Id of the message being labelled."))
                                        .putAdditionalProperty("category",
                                                enumProperty(CATEGORIES, "The triage label."))
                                        .build())
                                .required(List.of("id", "category"))
                                .build())
                        .build());
    }

    // The name and input are untrusted model output. Bad ones return an error result instead of
    // throwing, so the model has a chance to correct itself.
    public ToolResult dispatch(String toolName, JsonNode input) {
        return switch (toolName) {
            case "get_dlq_message" -> getMessage(input);
            case "classify" -> classify(input);
            default -> error("Unknown tool '%s'. Available tools: get_dlq_message, classify.".formatted(toolName));
        };
    }

    private ToolResult getMessage(JsonNode input) {
        Optional<String> id = stringField(input, "id");
        if (id.isEmpty()) {
            return error("Missing or non-string 'id'.");
        }

        return store.find(id.get())
                .map(message -> success(toJson(message)))
                .orElseGet(() -> unknownId(id.get()));
    }

    private ToolResult classify(JsonNode input) {
        Optional<String> id = stringField(input, "id");
        if (id.isEmpty()) {
            return error("Missing or non-string 'id'.");
        }
        Optional<String> category = stringField(input, "category");
        if (category.isEmpty()) {
            return error("Missing or non-string 'category'.");
        }
        if (!CATEGORIES.contains(category.get())) {
            return error("Invalid category '%s'. Allowed: %s."
                    .formatted(category.get(), String.join(", ", CATEGORIES)));
        }
        if (store.find(id.get()).isEmpty()) {
            return unknownId(id.get());
        }

        labels.put(id.get(), category.get());
        return success("Recorded %s as %s.".formatted(id.get(), category.get()));
    }

    // Insertion-ordered maps keep the schema, and so the request, identical from run to run.
    private static JsonValue stringProperty(String description) {
        var property = new LinkedHashMap<String, Object>();
        property.put("type", "string");
        property.put("description", description);
        return JsonValue.from(property);
    }

    private static JsonValue enumProperty(List<String> allowedValues, String description) {
        var property = new LinkedHashMap<String, Object>();
        property.put("type", "string");
        property.put("enum", allowedValues);
        property.put("description", description);
        return JsonValue.from(property);
    }

    private static Optional<String> stringField(JsonNode input, String name) {
        JsonNode value = input.path(name);
        return value.isTextual() ? Optional.of(value.asText()) : Optional.empty();
    }

    private static String toJson(DlqMessage message) {
        try {
            return JSON.writeValueAsString(message);
        } catch (JsonProcessingException exception) {
            throw new UncheckedIOException("Could not serialize message " + message.id(), exception);
        }
    }

    private static ToolResult success(String content) {
        return new ToolResult(content, false);
    }

    private static ToolResult unknownId(String id) {
        return error("No message with id '%s'.".formatted(id));
    }

    private static ToolResult error(String message) {
        return new ToolResult(message, true);
    }
}
