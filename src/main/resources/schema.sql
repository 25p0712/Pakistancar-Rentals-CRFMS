CREATE TABLE IF NOT EXISTS branches (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    city VARCHAR(80) NOT NULL,
    address VARCHAR(255) NOT NULL,
    transfer_fee DECIMAL(12,2) NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS categories (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(80) NOT NULL UNIQUE,
    description VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(180) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL,
    phone VARCHAR(40),
    birth_date DATE,
    license_expiry DATE,
    verification_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    blacklisted BOOLEAN NOT NULL DEFAULT FALSE,
    branch_id BIGINT,
    CONSTRAINT fk_user_branch FOREIGN KEY (branch_id) REFERENCES branches(id)
);

CREATE TABLE IF NOT EXISTS vehicles (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    make VARCHAR(80) NOT NULL,
    model VARCHAR(80) NOT NULL,
    registration_no VARCHAR(40) NOT NULL UNIQUE,
    category_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    daily_rate DECIMAL(12,2) NOT NULL,
    transmission VARCHAR(20) NOT NULL,
    photo_url VARCHAR(500),
    status VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    odometer_km INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_vehicle_category FOREIGN KEY (category_id) REFERENCES categories(id),
    CONSTRAINT fk_vehicle_branch FOREIGN KEY (branch_id) REFERENCES branches(id)
);

CREATE TABLE IF NOT EXISTS bookings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    vehicle_id BIGINT NOT NULL,
    driver_id BIGINT,
    pickup_branch_id BIGINT NOT NULL,
    return_branch_id BIGINT NOT NULL,
    starts_at TIMESTAMP NOT NULL,
    ends_at TIMESTAMP NOT NULL,
    status VARCHAR(30) NOT NULL,
    trip_status VARCHAR(30) NOT NULL DEFAULT 'ASSIGNED',
    with_driver BOOLEAN NOT NULL DEFAULT FALSE,
    deposit DECIMAL(12,2) NOT NULL,
    pickup_fuel INT,
    pickup_odometer INT,
    pickup_notes VARCHAR(1000),
    return_fuel INT,
    return_odometer INT,
    return_notes VARCHAR(1000),
    damage_charge DECIMAL(12,2) NOT NULL DEFAULT 0,
    invoice_total DECIMAL(12,2),
    refund DECIMAL(12,2),
    agreement_accepted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_booking_customer FOREIGN KEY (customer_id) REFERENCES users(id),
    CONSTRAINT fk_booking_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles(id),
    CONSTRAINT fk_booking_driver FOREIGN KEY (driver_id) REFERENCES users(id),
    CONSTRAINT fk_booking_pickup FOREIGN KEY (pickup_branch_id) REFERENCES branches(id),
    CONSTRAINT fk_booking_return FOREIGN KEY (return_branch_id) REFERENCES branches(id)
);

CREATE TABLE IF NOT EXISTS inspection_photos (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    booking_id BIGINT NOT NULL,
    stage VARCHAR(20) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inspection_photo_booking FOREIGN KEY (booking_id) REFERENCES bookings(id)
);

CREATE TABLE IF NOT EXISTS verification_documents (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    document_type VARCHAR(30) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    review_note VARCHAR(500),
    uploaded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_document_user FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS maintenance_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    vehicle_id BIGINT NOT NULL,
    details VARCHAR(500) NOT NULL,
    scheduled_date DATE,
    scheduled_odometer INT,
    status VARCHAR(30) NOT NULL DEFAULT 'SCHEDULED',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_maintenance_vehicle FOREIGN KEY (vehicle_id) REFERENCES vehicles(id)
);

CREATE TABLE IF NOT EXISTS invoices (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    booking_id BIGINT NOT NULL UNIQUE,
    rent DECIMAL(12,2) NOT NULL,
    driver_charge DECIMAL(12,2) NOT NULL,
    late_fine DECIMAL(12,2) NOT NULL,
    fuel_charge DECIMAL(12,2) NOT NULL,
    mileage_charge DECIMAL(12,2) NOT NULL,
    transfer_fee DECIMAL(12,2) NOT NULL,
    damage_charge DECIMAL(12,2) NOT NULL,
    total DECIMAL(12,2) NOT NULL,
    deposit DECIMAL(12,2) NOT NULL,
    refund DECIMAL(12,2) NOT NULL,
    balance_due DECIMAL(12,2) NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_invoice_booking FOREIGN KEY (booking_id) REFERENCES bookings(id)
);
ALTER TABLE invoices ADD COLUMN IF NOT EXISTS balance_due DECIMAL(12,2) NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS feedback (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    booking_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    rating INT NOT NULL,
    message VARCHAR(1000),
    complaint_status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_feedback_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT fk_feedback_customer FOREIGN KEY (customer_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS notifications (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    message VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES users(id)
);
