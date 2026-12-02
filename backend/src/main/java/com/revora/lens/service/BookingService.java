package com.revora.lens.service;

import com.revora.lens.dto.BookingRequest;
import com.revora.lens.dto.BookingResponse;
import com.revora.lens.dto.ServiceItem;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class BookingService {

    private final ServiceCatalogService catalogService;
    private final Map<String, BookingResponse> bookings = new ConcurrentHashMap<>();

    public BookingService(ServiceCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    public BookingResponse createBooking(BookingRequest request) {
        ServiceItem service = catalogService.findBySlug(request.serviceSlug())
                .orElseThrow(() -> new IllegalArgumentException("Unknown Revora service slug: " + request.serviceSlug()));

        String bookingId = "REV-BK-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String slot = (request.preferredSlot() != null && !request.preferredSlot().isBlank())
                ? request.preferredSlot()
                : "Next Available Slot (Today / Tomorrow)";

        BookingResponse response = new BookingResponse(
                bookingId,
                "CONFIRMED_REQUEST",
                service.slug(),
                service.name(),
                service.startingPriceInr(),
                request.customerName().trim(),
                request.locality().trim(),
                slot,
                Instant.now(),
                "Your " + service.name() + " request has been logged for " + request.locality().trim()
                        + ". A Revora care coordinator will confirm technician arrival shortly."
        );

        bookings.put(bookingId, response);
        return response;
    }

    public Optional<BookingResponse> findBooking(String bookingId) {
        return Optional.ofNullable(bookings.get(bookingId));
    }
}
