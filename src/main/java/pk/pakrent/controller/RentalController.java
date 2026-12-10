package pk.pakrent.controller;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpSession;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import pk.pakrent.service.RentalService;

@RestController
@RequestMapping("/api")
public class RentalController {
    private static final Set<String> STAFF_ROLES = Set.of("ADMIN", "BRANCH_STAFF", "FLEET_MANAGER");
    private static final Set<String> FLEET_ROLES = Set.of("ADMIN", "FLEET_MANAGER");
    private static final Path DOCUMENT_FOLDER = Path.of("private-documents").toAbsolutePath().normalize();
    private static final Path VEHICLE_PHOTO_FOLDER = Path.of("vehicle-photos").toAbsolutePath().normalize();

    private final RentalService rentals;

    public RentalController(RentalService rentals) {
        this.rentals = rentals;
    }

    @PostMapping("/auth/register")
    public Map<String, Object> register(@RequestBody Map<String, Object> form, HttpSession session) {
        Map<String, Object> user = rentals.register(form);
        startSession(session, user);
        return user;
    }

    @PostMapping("/auth/login")
    public Map<String, Object> login(@RequestBody Map<String, String> form, HttpSession session) {
        Map<String, Object> user = rentals.authenticate(form.getOrDefault("email", ""), form.getOrDefault("password", ""));
        startSession(session, user);
        return user;
    }

    @PostMapping("/auth/logout")
    public Map<String, String> logout(HttpSession session) {
        session.invalidate();
        return Map.of("message", "You have been signed out.");
    }

    @GetMapping("/auth/me")
    public ResponseEntity<Map<String, Object>> me(HttpSession session) {
        Object id = session.getAttribute("userId");
        if (!(id instanceof Long userId)) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(rentals.publicUser(userId));
    }

    @GetMapping("/branches")
    public Object branches() {
        return rentals.branches();
    }

    @GetMapping("/categories")
    public Object categories() {
        return rentals.categories();
    }

    @GetMapping("/vehicles")
    public Object vehicles(@RequestParam Map<String, String> filters) {
        return rentals.vehicles(filters);
    }

    @GetMapping("/vehicles/photos/{fileName}")
    public ResponseEntity<FileSystemResource> vehiclePhoto(@PathVariable String fileName) {
        if (!fileName.matches("vehicle-[a-f0-9-]+\\.(jpg|jpeg|png|webp)")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle photo was not found.");
        }
        Path path = VEHICLE_PHOTO_FOLDER.resolve(fileName).normalize();
        if (!path.startsWith(VEHICLE_PHOTO_FOLDER) || !Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle photo was not found.");
        }
        MediaType type = fileName.endsWith(".png") ? MediaType.IMAGE_PNG
            : fileName.endsWith(".webp") ? MediaType.parseMediaType("image/webp") : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(type).body(new FileSystemResource(path));
    }

    @PostMapping("/bookings")
    public Object createBooking(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("CUSTOMER"));
        return rentals.createBooking(userId(session), form);
    }

    @GetMapping("/bookings")
    public Object bookings(HttpSession session) {
        String role = role(session);
        requireRole(session, Set.of("CUSTOMER", "DRIVER", "BRANCH_STAFF", "FLEET_MANAGER", "ADMIN"));
        return rentals.bookings(userId(session), role);
    }

    @PostMapping("/bookings/{id}/cancel")
    public Map<String, String> cancelBooking(@PathVariable long id, HttpSession session) {
        requireRole(session, Set.of("CUSTOMER"));
        rentals.cancelBooking(id, userId(session));
        return Map.of("message", "Booking cancelled.");
    }

    @GetMapping("/bookings/{id}/invoice")
    public Object invoice(@PathVariable long id, HttpSession session) {
        String role = role(session);
        requireRole(session, Set.of("CUSTOMER", "BRANCH_STAFF", "FLEET_MANAGER", "ADMIN"));
        return rentals.invoice(id, userId(session), role);
    }

    @PostMapping("/verification")
    public Map<String, String> uploadDocument(@RequestParam String type,
                                              @RequestParam(required = false) String licenseExpiry,
                                              @RequestParam MultipartFile file,
                                              HttpSession session) throws IOException {
        requireRole(session, Set.of("CUSTOMER"));
        String docType = type.toUpperCase();
        if (!Set.of("CNIC", "LICENSE").contains(docType)) {
            throw badRequest("Document type must be CNIC or LICENSE.");
        }
        java.time.LocalDate parsedExpiry = null;
        if ("LICENSE".equals(docType)) {
            if (licenseExpiry == null || licenseExpiry.isBlank()) {
                throw badRequest("Enter the expiry date printed on the driving licence.");
            }
            parsedExpiry = java.time.LocalDate.parse(licenseExpiry);
        }
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String extension = originalName.contains(".")
            ? originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase() : "";
        if (file.isEmpty() || file.getSize() > 5_000_000 || !Set.of("pdf", "png", "jpg", "jpeg", "webp").contains(extension)) {
            throw badRequest("Upload a PDF or image smaller than 5 MB.");
        }
        Files.createDirectories(DOCUMENT_FOLDER);
        Path destination = DOCUMENT_FOLDER.resolve(UUID.randomUUID() + "." + extension).normalize();
        if (!destination.startsWith(DOCUMENT_FOLDER)) {
            throw badRequest("Invalid document name.");
        }
        file.transferTo(destination);
        rentals.addDocument(userId(session), docType, destination.toString());
        if ("LICENSE".equals(docType)) {
            rentals.saveLicenseExpiry(userId(session), parsedExpiry);
        }
        return Map.of("message", "Document uploaded for staff review.");
    }

    @GetMapping("/verification")
    public Object pendingDocuments(HttpSession session) {
        requireRole(session, Set.of("ADMIN", "BRANCH_STAFF"));
        return rentals.pendingDocuments();
    }

    @GetMapping("/verification/{id}/file")
    public ResponseEntity<FileSystemResource> documentFile(@PathVariable long id, HttpSession session) {
        requireRole(session, Set.of("ADMIN", "BRANCH_STAFF"));
        Path path = Path.of(rentals.documentPath(id)).toAbsolutePath().normalize();
        if (!path.startsWith(DOCUMENT_FOLDER) || !Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document file is unavailable.");
        }
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + path.getFileName() + "\"")
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(new FileSystemResource(path));
    }

    @PostMapping("/bookings/{id}/inspection-photos")
    public Map<String, String> uploadInspectionPhotos(@PathVariable long id,
                                                       @RequestParam String stage,
                                                       @RequestParam("files") List<MultipartFile> files,
                                                       HttpSession session) throws IOException {
        requireRole(session, STAFF_ROLES);
        String inspectionStage = stage.toUpperCase();
        if (files.isEmpty() || files.size() > 5) {
            throw badRequest("Choose between one and five inspection photos.");
        }
        Files.createDirectories(DOCUMENT_FOLDER);
        List<String> paths = new ArrayList<>();
        for (MultipartFile file : files) {
            String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
            String extension = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "";
            if (file.isEmpty() || file.getSize() > 5_000_000 || !Set.of("png", "jpg", "jpeg", "webp").contains(extension)) {
                throw badRequest("Inspection photos must be JPG, PNG or WEBP files smaller than 5 MB.");
            }
            Path destination = DOCUMENT_FOLDER.resolve("inspection-" + UUID.randomUUID() + "." + extension).normalize();
            if (!destination.startsWith(DOCUMENT_FOLDER)) {
                throw badRequest("Invalid photo name.");
            }
            file.transferTo(destination);
            paths.add(destination.toString());
        }
        rentals.recordInspectionPhotos(id, inspectionStage, paths);
        return Map.of("message", "Inspection photos saved.");
    }

    @GetMapping("/bookings/{id}/inspection-photos")
    public Object inspectionPhotos(@PathVariable long id, HttpSession session) {
        String role = role(session);
        requireRole(session, Set.of("CUSTOMER", "ADMIN", "BRANCH_STAFF", "FLEET_MANAGER"));
        return rentals.inspectionPhotos(id, userId(session), role);
    }

    @GetMapping("/inspection-photos/{id}/file")
    public ResponseEntity<FileSystemResource> inspectionPhotoFile(@PathVariable long id, HttpSession session) {
        String role = role(session);
        requireRole(session, Set.of("CUSTOMER", "ADMIN", "BRANCH_STAFF", "FLEET_MANAGER"));
        Path path = Path.of(rentals.inspectionPhotoPath(id, userId(session), role)).toAbsolutePath().normalize();
        if (!path.startsWith(DOCUMENT_FOLDER) || !Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Inspection photo is unavailable.");
        }
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + path.getFileName() + "\"")
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(new FileSystemResource(path));
    }

    @PutMapping("/verification/{id}")
    public Map<String, String> reviewDocument(@PathVariable long id,
                                              @RequestBody Map<String, String> form,
                                              HttpSession session) {
        requireRole(session, Set.of("ADMIN", "BRANCH_STAFF"));
        rentals.reviewDocument(id, form.getOrDefault("status", "").toUpperCase(), form.getOrDefault("note", ""));
        return Map.of("message", "Document review saved.");
    }

    @PostMapping("/admin/branches")
    public Object addBranch(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.addBranch(form);
    }

    @PutMapping("/admin/branches/{id}")
    public Object updateBranch(@PathVariable long id, @RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.updateBranch(id, form);
    }

    @DeleteMapping("/admin/branches/{id}")
    public Map<String, String> removeBranch(@PathVariable long id, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        rentals.removeBranch(id);
        return Map.of("message", "Branch removed.");
    }

    @PostMapping("/admin/categories")
    public Object addCategory(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.addCategory(form);
    }

    @PutMapping("/admin/categories/{id}")
    public Object updateCategory(@PathVariable long id, @RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.updateCategory(id, form);
    }

    @DeleteMapping("/admin/categories/{id}")
    public Map<String, String> removeCategory(@PathVariable long id, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        rentals.removeCategory(id);
        return Map.of("message", "Category removed.");
    }

    @PostMapping("/admin/users")
    public Object addStaffUser(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.createStaffUser(form);
    }

    @GetMapping("/admin/users")
    public Object users(HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.staffUsers();
    }

    @GetMapping("/staff/customers")
    public Object customersForStaff(HttpSession session) {
        requireRole(session, Set.of("ADMIN", "BRANCH_STAFF"));
        return rentals.customersForStaff();
    }

    @PutMapping("/admin/users/{id}")
    public Object updateUser(@PathVariable long id, @RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        return rentals.updateUser(id, form, userId(session));
    }

    @DeleteMapping("/admin/users/{id}")
    public Map<String, String> removeUser(@PathVariable long id, HttpSession session) {
        requireRole(session, Set.of("ADMIN"));
        rentals.removeUser(id, userId(session));
        return Map.of("message", "Account removed.");
    }

    @PutMapping("/admin/users/{id}/blacklist")
    public Map<String, String> blacklist(@PathVariable long id,
                                         @RequestBody Map<String, Boolean> form,
                                         HttpSession session) {
        requireRole(session, Set.of("ADMIN", "BRANCH_STAFF"));
        rentals.blacklist(id, Boolean.TRUE.equals(form.get("blacklisted")));
        return Map.of("message", "Customer account updated.");
    }

    @PostMapping("/fleet/vehicles")
    public Object addVehicle(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, FLEET_ROLES);
        return rentals.saveVehicle(null, form);
    }

    @PutMapping("/fleet/vehicles/{id}")
    public Object updateVehicle(@PathVariable long id, @RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, FLEET_ROLES);
        return rentals.saveVehicle(id, form);
    }

    @DeleteMapping("/fleet/vehicles/{id}")
    public Map<String, String> removeVehicle(@PathVariable long id, HttpSession session) {
        requireRole(session, FLEET_ROLES);
        rentals.removeVehicle(id);
        return Map.of("message", "Vehicle removed.");
    }

    @GetMapping("/drivers")
    public Object drivers(HttpSession session) {
        requireRole(session, STAFF_ROLES);
        return rentals.drivers();
    }

    @GetMapping("/fleet/vehicles")
    public Object fleetVehicles(HttpSession session) {
        requireRole(session, FLEET_ROLES);
        return rentals.fleetVehicles();
    }

    @PostMapping("/fleet/vehicles/photos")
    public Map<String, String> uploadVehiclePhoto(@RequestParam MultipartFile file, HttpSession session) throws IOException {
        requireRole(session, FLEET_ROLES);
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String extension = originalName.contains(".")
            ? originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase() : "";
        if (file.isEmpty() || file.getSize() > 5_000_000
            || !Set.of("png", "jpg", "jpeg", "webp").contains(extension)) {
            throw badRequest("Choose a JPG, PNG or WEBP photo smaller than 5 MB.");
        }
        Files.createDirectories(VEHICLE_PHOTO_FOLDER);
        String fileName = "vehicle-" + UUID.randomUUID() + "." + extension;
        Path destination = VEHICLE_PHOTO_FOLDER.resolve(fileName).normalize();
        if (!destination.startsWith(VEHICLE_PHOTO_FOLDER)) {
            throw badRequest("Invalid photo name.");
        }
        file.transferTo(destination);
        return Map.of("photoUrl", "/api/vehicles/photos/" + fileName);
    }

    @PutMapping("/bookings/{id}/driver")
    public Map<String, String> assignDriver(@PathVariable long id,
                                            @RequestBody Map<String, Object> form,
                                            HttpSession session) {
        requireRole(session, STAFF_ROLES);
        rentals.assignDriver(id, Long.parseLong(String.valueOf(form.get("driverId"))));
        return Map.of("message", "Driver assigned.");
    }

    @PutMapping("/bookings/{id}/pickup")
    public Map<String, String> pickup(@PathVariable long id,
                                      @RequestBody Map<String, Object> form,
                                      HttpSession session) {
        requireRole(session, STAFF_ROLES);
        rentals.pickup(id, Integer.parseInt(String.valueOf(form.get("fuelPercent"))),
            Integer.parseInt(String.valueOf(form.get("odometer"))),
            String.valueOf(form.getOrDefault("notes", "")),
            Boolean.TRUE.equals(form.get("agreementAccepted")));
        return Map.of("message", "Pickup inspection recorded.");
    }

    @PutMapping("/bookings/{id}/return")
    public Object returnVehicle(@PathVariable long id,
                                @RequestBody Map<String, Object> form,
                                HttpSession session) {
        requireRole(session, STAFF_ROLES);
        return rentals.returnVehicle(id, Integer.parseInt(String.valueOf(form.get("fuelPercent"))),
            Integer.parseInt(String.valueOf(form.get("odometer"))),
            String.valueOf(form.getOrDefault("notes", "")),
            new java.math.BigDecimal(String.valueOf(form.getOrDefault("damageCharge", "0"))));
    }

    @PutMapping("/driver/trips/{id}/status")
    public Map<String, String> updateTrip(@PathVariable long id,
                                          @RequestBody Map<String, String> form,
                                          HttpSession session) {
        requireRole(session, Set.of("DRIVER"));
        rentals.updateTripStatus(id, userId(session), form.getOrDefault("status", "").toUpperCase());
        return Map.of("message", "Trip status updated.");
    }

    @PostMapping("/maintenance")
    public Map<String, String> addMaintenance(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, FLEET_ROLES);
        rentals.addMaintenance(form);
        return Map.of("message", "Maintenance has been scheduled.");
    }

    @GetMapping("/maintenance")
    public Object maintenance(HttpSession session) {
        requireRole(session, STAFF_ROLES);
        return rentals.maintenance();
    }

    @PutMapping("/maintenance/{id}/complete")
    public Map<String, String> completeMaintenance(@PathVariable long id, HttpSession session) {
        requireRole(session, STAFF_ROLES);
        rentals.completeMaintenance(id);
        return Map.of("message", "Maintenance marked complete.");
    }

    @PostMapping("/feedback")
    public Map<String, String> addFeedback(@RequestBody Map<String, Object> form, HttpSession session) {
        requireRole(session, Set.of("CUSTOMER"));
        rentals.addFeedback(userId(session), Long.parseLong(String.valueOf(form.get("bookingId"))),
            Integer.parseInt(String.valueOf(form.get("rating"))), String.valueOf(form.getOrDefault("message", "")));
        return Map.of("message", "Thanks for your feedback.");
    }

    @GetMapping("/feedback")
    public Object feedback(HttpSession session) {
        requireRole(session, STAFF_ROLES);
        return rentals.feedback();
    }

    @PutMapping("/feedback/{id}/resolve")
    public Map<String, String> resolveFeedback(@PathVariable long id, HttpSession session) {
        requireRole(session, STAFF_ROLES);
        rentals.resolveFeedback(id);
        return Map.of("message", "Complaint marked resolved.");
    }

    @GetMapping("/notifications")
    public Object notifications(HttpSession session) {
        return rentals.notifications(userId(session));
    }

    @PutMapping("/notifications/read-all")
    public Map<String, String> markAllNotificationsRead(HttpSession session) {
        rentals.markAllNotificationsRead(userId(session));
        return Map.of("message", "Notifications marked as read.");
    }

    @PutMapping("/notifications/{id}/read")
    public Map<String, String> markRead(@PathVariable long id, HttpSession session) {
        rentals.markNotificationRead(id, userId(session));
        return Map.of("message", "Notification marked as read.");
    }

    @GetMapping("/dashboard")
    public Object dashboard(HttpSession session) {
        return rentals.dashboard(userId(session), role(session));
    }

    @GetMapping(value = "/reports/bookings.csv", produces = "text/csv")
    public ResponseEntity<String> report(HttpSession session) {
        requireRole(session, FLEET_ROLES);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=pakistan-car-rentals-report.csv")
            .body(rentals.reportCsv());
    }

    private static void startSession(HttpSession session, Map<String, Object> user) {
        session.setAttribute("userId", ((Number) user.get("id")).longValue());
        session.setAttribute("role", String.valueOf(user.get("role")));
    }

    private static long userId(HttpSession session) {
        Object value = session.getAttribute("userId");
        if (!(value instanceof Long id)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in first.");
        }
        return id;
    }

    private static String role(HttpSession session) {
        userId(session);
        return String.valueOf(session.getAttribute("role"));
    }

    private static void requireRole(HttpSession session, Set<String> allowed) {
        if (!allowed.contains(role(session))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account does not have permission for this action.");
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
