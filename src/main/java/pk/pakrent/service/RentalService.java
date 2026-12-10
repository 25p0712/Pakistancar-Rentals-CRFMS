package pk.pakrent.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pk.pakrent.domain.billing.BillingFacts;
import pk.pakrent.domain.billing.InvoiceBreakdown;
import pk.pakrent.domain.policy.SelfDriveEligibilityPolicy;

@Service
public class RentalService {
    private final JdbcTemplate db;
    private final BillingService billing;
    private final SelfDriveEligibilityPolicy selfDrivePolicy;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    public RentalService(JdbcTemplate db, BillingService billing, SelfDriveEligibilityPolicy selfDrivePolicy) {
        this.db = db;
        this.billing = billing;
        this.selfDrivePolicy = selfDrivePolicy;
    }

    public String documentPath(long documentId) {
        return db.queryForObject("SELECT file_path FROM verification_documents WHERE id=?", String.class, documentId);
    }

    public void recordInspectionPhotos(long bookingId, String stage, List<String> paths) {
        String requiredStatus = "PICKUP".equals(stage) ? "ACTIVE" : "RETURNED";
        if (!List.of("PICKUP", "RETURN").contains(stage)
            || !exists("SELECT COUNT(*) FROM bookings WHERE id=? AND status=?", bookingId, requiredStatus)) {
            throw badRequest("Photos can only be added to a completed pickup or return inspection.");
        }
        for (String path : paths) {
            db.update("INSERT INTO inspection_photos(booking_id, stage, file_path) VALUES (?, ?, ?)",
                bookingId, stage, path);
        }
    }

    public List<Map<String, Object>> inspectionPhotos(long bookingId, long requesterId, String role) {
        if ("CUSTOMER".equals(role) && !exists(
            "SELECT COUNT(*) FROM bookings WHERE id=? AND customer_id=?", bookingId, requesterId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Inspection photos were not found.");
        }
        return db.queryForList("""
            SELECT id, booking_id AS bookingId, stage, created_at AS createdAt
            FROM inspection_photos WHERE booking_id=? ORDER BY created_at
            """, bookingId);
    }

    public String inspectionPhotoPath(long photoId, long requesterId, String role) {
        if ("CUSTOMER".equals(role) && !exists("""
            SELECT COUNT(*) FROM inspection_photos p JOIN bookings b ON b.id=p.booking_id
            WHERE p.id=? AND b.customer_id=?
            """, photoId, requesterId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Inspection photo was not found.");
        }
        return db.queryForObject("SELECT file_path FROM inspection_photos WHERE id=?", String.class, photoId);
    }

    public Map<String, Object> register(Map<String, Object> form) {
        String name = requiredText(form, "name");
        String email = requiredText(form, "email").toLowerCase();
        String password = requiredText(form, "password");
        if (password.length() < 8) {
            throw badRequest("Choose a password with at least 8 characters.");
        }
        LocalDate birthDate = LocalDate.parse(requiredText(form, "birthDate"));
        try {
            db.update("""
                INSERT INTO users(name, email, password_hash, role, phone, birth_date)
                VALUES (?, ?, ?, 'CUSTOMER', ?, ?)
                """, name, email, passwords.encode(password), text(form, "phone"), birthDate);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account already uses that email.");
        }
        long id = db.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        addNotification(id, "Welcome to Pakistan Car Rentals. Submit your documents to verify your account.");
        return publicUser(id);
    }

    private List<Map<String, Object>> bookingsForQuery(long bookingId) {
        return db.queryForList("""
            SELECT r.id, r.customer_id AS customerId, u.name AS customer, r.vehicle_id AS vehicleId,
                   CONCAT(v.make, ' ', v.model) AS vehicle, r.driver_id AS driverId,
                   d.name AS driver, p.city AS pickupCity, q.city AS returnCity,
                   r.starts_at AS startsAt, r.ends_at AS endsAt, r.status, r.with_driver AS withDriver,
                   r.trip_status AS tripStatus,
                   r.deposit, r.invoice_total AS invoiceTotal, r.refund, r.pickup_fuel AS pickupFuel,
                   r.pickup_odometer AS pickupOdometer, r.pickup_notes AS pickupNotes, r.return_fuel AS returnFuel,
                   r.return_odometer AS returnOdometer, r.return_notes AS returnNotes
            FROM bookings r JOIN users u ON u.id=r.customer_id
            JOIN vehicles v ON v.id=r.vehicle_id
            LEFT JOIN users d ON d.id=r.driver_id
            JOIN branches p ON p.id=r.pickup_branch_id
            JOIN branches q ON q.id=r.return_branch_id
            WHERE r.id=?
            """, bookingId);
    }

    public Map<String, Object> authenticate(String email, String password) {
        List<Map<String, Object>> rows = db.queryForList("SELECT * FROM users WHERE email = ?", email.toLowerCase());
        if (rows.isEmpty() || !passwords.matches(password, String.valueOf(rows.get(0).get("PASSWORD_HASH")))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect.");
        }
        return publicUser(((Number) rows.get(0).get("ID")).longValue());
    }

    public Map<String, Object> createStaffUser(Map<String, Object> form) {
        String role = requiredText(form, "role").toUpperCase();
        if (!List.of("BRANCH_STAFF", "DRIVER", "FLEET_MANAGER", "ADMIN").contains(role)) {
            throw badRequest("Choose a valid staff role.");
        }
        String email = requiredText(form, "email").toLowerCase();
        String password = requiredText(form, "password");
        if (password.length() < 8) {
            throw badRequest("Choose a password with at least 8 characters.");
        }
        Long branchId = form.get("branchId") == null ? null : number(form, "branchId");
        try {
            db.update("""
                INSERT INTO users(name, email, password_hash, role, phone, branch_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """, requiredText(form, "name"), email, passwords.encode(password), role,
                text(form, "phone"), branchId);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account already uses that email.");
        }
        long id = db.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        return publicUser(id);
    }

    public Map<String, Object> publicUser(long userId) {
        Map<String, Object> row = one("""
            SELECT id, name, email, role, phone, birth_date AS birthDate,
                   license_expiry AS licenseExpiry, verification_status AS verificationStatus,
                   blacklisted, branch_id AS branchId
            FROM users WHERE id = ?
            """, userId);
        Map<String, Object> profile = new java.util.LinkedHashMap<>();
        profile.put("id", row.get("ID"));
        profile.put("name", row.get("NAME"));
        profile.put("email", row.get("EMAIL"));
        profile.put("role", row.get("ROLE"));
        profile.put("phone", row.get("PHONE"));
        profile.put("birthDate", row.get("BIRTHDATE"));
        profile.put("licenseExpiry", row.get("LICENSEEXPIRY"));
        profile.put("verificationStatus", row.get("VERIFICATIONSTATUS"));
        profile.put("blacklisted", row.get("BLACKLISTED"));
        profile.put("branchId", row.get("BRANCHID"));
        return profile;
    }

    public List<Map<String, Object>> branches() {
        return db.queryForList("SELECT id, name, city, address, transfer_fee AS transferFee FROM branches ORDER BY city, name");
    }

    public List<Map<String, Object>> categories() {
        return db.queryForList("SELECT id, name, description FROM categories ORDER BY name");
    }

    public List<Map<String, Object>> vehicles(Map<String, String> filters) {
        StringBuilder sql = new StringBuilder("""
            SELECT v.id, v.make, v.model, v.registration_no AS registrationNo,
                   v.daily_rate AS dailyRate, v.transmission, v.photo_url AS photoUrl,
                   v.status, v.odometer_km AS odometerKm, c.name AS category,
                   b.id AS branchId, b.name AS branch, b.city
            FROM vehicles v
            JOIN categories c ON c.id = v.category_id
            JOIN branches b ON b.id = v.branch_id
            WHERE v.status <> 'UNDER_MAINTENANCE'
            """);
        List<Object> args = new ArrayList<>();
        addFilter(sql, args, filters.get("city"), " AND LOWER(b.city) = LOWER(?)");
        addFilter(sql, args, filters.get("branchId"), " AND b.id = ?");
        addFilter(sql, args, filters.get("category"), " AND c.name = ?");
        addFilter(sql, args, filters.get("transmission"), " AND v.transmission = ?");
        addFilter(sql, args, filters.get("maxPrice"), " AND v.daily_rate <= ?");
        String start = filters.get("startAt");
        String end = filters.get("endAt");
        if (start != null && end != null) {
            sql.append("""
                 AND NOT EXISTS (
                    SELECT 1 FROM bookings r
                    WHERE r.vehicle_id = v.id
                      AND r.status IN ('BOOKED', 'ACTIVE')
                      AND r.starts_at < ? AND r.ends_at > ?
                 )
                """);
            args.add(LocalDateTime.parse(end));
            args.add(LocalDateTime.parse(start));
        } else {
            sql.append(" AND v.status = 'AVAILABLE'");
        }
        sql.append(" ORDER BY v.daily_rate, b.city, v.make");
        return db.queryForList(sql.toString(), args.toArray());
    }

    public List<Map<String, Object>> fleetVehicles() {
        return db.queryForList("""
            SELECT v.id, v.make, v.model, v.registration_no AS registrationNo,
                   v.daily_rate AS dailyRate, v.transmission, v.photo_url AS photoUrl,
                   v.status, v.odometer_km AS odometerKm, c.name AS category,
                   b.id AS branchId, b.name AS branch, b.city
            FROM vehicles v JOIN categories c ON c.id=v.category_id
            JOIN branches b ON b.id=v.branch_id ORDER BY b.city, v.make, v.model
            """);
    }

    public Map<String, Object> addBranch(Map<String, Object> form) {
        db.update("INSERT INTO branches(name, city, address, transfer_fee) VALUES (?, ?, ?, ?)",
            requiredText(form, "name"), requiredText(form, "city"),
            requiredText(form, "address"), money(form, "transferFee", BigDecimal.ZERO));
        return one("SELECT * FROM branches ORDER BY id DESC LIMIT 1");
    }

    public Map<String, Object> updateBranch(long id, Map<String, Object> form) {
        BigDecimal transferFee = money(form, "transferFee", null);
        if (transferFee == null || transferFee.signum() < 0) {
            throw badRequest("Branch transfer fee cannot be negative.");
        }
        db.update("""
            UPDATE branches SET name=?, city=?, address=?, transfer_fee=? WHERE id=?
            """, requiredText(form, "name"), requiredText(form, "city"),
            requiredText(form, "address"), transferFee, id);
        return one("SELECT id, name, city, address, transfer_fee AS transferFee FROM branches WHERE id=?", id);
    }

    public void removeBranch(long id) {
        if (exists("""
            SELECT COUNT(*) FROM vehicles WHERE branch_id=?
            """, id) || exists("SELECT COUNT(*) FROM users WHERE branch_id=?", id)
            || exists("SELECT COUNT(*) FROM bookings WHERE pickup_branch_id=? OR return_branch_id=?", id, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Move vehicles and staff, and retain branches referenced by booking history.");
        }
        db.update("DELETE FROM branches WHERE id=?", id);
    }

    public Map<String, Object> addCategory(Map<String, Object> form) {
        db.update("INSERT INTO categories(name, description) VALUES (?, ?)",
            requiredText(form, "name"), text(form, "description"));
        return one("SELECT * FROM categories ORDER BY id DESC LIMIT 1");
    }

    public Map<String, Object> updateCategory(long id, Map<String, Object> form) {
        db.update("UPDATE categories SET name=?, description=? WHERE id=?",
            requiredText(form, "name"), text(form, "description"), id);
        return one("SELECT id, name, description FROM categories WHERE id=?", id);
    }

    public void removeCategory(long id) {
        if (exists("SELECT COUNT(*) FROM vehicles WHERE category_id=?", id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Move vehicles to another category before removing this one.");
        }
        db.update("DELETE FROM categories WHERE id=?", id);
    }

    public Map<String, Object> saveVehicle(Long id, Map<String, Object> form) {
        long categoryId = number(form, "categoryId");
        long branchId = number(form, "branchId");
        BigDecimal rate = money(form, "dailyRate", null);
        if (rate == null || rate.signum() <= 0) {
            throw badRequest("Daily rate must be greater than zero.");
        }
        if (id == null) {
            db.update("""
                INSERT INTO vehicles(make, model, registration_no, category_id, branch_id,
                    daily_rate, transmission, photo_url, odometer_km)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, requiredText(form, "make"), requiredText(form, "model"),
                requiredText(form, "registrationNo"), categoryId, branchId, rate,
                requiredText(form, "transmission"), text(form, "photoUrl"), integer(form, "odometerKm", 0));
            return one("SELECT id, make, model, registration_no AS registrationNo FROM vehicles ORDER BY id DESC LIMIT 1");
        }
        db.update("""
            UPDATE vehicles SET make=?, model=?, registration_no=?, category_id=?, branch_id=?,
                daily_rate=?, transmission=?, photo_url=?, odometer_km=? WHERE id=?
            """, requiredText(form, "make"), requiredText(form, "model"),
            requiredText(form, "registrationNo"), categoryId, branchId, rate,
            requiredText(form, "transmission"), text(form, "photoUrl"),
            integer(form, "odometerKm", 0), id);
        return vehicle(id);
    }

    public void removeVehicle(long id) {
        if (db.queryForObject("SELECT COUNT(*) FROM bookings WHERE vehicle_id = ? AND status IN ('BOOKED', 'ACTIVE')", Integer.class, id) > 0) {
            throw badRequest("A vehicle with an active or upcoming booking cannot be removed.");
        }
        db.update("DELETE FROM vehicles WHERE id = ?", id);
    }

    public Map<String, Object> vehicle(long id) {
        return one("""
            SELECT v.id, v.make, v.model, v.registration_no AS registrationNo,
                   v.daily_rate AS dailyRate, v.transmission, v.photo_url AS photoUrl,
                   v.status, v.odometer_km AS odometerKm, v.category_id AS categoryId,
                   c.name AS category, v.branch_id AS branchId, b.name AS branch, b.city
            FROM vehicles v JOIN categories c ON c.id=v.category_id
            JOIN branches b ON b.id=v.branch_id WHERE v.id=?
            """, id);
    }

    @Transactional
    public Map<String, Object> createBooking(long customerId, Map<String, Object> form) {
        Map<String, Object> customer = one("SELECT * FROM users WHERE id=?", customerId);
        if (Boolean.TRUE.equals(customer.get("BLACKLISTED"))) {
            throw badRequest("This account is currently unable to make bookings.");
        }
        LocalDateTime startsAt = LocalDateTime.parse(requiredText(form, "startsAt"));
        LocalDateTime endsAt = LocalDateTime.parse(requiredText(form, "endsAt"));
        if (!startsAt.isAfter(LocalDateTime.now()) || !endsAt.isAfter(startsAt)) {
            throw badRequest("Choose a future pickup time and a later return time.");
        }
        boolean withDriver = Boolean.TRUE.equals(form.get("withDriver"));
        if (!withDriver) {
            selfDrivePolicy.validate(asDate(customer.get("BIRTH_DATE")),
                asDate(customer.get("LICENSE_EXPIRY")), String.valueOf(customer.get("VERIFICATION_STATUS")));
        }
        long vehicleId = number(form, "vehicleId");
        long pickupBranchId = number(form, "pickupBranchId");
        long returnBranchId = number(form, "returnBranchId");
        db.queryForObject("SELECT id FROM vehicles WHERE id=? FOR UPDATE", Long.class, vehicleId);
        if (!exists("SELECT COUNT(*) FROM branches WHERE id=?", pickupBranchId)
            || !exists("SELECT COUNT(*) FROM branches WHERE id=?", returnBranchId)) {
            throw badRequest("Select valid pickup and return branches.");
        }
        List<Map<String, Object>> matches = db.queryForList("""
            SELECT v.daily_rate, v.status FROM vehicles v
            WHERE v.id=? AND v.branch_id=? AND v.status <> 'UNDER_MAINTENANCE'
              AND NOT EXISTS (
                SELECT 1 FROM bookings r WHERE r.vehicle_id=v.id
                  AND r.status IN ('BOOKED','ACTIVE')
                  AND r.starts_at < ? AND r.ends_at > ?
              )
            """, vehicleId, pickupBranchId, endsAt, startsAt);
        if (matches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That car is not available for the selected dates and branch.");
        }
        BigDecimal dailyRate = (BigDecimal) matches.get(0).get("DAILY_RATE");
        long days = Math.max(1, (long) Math.ceil(Duration.between(startsAt, endsAt).toMinutes() / 1440.0));
        BigDecimal deposit = dailyRate.multiply(BigDecimal.valueOf(days)).multiply(new BigDecimal("0.30"));
        Long assignedDriverId = withDriver ? availableDriver(startsAt, endsAt) : null;
        if (withDriver && assignedDriverId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No driver is available for those dates.");
        }
        KeyHolder bookingKey = new GeneratedKeyHolder();
        db.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO bookings(customer_id, vehicle_id, driver_id, pickup_branch_id, return_branch_id,
                    starts_at, ends_at, status, with_driver, deposit)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'BOOKED', ?, ?)
                """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, customerId);
            statement.setLong(2, vehicleId);
            if (assignedDriverId == null) statement.setNull(3, java.sql.Types.BIGINT);
            else statement.setLong(3, assignedDriverId);
            statement.setLong(4, pickupBranchId);
            statement.setLong(5, returnBranchId);
            statement.setObject(6, startsAt);
            statement.setObject(7, endsAt);
            statement.setBoolean(8, withDriver);
            statement.setBigDecimal(9, deposit);
            return statement;
        }, bookingKey);
        long bookingId = bookingKey.getKey().longValue();
        db.update("UPDATE vehicles SET status='BOOKED' WHERE id=? AND status <> 'UNDER_MAINTENANCE'", vehicleId);
        addNotification(customerId, "Booking #" + bookingId + " is confirmed. Your simulated deposit is PKR " + deposit.setScale(0, RoundingMode.HALF_UP) + ".");
        return booking(bookingId);
    }

    public Map<String, Object> booking(long bookingId) {
        List<Map<String, Object>> rows = bookingsForQuery(bookingId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The requested booking was not found.");
        }
        return rows.get(0);
    }

    public List<Map<String, Object>> bookings(long userId, String role) {
        String scope = switch (role) {
            case "CUSTOMER" -> " WHERE r.customer_id = ?";
            case "DRIVER" -> " WHERE r.driver_id = ?";
            default -> "";
        };
        String sql = """
            SELECT r.id, r.customer_id AS customerId, u.name AS customer, r.vehicle_id AS vehicleId,
                   CONCAT(v.make, ' ', v.model) AS vehicle, r.driver_id AS driverId,
                   d.name AS driver, p.city AS pickupCity, q.city AS returnCity,
                   r.starts_at AS startsAt, r.ends_at AS endsAt, r.status, r.with_driver AS withDriver,
                   r.trip_status AS tripStatus,
                   r.deposit, r.invoice_total AS invoiceTotal, r.refund, r.pickup_fuel AS pickupFuel,
                   r.pickup_odometer AS pickupOdometer, r.pickup_notes AS pickupNotes, r.return_fuel AS returnFuel,
                   r.return_odometer AS returnOdometer, r.return_notes AS returnNotes
            FROM bookings r JOIN users u ON u.id=r.customer_id
            JOIN vehicles v ON v.id=r.vehicle_id
            LEFT JOIN users d ON d.id=r.driver_id
            JOIN branches p ON p.id=r.pickup_branch_id
            JOIN branches q ON q.id=r.return_branch_id
            """ + scope + " ORDER BY r.starts_at DESC";
        return role.equals("CUSTOMER") || role.equals("DRIVER")
            ? db.queryForList(sql, userId) : db.queryForList(sql);
    }

    @Transactional
    public void cancelBooking(long bookingId, long customerId) {
        int changed = db.update("""
            UPDATE bookings SET status='CANCELLED'
            WHERE id=? AND customer_id=? AND status='BOOKED' AND starts_at > CURRENT_TIMESTAMP
            """, bookingId, customerId);
        if (changed == 0) {
            throw badRequest("Only your upcoming bookings can be cancelled.");
        }
        db.update("""
            UPDATE vehicles SET status='AVAILABLE'
            WHERE id=(SELECT vehicle_id FROM bookings WHERE id=?)
              AND status='BOOKED'
              AND NOT EXISTS (
                SELECT 1 FROM bookings WHERE vehicle_id=(SELECT vehicle_id FROM bookings WHERE id=?)
                AND status IN ('BOOKED','ACTIVE')
              )
            """, bookingId, bookingId);
        addNotification(customerId, "Booking #" + bookingId + " has been cancelled.");
    }

    public void saveLicenseExpiry(long userId, LocalDate expiry) {
        db.update("UPDATE users SET license_expiry=? WHERE id=?", expiry, userId);
    }

    public void addDocument(long userId, String type, String path) {
        db.update("INSERT INTO verification_documents(user_id, document_type, file_path) VALUES (?, ?, ?)", userId, type, path);
        db.update("UPDATE users SET verification_status='PENDING' WHERE id=?", userId);
        addNotification(userId, "Your " + type + " has been submitted for review.");
    }

    public List<Map<String, Object>> pendingDocuments() {
        return db.queryForList("""
            SELECT d.id, d.user_id AS userId, u.name, u.email, d.document_type AS documentType,
                   d.status, d.review_note AS reviewNote, d.uploaded_at AS uploadedAt
            FROM verification_documents d JOIN users u ON u.id=d.user_id
            ORDER BY d.uploaded_at
            """);
    }

    @Transactional
    public void reviewDocument(long documentId, String status, String note) {
        if (!List.of("APPROVED", "REJECTED").contains(status)) {
            throw badRequest("Choose Approved or Rejected.");
        }
        if ("REJECTED".equals(status) && (note == null || note.isBlank())) {
            throw badRequest("Add a short reason when rejecting a document.");
        }
        Map<String, Object> doc = one("SELECT user_id AS userId FROM verification_documents WHERE id=?", documentId);
        db.update("UPDATE verification_documents SET status=?, review_note=? WHERE id=?", status, note, documentId);
        long userId = ((Number) doc.get("USERID")).longValue();
        int requiredApproved = db.queryForObject("""
            SELECT COUNT(*) FROM (
                SELECT document_type, status,
                    ROW_NUMBER() OVER (PARTITION BY document_type ORDER BY uploaded_at DESC, id DESC) AS document_order
                FROM verification_documents WHERE user_id=? AND document_type IN ('CNIC', 'LICENSE')
            ) latest
            WHERE document_order=1 AND status='APPROVED'
            """, Integer.class, userId);
        int rejectedLatest = db.queryForObject("""
            SELECT COUNT(*) FROM (
                SELECT document_type, status,
                    ROW_NUMBER() OVER (PARTITION BY document_type ORDER BY uploaded_at DESC, id DESC) AS document_order
                FROM verification_documents WHERE user_id=? AND document_type IN ('CNIC', 'LICENSE')
            ) latest
            WHERE document_order=1 AND status='REJECTED'
            """, Integer.class, userId);
        String userStatus = requiredApproved == 2 ? "APPROVED" : rejectedLatest > 0 ? "REJECTED" : "PENDING";
        db.update("UPDATE users SET verification_status=? WHERE id=?", userStatus, userId);
        addNotification(userId, "A staff member reviewed your " + (status.equals("APPROVED") ? "document." : "document. Please check the review note."));
    }

    public void blacklist(long userId, boolean value) {
        int changed = db.update("UPDATE users SET blacklisted=? WHERE id=? AND role='CUSTOMER'", value, userId);
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer account was not found.");
        }
    }

    public Map<String, Object> updateUser(long id, Map<String, Object> form, long actingUserId) {
        if (id == actingUserId && form.containsKey("role")) {
            throw badRequest("You cannot change your own account role.");
        }
        String role = requiredText(form, "role").toUpperCase();
        if (!List.of("CUSTOMER", "BRANCH_STAFF", "DRIVER", "FLEET_MANAGER", "ADMIN").contains(role)) {
            throw badRequest("Choose a valid user role.");
        }
        Long branchId = form.get("branchId") == null || String.valueOf(form.get("branchId")).isBlank()
            ? null : number(form, "branchId");
        if (branchId != null && !exists("SELECT COUNT(*) FROM branches WHERE id=?", branchId)) {
            throw badRequest("Choose an existing branch.");
        }
        if ("CUSTOMER".equals(role) && branchId != null) {
            throw badRequest("Customer accounts do not belong to a staff branch.");
        }
        db.update("UPDATE users SET name=?, phone=?, role=?, branch_id=? WHERE id=?",
            requiredText(form, "name"), text(form, "phone"), role, branchId, id);
        return publicUser(id);
    }

    public void removeUser(long id, long actingUserId) {
        if (id == actingUserId) {
            throw badRequest("You cannot remove your signed-in account.");
        }
        if (exists("""
            SELECT COUNT(*) FROM bookings WHERE customer_id=? OR driver_id=?
            """, id, id)
            || exists("SELECT COUNT(*) FROM verification_documents WHERE user_id=?", id)
            || exists("SELECT COUNT(*) FROM feedback WHERE customer_id=?", id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This account has rental history or documents and must be retained for records.");
        }
        db.update("DELETE FROM notifications WHERE user_id=?", id);
        db.update("DELETE FROM users WHERE id=?", id);
    }

    public List<Map<String, Object>> users() {
        return db.queryForList("""
            SELECT id, name, email, role, phone, birth_date AS birthDate,
                   verification_status AS verificationStatus, blacklisted, branch_id AS branchId
            FROM users ORDER BY name
            """);
    }

    public List<Map<String, Object>> customersForStaff() {
        return db.queryForList("""
            SELECT id, name, email, verification_status AS verificationStatus, blacklisted
            FROM users WHERE role='CUSTOMER' ORDER BY name
            """);
    }

    public List<Map<String, Object>> drivers() {
        return db.queryForList("SELECT id, name, phone FROM users WHERE role='DRIVER' ORDER BY name");
    }

    public void pickup(long bookingId, int fuelPercent, int odometer, String notes, boolean agreementAccepted) {
        if (fuelPercent < 0 || fuelPercent > 100 || odometer < 0 || !agreementAccepted) {
            throw badRequest("Record valid pickup readings and accept the rental agreement.");
        }
        Map<String, Object> row = one("SELECT customer_id AS customerId, vehicle_id AS vehicleId, status FROM bookings WHERE id=?", bookingId);
        if (!"BOOKED".equals(row.get("STATUS"))) {
            throw badRequest("This booking is not ready for pickup.");
        }
        db.update("""
            UPDATE bookings SET pickup_fuel=?, pickup_odometer=?, pickup_notes=?, agreement_accepted=TRUE, status='ACTIVE'
            WHERE id=?
            """, fuelPercent, odometer, notes, bookingId);
        db.update("UPDATE vehicles SET status='RENTED', odometer_km=? WHERE id=?", odometer, row.get("VEHICLEID"));
        addNotification(((Number) row.get("CUSTOMERID")).longValue(), "Pickup completed for booking #" + bookingId + ".");
    }

    @Transactional
    public Map<String, Object> returnVehicle(long bookingId, int fuelPercent, int odometer,
                                             String notes, BigDecimal damage) {
        if (fuelPercent < 0 || fuelPercent > 100 || odometer < 0 || damage.signum() < 0) {
            throw badRequest("Return inspection values must be zero or greater.");
        }
        Map<String, Object> booking = one("""
            SELECT r.*, v.daily_rate AS daily_rate FROM bookings r
            JOIN vehicles v ON v.id=r.vehicle_id WHERE r.id=?
            """, bookingId);
        if (!"ACTIVE".equals(booking.get("STATUS"))) {
            throw badRequest("Only an active rental can be returned.");
        }
        if (odometer < ((Number) booking.get("PICKUP_ODOMETER")).intValue()) {
            throw badRequest("Return odometer cannot be lower than the pickup reading.");
        }
        LocalDateTime scheduledEnd = asDateTime(booking.get("ENDS_AT"));
        LocalDateTime actualEnd = LocalDateTime.now();
        LocalDateTime actualStart = asDateTime(booking.get("STARTS_AT"));
        long pickupBranch = ((Number) booking.get("PICKUP_BRANCH_ID")).longValue();
        long returnBranch = ((Number) booking.get("RETURN_BRANCH_ID")).longValue();
        BigDecimal transfer = pickupBranch == returnBranch ? BigDecimal.ZERO
            : db.queryForObject("SELECT transfer_fee FROM branches WHERE id=?", BigDecimal.class, returnBranch);
        InvoiceBreakdown invoice = billing.calculate(new BillingFacts(
            (BigDecimal) booking.get("DAILY_RATE"),
            actualStart,
            scheduledEnd,
            actualEnd,
            ((Number) booking.get("PICKUP_FUEL")).intValue(),
            fuelPercent,
            ((Number) booking.get("PICKUP_ODOMETER")).intValue(),
            odometer,
            Boolean.TRUE.equals(booking.get("WITH_DRIVER")),
            transfer,
            damage,
            (BigDecimal) booking.get("DEPOSIT")
        ));
        BigDecimal total = invoice.total();
        BigDecimal refund = invoice.refund();
        db.update("""
            UPDATE bookings SET return_fuel=?, return_odometer=?, return_notes=?, damage_charge=?, status='RETURNED',
                invoice_total=?, refund=? WHERE id=?
            """, fuelPercent, odometer, notes, damage, total, refund, bookingId);
        db.update("""
            INSERT INTO invoices(booking_id, rent, driver_charge, late_fine, fuel_charge, mileage_charge,
                transfer_fee, damage_charge, total, deposit, refund, balance_due)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, bookingId, invoice.rent(), invoice.driverCharge(), invoice.lateFine(), invoice.fuelCharge(),
            invoice.mileageCharge(), invoice.transferFee(), invoice.damageCharge(), total, invoice.deposit(),
            refund, invoice.balanceDue());
        int nextBookings = db.queryForObject("""
            SELECT COUNT(*) FROM bookings WHERE vehicle_id=? AND status='BOOKED'
            """, Integer.class, booking.get("VEHICLE_ID"));
        int pendingMaintenance = db.queryForObject("""
            SELECT COUNT(*) FROM maintenance_records WHERE vehicle_id=? AND status='SCHEDULED'
            """, Integer.class, booking.get("VEHICLE_ID"));
        String nextVehicleStatus = pendingMaintenance > 0 ? "UNDER_MAINTENANCE"
            : nextBookings > 0 ? "BOOKED" : "AVAILABLE";
        db.update("UPDATE vehicles SET status=?, odometer_km=? WHERE id=?",
            nextVehicleStatus, odometer, booking.get("VEHICLE_ID"));
        long customerId = ((Number) booking.get("CUSTOMER_ID")).longValue();
        addNotification(customerId, "Rental #" + bookingId + " returned. Invoice: PKR "
            + total.setScale(0, RoundingMode.HALF_UP) + "; simulated refund: PKR "
            + refund.setScale(0, RoundingMode.HALF_UP) + ".");
        return invoice.asResponse(bookingId);
    }

    public Map<String, Object> invoice(long bookingId, long requesterId, String role) {
        if ("CUSTOMER".equals(role) && !exists("SELECT COUNT(*) FROM bookings WHERE id=? AND customer_id=?", bookingId, requesterId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice was not found.");
        }
        return one("""
            SELECT i.id, i.booking_id AS bookingId, i.rent, i.driver_charge AS driverCharge,
                   i.late_fine AS lateFine, i.fuel_charge AS fuelCharge,
                   i.mileage_charge AS mileageCharge, i.transfer_fee AS transferFee,
                   i.damage_charge AS damageCharge, i.total, i.deposit, i.refund,
                   i.balance_due AS balanceDue,
                   i.created_at AS createdAt
            FROM invoices i WHERE i.booking_id=?
            """, bookingId);
    }

    @Transactional
    public void assignDriver(long bookingId, long driverId) {
        Map<String, Object> booking = one("SELECT starts_at AS startsAt, ends_at AS endsAt, status FROM bookings WHERE id=?", bookingId);
        if (!"BOOKED".equals(booking.get("STATUS"))) {
            throw badRequest("A driver can only be assigned to an upcoming booking.");
        }
        one("SELECT id FROM users WHERE id=? AND role='DRIVER' FOR UPDATE", driverId);
        LocalDateTime start = asDateTime(booking.get("STARTSAT"));
        LocalDateTime end = asDateTime(booking.get("ENDSAT"));
        if (driverIsBusy(driverId, start, end)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That driver already has a trip during these dates.");
        }
        db.update("UPDATE bookings SET driver_id=?, with_driver=TRUE WHERE id=?", driverId, bookingId);
    }

    public void updateTripStatus(long bookingId, long driverId, String status) {
        if (!List.of("ON_THE_WAY", "ARRIVED", "COMPLETED").contains(status)) {
            throw badRequest("Choose a valid trip status.");
        }
        int changed = db.update("UPDATE bookings SET trip_status=? WHERE id=? AND driver_id=? AND status IN ('BOOKED','ACTIVE')", status, bookingId, driverId);
        if (changed == 0) {
            throw badRequest("This trip is not assigned to you or can no longer be updated.");
        }
        long customerId = db.queryForObject("SELECT customer_id FROM bookings WHERE id=?", Long.class, bookingId);
        addNotification(customerId, "Your driver updated trip #" + bookingId + " to " + status.replace('_', ' ').toLowerCase() + ".");
    }

    @Transactional
    public void addMaintenance(Map<String, Object> form) {
        long vehicleId = number(form, "vehicleId");
        LocalDate scheduledDate = dateOrNull(form.get("scheduledDate"));
        Integer scheduledOdometer = integerOrNull(form.get("scheduledOdometer"));
        if (scheduledDate == null && scheduledOdometer == null) {
            throw badRequest("Choose a service date, odometer threshold or both.");
        }
        if (scheduledOdometer != null && scheduledOdometer < 0) {
            throw badRequest("Service odometer must be zero or greater.");
        }
        one("SELECT id FROM vehicles WHERE id=? FOR UPDATE", vehicleId);
        if (exists("SELECT COUNT(*) FROM bookings WHERE vehicle_id=? AND status IN ('BOOKED','ACTIVE')", vehicleId)) {
            throw badRequest("Reschedule or complete existing rentals before taking this vehicle out of service.");
        }
        db.update("""
            INSERT INTO maintenance_records(vehicle_id, details, scheduled_date, scheduled_odometer)
            VALUES (?, ?, ?, ?)
            """, vehicleId, requiredText(form, "details"), scheduledDate, scheduledOdometer);
        db.update("UPDATE vehicles SET status='UNDER_MAINTENANCE' WHERE id=?", vehicleId);
    }

    public List<Map<String, Object>> maintenance() {
        return db.queryForList("""
            SELECT m.id, m.vehicle_id AS vehicleId, v.make, v.model, v.registration_no AS registrationNo,
                   m.details, m.scheduled_date AS scheduledDate, m.scheduled_odometer AS scheduledOdometer,
                   m.status, m.created_at AS createdAt
            FROM maintenance_records m JOIN vehicles v ON v.id=m.vehicle_id ORDER BY m.created_at DESC
            """);
    }

    @Transactional
    public void completeMaintenance(long id) {
        long vehicleId = db.queryForObject("SELECT vehicle_id FROM maintenance_records WHERE id=?", Long.class, id);
        db.update("UPDATE maintenance_records SET status='COMPLETED' WHERE id=?", id);
        int otherScheduled = db.queryForObject("""
            SELECT COUNT(*) FROM maintenance_records WHERE vehicle_id=? AND status='SCHEDULED'
            """, Integer.class, vehicleId);
        int futureBookings = db.queryForObject("""
            SELECT COUNT(*) FROM bookings WHERE vehicle_id=? AND status='BOOKED'
            """, Integer.class, vehicleId);
        String status = otherScheduled > 0 ? "UNDER_MAINTENANCE"
            : futureBookings > 0 ? "BOOKED" : "AVAILABLE";
        db.update("UPDATE vehicles SET status=? WHERE id=?", status, vehicleId);
    }

    public void addFeedback(long userId, long bookingId, int rating, String message) {
        if (rating < 1 || rating > 5) {
            throw badRequest("Rating must be between 1 and 5.");
        }
        if (!exists("SELECT COUNT(*) FROM bookings WHERE id=? AND customer_id=? AND status='RETURNED'", bookingId, userId)) {
            throw badRequest("Feedback is available after a completed rental.");
        }
        db.update("INSERT INTO feedback(booking_id, customer_id, rating, message) VALUES (?, ?, ?, ?)",
            bookingId, userId, rating, message);
    }

    public List<Map<String, Object>> feedback() {
        return db.queryForList("""
            SELECT f.id, f.booking_id AS bookingId, u.name AS customer, f.rating, f.message,
                   f.complaint_status AS complaintStatus, f.created_at AS createdAt
            FROM feedback f JOIN users u ON u.id=f.customer_id ORDER BY f.created_at DESC
            """);
    }

    public void resolveFeedback(long id) {
        db.update("UPDATE feedback SET complaint_status='RESOLVED' WHERE id=?", id);
    }

    public List<Map<String, Object>> notifications(long userId) {
        return db.queryForList("""
            SELECT id, message, created_at AS createdAt, is_read AS isRead
            FROM notifications WHERE user_id=? ORDER BY created_at DESC
            """, userId);
    }

    public void markNotificationRead(long id, long userId) {
        db.update("UPDATE notifications SET is_read=TRUE WHERE id=? AND user_id=?", id, userId);
    }

    public void markAllNotificationsRead(long userId) {
        db.update("UPDATE notifications SET is_read=TRUE WHERE user_id=?", userId);
    }

    public Map<String, Object> dashboard(long userId, String role) {
        if ("CUSTOMER".equals(role)) {
            return Map.of(
                "totalBookings", count("SELECT COUNT(*) FROM bookings WHERE customer_id=?", userId),
                "activeRentals", count("SELECT COUNT(*) FROM bookings WHERE customer_id=? AND status='ACTIVE'", userId),
                "pendingDocuments", count("SELECT COUNT(*) FROM verification_documents WHERE user_id=? AND status='PENDING'", userId)
            );
        }
        if ("DRIVER".equals(role)) {
            return Map.of(
                "assignedTrips", db.queryForObject("SELECT COUNT(*) FROM bookings WHERE driver_id=? AND status IN ('BOOKED','ACTIVE')", Long.class, userId),
                "completedTrips", db.queryForObject("SELECT COUNT(*) FROM bookings WHERE driver_id=? AND trip_status='COMPLETED'", Long.class, userId)
            );
        }
        if ("BRANCH_STAFF".equals(role)) {
            return Map.of(
                "pickupsToday", count("SELECT COUNT(*) FROM bookings WHERE status='BOOKED' AND CAST(starts_at AS DATE)=CURRENT_DATE"),
                "returnsDue", count("SELECT COUNT(*) FROM bookings WHERE status='ACTIVE' AND ends_at <= ?", LocalDateTime.now().plusDays(1)),
                "pendingDocuments", count("SELECT COUNT(*) FROM verification_documents WHERE status='PENDING'"),
                "openComplaints", count("SELECT COUNT(*) FROM feedback WHERE complaint_status='OPEN'")
            );
        }
        return Map.of(
            "revenueByCity", db.queryForList("""
                SELECT b.name AS branch, b.city, COALESCE(SUM(r.invoice_total),0) AS revenue
                FROM bookings r JOIN branches b ON b.id=r.return_branch_id
                WHERE r.status='RETURNED' GROUP BY b.id, b.name, b.city ORDER BY revenue DESC
                """),
            "activeRentals", count("SELECT COUNT(*) FROM bookings WHERE status='ACTIVE'"),
            "lateRentals", count("SELECT COUNT(*) FROM bookings WHERE status='ACTIVE' AND ends_at < CURRENT_TIMESTAMP"),
            "mostRented", db.queryForList("""
                SELECT CONCAT(v.make, ' ', v.model) AS vehicle, COUNT(*) AS rentals
                FROM bookings r JOIN vehicles v ON v.id=r.vehicle_id
                GROUP BY v.id, v.make, v.model ORDER BY rentals DESC LIMIT 5
                """),
            "fleetUsage", db.queryForList("""
                SELECT status, COUNT(*) AS vehicles FROM vehicles GROUP BY status ORDER BY status
                """),
            "pendingMaintenance", count("SELECT COUNT(*) FROM maintenance_records WHERE status='SCHEDULED'")
        );
    }

    public void sendReminders() {
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> pickups = db.queryForList("""
            SELECT id, customer_id FROM bookings
            WHERE status='BOOKED' AND starts_at > ? AND starts_at <= ?
            """, now, now.plusHours(24));
        for (Map<String, Object> booking : pickups) {
            notifyOnce(((Number) booking.get("CUSTOMER_ID")).longValue(),
                "Pickup reminder for booking #" + booking.get("ID") + " is coming up.");
        }

        List<Map<String, Object>> returns = db.queryForList("""
            SELECT id, customer_id FROM bookings
            WHERE status='ACTIVE' AND ends_at > ? AND ends_at <= ?
            """, now, now.plusHours(4));
        for (Map<String, Object> booking : returns) {
            notifyOnce(((Number) booking.get("CUSTOMER_ID")).longValue(),
                "Return reminder for booking #" + booking.get("ID") + " is due within four hours.");
        }

        List<Map<String, Object>> late = db.queryForList("""
            SELECT id, customer_id FROM bookings
            WHERE status='ACTIVE' AND ends_at < ?
            """, now);
        for (Map<String, Object> booking : late) {
            notifyOnce(((Number) booking.get("CUSTOMER_ID")).longValue(),
                "Booking #" + booking.get("ID") + " is overdue. Please contact your branch.");
        }

        List<Map<String, Object>> dueServices = db.queryForList("""
            SELECT m.id, v.make, v.model, v.registration_no
            FROM maintenance_records m JOIN vehicles v ON v.id=m.vehicle_id
            WHERE m.status='SCHEDULED'
              AND (m.scheduled_date <= ? OR (m.scheduled_odometer IS NOT NULL AND v.odometer_km >= m.scheduled_odometer))
            """, LocalDate.now().plusDays(14));
        List<Long> managers = db.query("""
            SELECT id FROM users WHERE role IN ('ADMIN','FLEET_MANAGER')
            """, (rs, rowNum) -> rs.getLong(1));
        for (Map<String, Object> service : dueServices) {
            String message = "Service due for " + service.get("MAKE") + " " + service.get("MODEL")
                + " (" + service.get("REGISTRATION_NO") + ").";
            for (Long managerId : managers) {
                notifyOnce(managerId, message);
            }
        }
    }

    private void notifyOnce(long userId, String message) {
        if (!exists("SELECT COUNT(*) FROM notifications WHERE user_id=? AND message=?", userId, message)) {
            addNotification(userId, message);
        }
    }

    public String reportCsv() {
        List<Map<String, Object>> rows = db.queryForList("""
            SELECT r.id, u.name AS customer, v.make, v.model, b.city,
                   r.starts_at, r.ends_at, r.status, r.invoice_total
            FROM bookings r JOIN users u ON u.id=r.customer_id
            JOIN vehicles v ON v.id=r.vehicle_id
            JOIN branches b ON b.id=r.return_branch_id ORDER BY r.id
            """);
        StringBuilder csv = new StringBuilder("Booking,Customer,Vehicle,Return City,Pickup,Return,Status,Invoice PKR\\n");
        for (Map<String, Object> row : rows) {
            csv.append(csv(row.get("ID"))).append(',').append(csv(row.get("CUSTOMER"))).append(',')
                .append(csv(row.get("MAKE") + " " + row.get("MODEL"))).append(',')
                .append(csv(row.get("CITY"))).append(',').append(csv(row.get("STARTS_AT"))).append(',')
                .append(csv(row.get("ENDS_AT"))).append(',').append(csv(row.get("STATUS"))).append(',')
                .append(csv(row.get("INVOICE_TOTAL"))).append('\n');
        }
        return csv.toString();
    }

    public List<Map<String, Object>> staffUsers() {
        return users();
    }

    private Long availableDriver(LocalDateTime start, LocalDateTime end) {
        List<Long> ids = db.query("""
            SELECT u.id FROM users u WHERE u.role='DRIVER'
            AND NOT EXISTS (
                SELECT 1 FROM bookings b WHERE b.driver_id=u.id AND b.status IN ('BOOKED','ACTIVE')
                AND b.starts_at < ? AND b.ends_at > ?
            ) ORDER BY u.id LIMIT 1 FOR UPDATE
            """, (rs, rowNum) -> rs.getLong(1), end, start);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private boolean driverIsBusy(long driverId, LocalDateTime start, LocalDateTime end) {
        return db.queryForObject("""
            SELECT COUNT(*) FROM bookings WHERE driver_id=? AND status IN ('BOOKED','ACTIVE')
            AND starts_at < ? AND ends_at > ?
            """, Integer.class, driverId, end, start) > 0;
    }

    private void addNotification(long userId, String message) {
        db.update("INSERT INTO notifications(user_id, message) VALUES (?, ?)", userId, message);
    }

    private boolean exists(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args) > 0;
    }

    private long count(String sql) {
        return db.queryForObject(sql, Long.class);
    }

    private long count(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    private Map<String, Object> one(String sql, Object... args) {
        List<Map<String, Object>> rows = db.queryForList(sql, args);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The requested record was not found.");
        }
        return rows.get(0);
    }

    private static String requiredText(Map<String, ?> form, String key) {
        String value = text(form, key);
        if (value == null || value.isBlank()) {
            throw badRequest("The " + key + " field is required.");
        }
        return value.trim();
    }

    private static String text(Map<String, ?> form, String key) {
        Object value = form.get(key);
        return value == null ? null : String.valueOf(value).trim();
    }

    private static long number(Map<String, ?> form, String key) {
        try {
            return Long.parseLong(requiredText(form, key));
        } catch (NumberFormatException ex) {
            throw badRequest("The " + key + " field must be a number.");
        }
    }

    private static int integer(Map<String, ?> form, String key, int fallback) {
        Object value = form.get(key);
        return value == null || value.toString().isBlank() ? fallback : Integer.parseInt(value.toString());
    }

    private static Integer integerOrNull(Object value) {
        return value == null || value.toString().isBlank() ? null : Integer.valueOf(value.toString());
    }

    private static BigDecimal money(Map<String, ?> form, String key, BigDecimal fallback) {
        Object value = form.get(key);
        return value == null || value.toString().isBlank() ? fallback : new BigDecimal(value.toString());
    }

    private static LocalDate dateOrNull(Object value) {
        return value == null || value.toString().isBlank() ? null : LocalDate.parse(value.toString());
    }

    private static LocalDate asDate(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        return LocalDate.parse(value.toString().substring(0, 10));
    }

    private static LocalDateTime asDateTime(Object value) {
        if (value instanceof LocalDateTime dateTime) return dateTime;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toLocalDateTime();
        return LocalDateTime.parse(value.toString().replace(' ', 'T'));
    }

    private static void addFilter(StringBuilder sql, List<Object> args, String value, String clause) {
        if (value != null && !value.isBlank()) {
            sql.append(clause);
            args.add(value);
        }
    }

    private static String csv(Object value) {
        if (value == null) return "";
        return "\"" + value.toString().replace("\"", "\"\"") + "\"";
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
