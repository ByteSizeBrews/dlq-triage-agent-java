package com.bytesizebrews.dlqtriage;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.function.Function;

// Stands in for the API: returns scripted replies and records what the loop sent.
final class FakeModel implements Function<MessageCreateParams, Message> {
    private final Queue<Message> replies;
    private final List<JsonNode> requests = new ArrayList<>();

    FakeModel(Message... replies) {
        this.replies = new ArrayDeque<>(List.of(replies));
    }

    // Request bodies in wire format (snake_case keys).
    List<JsonNode> requests() {
        return requests;
    }

    @Override
    public Message apply(MessageCreateParams request) {
        requests.add(ObjectMappers.jsonMapper().valueToTree(request._body()));

        Message reply = replies.poll();
        if (reply == null) {
            // Not IllegalStateException: the loop throws that, and a test must not confuse the two.
            throw new UnsupportedOperationException("The fake model has no scripted reply left.");
        }
        return reply;
    }
}
