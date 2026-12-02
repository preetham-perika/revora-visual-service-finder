package com.revora.lens.dto;

import java.time.Instant;

public record BookingResponse(
        String bookingId,
        String status,
        String serviceSlug,
        String serviceName,
        int estimatedStartingPriceInr,
        String customerName,
        String locality,
        String preferredSlot,
        Instant createdAt,
        String message
) {
}
