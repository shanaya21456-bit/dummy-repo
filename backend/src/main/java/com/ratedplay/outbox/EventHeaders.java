package com.ratedplay.outbox;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;

public final class EventHeaders {

    public static final String EVENT_TYPE = "event-type";
    public static final String OUTBOX_ID = "outbox-id";

    private EventHeaders() {
    }

    public static String eventType(ConsumerRecord<?, ?> record) {
        Header header = record.headers().lastHeader(EVENT_TYPE);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
