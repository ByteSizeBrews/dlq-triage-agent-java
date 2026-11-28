package com.bytesizebrews.dlqtriage;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.Message;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

// Builds replies from the API's wire format, so the loop sees real SDK objects.
final class Replies {
    private Replies() {
    }

    static Message with(String stopReason, Object... content) {
        return build(stopReason, null, content);
    }

    static Message refusal(String category, Object... content) {
        return build("refusal",
                Map.of("type", "refusal", "category", category, "explanation", "Scripted refusal."),
                content);
    }

    static Map<String, Object> toolUse(String id, String name, Map<String, String> input) {
        return Map.of("type", "tool_use", "id", id, "name", name, "input", input,
                "caller", Map.of("type", "direct"));
    }

    static Map<String, Object> thinking(String signature) {
        return Map.of("type", "thinking", "thinking", "", "signature", signature);
    }

    static Map<String, Object> text(String text) {
        var block = new HashMap<String, Object>();
        block.put("type", "text");
        block.put("text", text);
        block.put("citations", null);
        return block;
    }

    private static Message build(String stopReason, Object stopDetails, Object[] content) {
        var message = new HashMap<String, Object>();
        message.put("id", "msg_test");
        message.put("type", "message");
        message.put("role", "assistant");
        message.put("model", "claude-opus-5-5");
        message.put("content", Arrays.asList(content));
        message.put("stop_reason", stopReason);
        message.put("stop_sequence", null);
        message.put("stop_details", stopDetails);
        message.put("usage", Map.of("input_tokens", 1, "output_tokens", 1));

        return ObjectMappers.jsonMapper().convertValue(message, Message.class);
    }
}
