package com.bytesizebrews.dlqtriage;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RefusalStopDetails;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.bytesizebrews.dlqtriage.DlqTools;
import com.bytesizebrews.dlqtriage.ToolResult;
import com.bytesizebrews.dlqtriage.TraceLog;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.function.Function;

public final class AgentLoop {
    // Limits cost if the model never stops asking for tools.
    private static final int MAX_ITERATIONS = 10;

    private AgentLoop() {
    }

    public static void run(
            Function<MessageCreateParams, Message> createMessage,
            String model,
            String userPrompt,
            DlqTools tools,
            TraceLog trace) {
        // The API is stateless, so this builder holds the whole conversation and every request resends it.
        MessageCreateParams.Builder conversation = MessageCreateParams.builder()
                .model(model)
                .maxTokens(16_000)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .addUserMessage(userPrompt);
        DlqTools.definitions().forEach(conversation::addTool);

        for (int iteration = 1; iteration <= MAX_ITERATIONS; iteration++) {
            MessageCreateParams request = conversation.build();
            trace.write("request", request._body());
            Message response = createMessage.apply(request);
            trace.write("response", response);

            // Both checks run before any tool, so a refused, cut-off or unfamiliar reply changes nothing.
            StopReason stopReason = requireSupportedStopReason(response);
            requireSupportedContent(response);

            // The reply goes back into the history unchanged, thinking blocks and signatures included.
            conversation.addMessage(response);
            if (stopReason.equals(StopReason.END_TURN)) {
                return;
            }
            // The API expects the results for every tool call together in the next user message.
            conversation.addUserMessageOfContentBlockParams(runTools(response, tools));
        }

        throw new IllegalStateException("No end_turn after %d iterations; stopping.".formatted(MAX_ITERATIONS));
    }

    private static StopReason requireSupportedStopReason(Message response) {
        StopReason stopReason = response.stopReason()
                .orElseThrow(() -> new IllegalStateException("The reply has no stop reason; no tools were run."));

        // No fallback to another model, on purpose: message bodies are untrusted, so a refusal stops the run.
        if (stopReason.equals(StopReason.REFUSAL)) {
            throw new IllegalStateException(
                    "Refusal (category: %s). Run stopped; no tools were run.".formatted(refusalCategory(response)));
        }
        if (stopReason.equals(StopReason.MAX_TOKENS)) {
            throw new IllegalStateException("Reply was cut off at maxTokens; no tools were run.");
        }
        if (!stopReason.equals(StopReason.TOOL_USE) && !stopReason.equals(StopReason.END_TURN)) {
            throw new IllegalStateException("Unexpected stop reason: " + stopReason.asString());
        }
        return stopReason;
    }

    private static String refusalCategory(Message response) {
        return response.stopDetails()
                .flatMap(RefusalStopDetails::category)
                .map(RefusalStopDetails.Category::asString)
                .orElse("none");
    }

    private static void requireSupportedContent(Message response) {
        for (ContentBlock block : response.content()) {
            if (!(block.isText() || block.isThinking() || block.isRedactedThinking() || block.isToolUse())) {
                throw new IllegalStateException(
                        "Unhandled content block: %s; no tools were run.".formatted(blockType(block)));
            }
        }
    }

    private static String blockType(ContentBlock block) {
        return block._json()
                .map(json -> ObjectMappers.jsonMapper().<JsonNode>valueToTree(json).path("type").asText())
                .orElse("unknown");
    }

    private static List<ContentBlockParam> runTools(Message response, DlqTools tools) {
        return response.content().stream()
                .flatMap(block -> block.toolUse().stream())
                .map(toolUse -> runTool(toolUse, tools))
                .toList();
    }

    private static ContentBlockParam runTool(ToolUseBlock toolUse, DlqTools tools) {
        JsonNode input = ObjectMappers.jsonMapper().valueToTree(toolUse._input());
        ToolResult result = tools.dispatch(toolUse.name(), input);
        return ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                .toolUseId(toolUse.id())
                .content(result.content())
                .isError(result.isError())
                .build());
    }
}
