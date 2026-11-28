package com.bytesizebrews.dlqtriage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DlqToolsTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DlqTools tools = new DlqTools(DlqStore.createSynthetic());

    @Test
    void getMessageWithKnownIdReturnsTheMessage() throws JsonProcessingException {
        ToolResult result = dispatch("get_dlq_message", """
                {"id":"msg-001"}""");

        assertFalse(result.isError());
        JsonNode message = JSON.readTree(result.content());
        assertEquals("msg-001", message.path("id").asText());
        assertEquals(5, message.path("deliveryCount").asInt());
    }

    @Test
    void classifyWithValidCategoryRecordsTheLabel() throws JsonProcessingException {
        ToolResult result = dispatch("classify", """
                {"id":"msg-002","category":"poison"}""");

        assertFalse(result.isError());
        assertEquals("poison", tools.labels().get("msg-002"));
    }

    @Test
    void unlabelledIdsListsOnlyMessagesWithoutALabel() throws JsonProcessingException {
        dispatch("classify", """
                {"id":"msg-002","category":"poison"}""");

        assertEquals(
                List.of("msg-001", "msg-003", "msg-004", "msg-005", "msg-006", "msg-007"),
                tools.unlabelledIds());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"id\":\"msg-001\",\"category\":\"urgent\"}", // not in the enum
        "{\"id\":\"msg-001\",\"category\":\"POISON\"}", // enum is case sensitive
        "{\"id\":\"msg-001\",\"category\":7}",
        "{\"id\":\"msg-001\"}",
        "{\"category\":\"poison\"}",
        "{\"id\":\"msg-999\",\"category\":\"poison\"}",
    })
    void classifyWithBadInputReturnsErrorAndRecordsNothing(String inputJson) throws JsonProcessingException {
        ToolResult result = dispatch("classify", inputJson);

        assertTrue(result.isError());
        assertTrue(tools.labels().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{\"id\":42}",
        "{\"id\":null}",
        "{\"id\":\"msg-999\"}",
        "\"msg-001\"", // not an object
    })
    void getMessageWithMissingOrUnknownIdReturnsError(String inputJson) throws JsonProcessingException {
        ToolResult result = dispatch("get_dlq_message", inputJson);

        assertTrue(result.isError());
    }

    @Test
    void unknownToolReturnsError() throws JsonProcessingException {
        ToolResult result = dispatch("delete_message", """
                {"id":"msg-001"}""");

        assertTrue(result.isError());
        assertTrue(result.content().contains("delete_message"));
    }

    private ToolResult dispatch(String toolName, String inputJson) throws JsonProcessingException {
        return tools.dispatch(toolName, JSON.readTree(inputJson));
    }
}
