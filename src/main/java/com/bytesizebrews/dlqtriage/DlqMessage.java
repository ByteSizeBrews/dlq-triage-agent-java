package com.bytesizebrews.dlqtriage;

public record DlqMessage(String id, String queue, int deliveryCount, String lastError, String body) {
}
