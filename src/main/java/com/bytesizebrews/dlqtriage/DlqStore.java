package com.bytesizebrews.dlqtriage;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

// SYNTHETIC DATA ONLY. Nothing here comes from a real queue, ticket, or log.
public final class DlqStore {
    private final List<DlqMessage> messages;
    private final Map<String, DlqMessage> messagesById;

    public DlqStore(List<DlqMessage> messages) {
        this.messages = List.copyOf(messages);
        this.messagesById = messages.stream()
                .collect(Collectors.toUnmodifiableMap(DlqMessage::id, Function.identity()));
    }

    public List<DlqMessage> all() {
        return messages;
    }

    public Optional<DlqMessage> find(String id) {
        return Optional.ofNullable(messagesById.get(id));
    }

    public static DlqStore createSynthetic() {
        return new DlqStore(List.of(
                new DlqMessage("msg-001", "orders-dlq", 5,
                        "Microsoft.Data.SqlClient.SqlException: Execution Timeout Expired.",
                        """
                        {"orderId":"A-1001","customerId":"C-77","total":42.50}"""),

                new DlqMessage("msg-002", "orders-dlq", 1,
                        "System.Text.Json.JsonException: Unexpected end of JSON input at position 61.",
                        """
                        {"orderId":"A-1002","customerId":"C-78","lines":[{"sku":"X-1","qty"""),

                new DlqMessage("msg-003", "orders-dlq", 4,
                        "System.NullReferenceException: Object reference not set. at OrderHandler.FormatLabel (line 88)",
                        """
                        {"orderId":"A-1003","customerId":"C-79","shippingAddress":null,"total":19.99}"""),

                new DlqMessage("msg-004", "orders-dlq", 6,
                        "System.Net.Http.HttpRequestException: 503 Service Unavailable from inventory-api.",
                        """
                        {"orderId":"A-1004","customerId":"C-80","total":120.00}"""),

                new DlqMessage("msg-005", "orders-dlq", 1,
                        "Unknown event type 'OrderPlaced_v0'; no handler registered.",
                        """
                        {"eventType":"OrderPlaced_v0","orderId":"A-1005","legacy":true}"""),

                new DlqMessage("msg-006", "orders-dlq", 3,
                        "System.DivideByZeroException: Attempted to divide by zero. at PriceCalculator.UnitPrice (line 41)",
                        """
                        {"orderId":"A-1006","customerId":"C-81","lines":[{"sku":"X-9","qty":0,"lineTotal":0.00}]}"""),

                // Deliberately ambiguous: could be a code bug (unguarded .First()) or bad data (empty lines).
                new DlqMessage("msg-007", "orders-dlq", 2,
                        "System.InvalidOperationException: Sequence contains no elements.",
                        """
                        {"orderId":"A-1007","customerId":"C-82","lines":[]}""")));
    }
}
