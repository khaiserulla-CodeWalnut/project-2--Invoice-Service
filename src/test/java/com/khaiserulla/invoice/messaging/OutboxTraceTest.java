package com.khaiserulla.invoice.messaging;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

// The relay resumes the trace saved with each invoice_outbox row, so InvoiceGenerated joins the order's trace.
class OutboxTraceTest {
    private static final String TRACE_ID = "80d1f14617f071bdf9f8f9cccd5f5f0e";
    private static final String SPAN_ID = "1098bcd4b3398980";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-" + SPAN_ID + "-01";

    @Test
    void currentReturnsTheRunningTraceAsTraceparent() {
        var span = Span.wrap(SpanContext.create(TRACE_ID, SPAN_ID, TraceFlags.getSampled(), TraceState.getDefault()));
        try (Scope ignored = Context.root().with(span).makeCurrent()) {
            assertEquals(TRACEPARENT, OutboxTrace.current());
        }
    }

    @Test
    void currentIsNullWithoutATrace() {
        assertNull(OutboxTrace.current());
    }

    @Test
    void resumeMakesTheSavedTraceCurrentAndRestoresAfterwards() {
        try (Scope ignored = OutboxTrace.resume(TRACEPARENT)) {
            assertEquals(TRACE_ID, Span.current().getSpanContext().getTraceId());
        }
        assertFalse(Span.current().getSpanContext().isValid());
    }

    @Test
    void resumeWithoutATraceparentChangesNothing() {
        try (Scope ignored = OutboxTrace.resume(null)) {
            assertFalse(Span.current().getSpanContext().isValid());
        }
    }
}
