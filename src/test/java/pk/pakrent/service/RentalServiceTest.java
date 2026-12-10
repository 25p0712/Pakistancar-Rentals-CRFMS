package pk.pakrent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import pk.pakrent.domain.billing.BillingFacts;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:pakrent-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.h2.console.enabled=false"
})
class RentalServiceTest {
    @Autowired
    private RentalService rentals;

    @Autowired
    private BillingService billing;

    @Autowired
    private JdbcTemplate db;

    @Test
    void overlappingBookingForTheSameCarIsRejected() {
        long customerId = customerId();
        LocalDateTime start = LocalDateTime.now().plusDays(35);
        LocalDateTime end = start.plusDays(2);

        rentals.createBooking(customerId, booking(4, start, end));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> rentals.createBooking(customerId, booking(4, start.plusHours(12), end.plusDays(1))));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    @Test
    void customerUnderTwentyOneCannotBookSelfDrive() {
        Map<String, Object> registration = new HashMap<>();
        registration.put("name", "Young Demo");
        registration.put("email", "young-" + System.nanoTime() + "@pakrent.test");
        registration.put("password", "RentalDemo123");
        registration.put("birthDate", LocalDate.now().minusYears(18).toString());
        long customerId = ((Number) rentals.register(registration).get("id")).longValue();
        LocalDateTime start = LocalDateTime.now().plusDays(50);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> rentals.createBooking(customerId, booking(2, start, start.plusDays(1))));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void driverBookingGetsAnAvailableDriver() {
        LocalDateTime start = LocalDateTime.now().plusDays(75);
        Map<String, Object> request = new HashMap<>(booking(3, 3, start, start.plusDays(2)));
        request.put("withDriver", true);

        Map<String, Object> created = rentals.createBooking(customerId(), request);

        assertEquals(4L, ((Number) created.get("DRIVERID")).longValue());
    }

    @Test
    void invoiceChargesLateHoursSeparatelyFromBookedDays() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 10, 10, 0);
        BillingFacts facts = new BillingFacts(
            new BigDecimal("10000"), start, start.plusDays(2), start.plusDays(2).plusHours(1),
            90, 80, 100, 700, true, new BigDecimal("4000"),
            new BigDecimal("1000"), new BigDecimal("20000")
        );

        var invoice = billing.calculate(facts);

        assertEquals(new BigDecimal("20000"), invoice.rent());
        assertEquals(new BigDecimal("600"), invoice.lateFine());
        assertEquals(new BigDecimal("38900"), invoice.total());
        assertEquals(new BigDecimal("18900"), invoice.balanceDue());
    }

    @Test
    void newestLicenceReviewReplacesThePreviousApproval() {
        Map<String, Object> registration = new HashMap<>();
        registration.put("name", "Document Demo");
        registration.put("email", "documents-" + System.nanoTime() + "@pakrent.test");
        registration.put("password", "RentalDemo123");
        registration.put("birthDate", LocalDate.now().minusYears(30).toString());
        long customerId = ((Number) rentals.register(registration).get("id")).longValue();
        rentals.saveLicenseExpiry(customerId, LocalDate.now().plusYears(2));
        rentals.addDocument(customerId, "CNIC", "not-a-public-file");
        rentals.addDocument(customerId, "LICENSE", "not-a-public-file");
        long cnicId = latestDocumentId(customerId, "CNIC");
        long firstLicenseId = latestDocumentId(customerId, "LICENSE");

        rentals.reviewDocument(cnicId, "APPROVED", "");
        rentals.reviewDocument(firstLicenseId, "APPROVED", "");
        assertEquals("APPROVED", rentals.publicUser(customerId).get("verificationStatus"));

        rentals.addDocument(customerId, "LICENSE", "replacement-not-a-public-file");
        long replacementId = latestDocumentId(customerId, "LICENSE");
        rentals.reviewDocument(replacementId, "REJECTED", "Please upload a clear image.");

        assertEquals("REJECTED", rentals.publicUser(customerId).get("verificationStatus"));
    }

    private long customerId() {
        return ((Number) rentals.authenticate("customer@pakrent.pk", "Pakistan123!").get("id")).longValue();
    }

    private long latestDocumentId(long userId, String type) {
        return db.queryForObject("""
            SELECT id FROM verification_documents
            WHERE user_id=? AND document_type=? ORDER BY id DESC LIMIT 1
            """, Long.class, userId, type);
    }

    private static Map<String, Object> booking(long vehicleId, LocalDateTime start, LocalDateTime end) {
        return booking(vehicleId, 2, start, end);
    }

    private static Map<String, Object> booking(long vehicleId, long branchId, LocalDateTime start, LocalDateTime end) {
        return Map.of(
            "vehicleId", vehicleId,
            "pickupBranchId", branchId,
            "returnBranchId", branchId,
            "startsAt", start.toString(),
            "endsAt", end.toString(),
            "withDriver", false
        );
    }
}
