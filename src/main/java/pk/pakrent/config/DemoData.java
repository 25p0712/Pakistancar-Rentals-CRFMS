package pk.pakrent.config;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DemoData implements CommandLineRunner {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    public DemoData(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public void run(String... args) {
        if (db.queryForObject("SELECT COUNT(*) FROM users", Integer.class) > 0) {
            return;
        }

        addBranch("Karachi Clifton", "Karachi", "Main Khayaban-e-Iqbal, Clifton", 5000);
        addBranch("Lahore Gulberg", "Lahore", "MM Alam Road, Gulberg III", 4500);
        addBranch("Islamabad Blue Area", "Islamabad", "Jinnah Avenue, Blue Area", 4000);
        addBranch("Peshawar Cantt", "Peshawar", "Mall Road, Peshawar Cantt", 3500);

        addCategory("Economy", "Easy city driving and good fuel economy");
        addCategory("Sedan", "Comfortable for business and family trips");
        addCategory("SUV", "Extra room for longer journeys");
        addCategory("Premium", "Premium comfort for special occasions");

        long karachi = branch("Karachi");
        long lahore = branch("Lahore");
        long islamabad = branch("Islamabad");
        long economy = category("Economy");
        long sedan = category("Sedan");
        long suv = category("SUV");
        long premium = category("Premium");

        addUser("Ayesha Khan", "admin@pakrent.pk", "ADMIN", "03001234567", null);
        addUser("Bilal Ahmed", "staff@pakrent.pk", "BRANCH_STAFF", "03011234567", karachi);
        addUser("Sana Malik", "fleet@pakrent.pk", "FLEET_MANAGER", "03021234567", lahore);
        addUser("Usman Shah", "driver@pakrent.pk", "DRIVER", "03031234567", karachi);
        addUser("Hira Noor", "customer@pakrent.pk", "CUSTOMER", "03041234567", null);
        db.update("""
            UPDATE users SET birth_date=?, license_expiry=?, verification_status='APPROVED'
            WHERE email='customer@pakrent.pk'
            """, LocalDate.of(1999, 5, 14), LocalDate.now().plusYears(2));

        addVehicle("Suzuki", "Alto VXL", "KHI-21-8041", economy, karachi, 7200, "AUTOMATIC", 28500);
        addVehicle("Toyota", "Corolla Altis", "LHR-22-1742", sedan, lahore, 13500, "AUTOMATIC", 41200);
        addVehicle("Honda", "Civic Oriel", "ISB-23-9056", premium, islamabad, 18500, "AUTOMATIC", 19800);
        addVehicle("Kia", "Sportage AWD", "LHR-24-3368", suv, lahore, 24000, "AUTOMATIC", 12300);
        addVehicle("Toyota", "Fortuner V", "ISB-23-6229", suv, islamabad, 38500, "AUTOMATIC", 31700);

        Long serviceCar = db.queryForObject("SELECT id FROM vehicles WHERE registration_no='KHI-21-8041'", Long.class);
        db.update("""
            INSERT INTO maintenance_records(vehicle_id, details, scheduled_date, scheduled_odometer)
            VALUES (?, 'Routine oil and filter service', ?, 30000)
            """, serviceCar, LocalDate.now().plusDays(12));
        db.update("UPDATE vehicles SET status='UNDER_MAINTENANCE' WHERE id=?", serviceCar);
    }

    private void addBranch(String name, String city, String address, int transferFee) {
        db.update("INSERT INTO branches(name, city, address, transfer_fee) VALUES (?, ?, ?, ?)",
            name, city, address, BigDecimal.valueOf(transferFee));
    }

    private void addCategory(String name, String description) {
        db.update("INSERT INTO categories(name, description) VALUES (?, ?)", name, description);
    }

    private long branch(String city) {
        return db.queryForObject("SELECT id FROM branches WHERE city=?", Long.class, city);
    }

    private long category(String name) {
        return db.queryForObject("SELECT id FROM categories WHERE name=?", Long.class, name);
    }

    private void addUser(String name, String email, String role, String phone, Long branchId) {
        db.update("""
            INSERT INTO users(name, email, password_hash, role, phone, branch_id)
            VALUES (?, ?, ?, ?, ?, ?)
            """, name, email, passwords.encode("Pakistan123!"), role, phone, branchId);
    }

    private void addVehicle(String make, String model, String registration, long categoryId,
                           long branchId, int dailyRate, String transmission, int odometer) {
        db.update("""
            INSERT INTO vehicles(make, model, registration_no, category_id, branch_id,
                daily_rate, transmission, odometer_km, photo_url)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, make, model, registration, categoryId, branchId, BigDecimal.valueOf(dailyRate),
            transmission, odometer, "");
    }
}
