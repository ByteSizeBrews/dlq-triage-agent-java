package com.bytesizebrews.dlqtriage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.Message;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AgentLoopTest {
    private static final String MODEL = "test-model";
    private static final String PROMPT = "Triage msg-001.";

    private final DlqTools tools = new DlqTools(DlqStore.createSynthetic());
    private Path tracePath;
    private TraceLog trace;

    @BeforeEach
    void openTrace(@TempDir Path directory) throws IOException {
        tracePath = directory.resolve("trace.jsonl");
        trace = new TraceLog(tracePath);
    }

    @AfterEach
    void closeTrace() throws IOException {
        trace.close();
    }

    @Test
    void endTurnStopsAfterOneCallWithModelAndPrompt() {
        var model = new FakeModel(Replies.with("end_turn", Replies.text("Done.")));

        run(model);

        assertEquals(1, model.requests().size());
        JsonNode request = model.requests().get(0);
        assertEquals(MODEL, request.path("model").asText());
        assertEquals(1, request.path("messages").size());
        assertEquals("user", request.path("messages").path(0).path("role").asText());
        assertEquals(PROMPT, request.path("messages").path(0).path("content").asText());
    }

    @Test
    void requestCarriesTheTokenLimitEffortAndBothTools() {
        var model = new FakeModel(Replies.with("end_turn", Replies.text("Done.")));

        run(model);

        JsonNode request = model.requests().get(0);
        assertEquals(16_000, request.path("max_tokens").asInt());
        assertEquals("medium", request.path("output_config").path("effort").asText());
        assertEquals(List.of("get_dlq_message", "classify"), values(request.path("tools"), "name"));
        assertEquals(
                DlqTools.CATEGORIES.size(),
                request.path("tools").path(1).path("input_schema").path("properties")
                        .path("category").path("enum").size());
    }

    @Test
    void toolUseThenEndTurnSendsAllResultsInOneUserMessage() {
        var model = new FakeModel(
                Replies.with("tool_use",
                        Replies.thinking("signature-123"),
                        classifyCall(),
                        Replies.toolUse("toolu_2", "delete_message", Map.of("id", "msg-001"))),
                Replies.with("end_turn", Replies.text("Done.")));

        run(model);

        assertEquals("transient", tools.labels().get("msg-001"));
        assertEquals(2, model.requests().size());

        JsonNode messages = model.requests().get(1).path("messages");
        assertEquals(List.of("user", "assistant", "user"), values(messages, "role"));
        assertEquals("signature-123", messages.path(1).path("content").path(0).path("signature").asText());

        JsonNode results = messages.path(2).path("content");
        assertEquals(List.of("toolu_1", "toolu_2"), values(results, "tool_use_id"));
        assertFalse(results.path(0).path("is_error").asBoolean());
        assertTrue(results.path(1).path("is_error").asBoolean());
    }

    @Test
    void toolUseForeverStopsAtTenCalls() {
        Message[] replies = IntStream.rangeClosed(1, 11)
                .mapToObj(i -> Replies.with("tool_use",
                        Replies.toolUse("toolu_" + i, "get_dlq_message", Map.of("id", "msg-001"))))
                .toArray(Message[]::new);
        var model = new FakeModel(replies);

        assertThrows(IllegalStateException.class, () -> run(model));

        assertEquals(10, model.requests().size());
    }

    @Test
    void refusalThrowsWithoutRunningTools() {
        var model = new FakeModel(Replies.refusal("cyber", classifyCall()));

        var error = assertThrows(IllegalStateException.class, () -> run(model));

        assertTrue(error.getMessage().contains("Refusal"));
        assertTrue(error.getMessage().contains("cyber"));
        assertTrue(tools.labels().isEmpty());
        assertEquals(1, model.requests().size());
    }

    @Test
    void refusalPutsTheCategoryInTheTrace() throws IOException {
        var model = new FakeModel(Replies.refusal("cyber"));

        assertThrows(IllegalStateException.class, () -> run(model));

        assertEquals("cyber", traceBody("response").path("stop_details").path("category").asText());
    }

    @Test
    void requestTraceContainsOnlyTheWireBody() throws IOException {
        var model = new FakeModel(Replies.with("end_turn", Replies.text("Done.")));

        run(model);

        JsonNode body = traceBody("request");
        List<String> keys = new ArrayList<>();
        body.fieldNames().forEachRemaining(keys::add);
        keys.sort(null);
        assertEquals(List.of("max_tokens", "messages", "model", "output_config", "tools"), keys);
    }

    @ParameterizedTest
    @ValueSource(strings = {"max_tokens", "pause_turn"}) // pause_turn: any stop reason the loop doesn't handle
    void otherStopReasonThrowsWithoutAnotherCall(String stopReason) {
        var model = new FakeModel(Replies.with(stopReason, Replies.text("Partial.")));

        assertThrows(IllegalStateException.class, () -> run(model));

        assertEquals(1, model.requests().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"max_tokens", "pause_turn"})
    void otherStopReasonThrowsWithoutRunningTools(String stopReason) {
        var model = new FakeModel(Replies.with(stopReason, classifyCall()));

        assertThrows(IllegalStateException.class, () -> run(model));

        assertTrue(tools.labels().isEmpty());
    }

    @Test
    void unknownContentBlockThrowsWithoutRunningEarlierToolCalls() {
        var model = new FakeModel(
                Replies.with("tool_use", classifyCall(), Map.of("type", "future_block")));

        var error = assertThrows(IllegalStateException.class, () -> run(model));

        assertTrue(error.getMessage().contains("future_block"));
        assertTrue(tools.labels().isEmpty());
        assertEquals(1, model.requests().size());
    }

    private static Map<String, Object> classifyCall() {
        return Replies.toolUse("toolu_1", "classify", Map.of("id", "msg-001", "category", "transient"));
    }

    private static List<String> values(JsonNode array, String field) {
        return array.findValuesAsText(field);
    }

    private void run(FakeModel model) {
        AgentLoop.run(model, MODEL, PROMPT, tools, trace);
    }

    private JsonNode traceBody(String kind) throws IOException {
        for (String line : Files.readAllLines(tracePath)) {
            JsonNode entry = ObjectMappers.jsonMapper().readTree(line);
            if (entry.path("kind").asText().equals(kind)) {
                return entry.path("body");
            }
        }
        throw new AssertionError("No " + kind + " entry in the trace.");
    }
}
