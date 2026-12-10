# Pakistan Car Rentals

A Java and Spring Boot classroom prototype for car hire and fleet operations in Pakistan. It uses PKR pricing, Pakistani cities and branches, and role-based workflows for customers, branch staff, drivers, fleet managers and admins.

## Run locally

Requirements: Java 17+ and Maven 3.9+.

```sh
mvn spring-boot:run
```

Open [http://localhost:8080](http://localhost:8080). The default database is a persistent H2 file at `./data/pakistan_rentals`. It is initialized from `src/main/resources/schema.sql` and seeded on first run. For MySQL, create a database, provide `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`, then start with `mvn spring-boot:run -Dspring-boot.run.profiles=mysql`.

## Demo accounts

All demo accounts use the password `Pakistan123!`.

| Role | Email |
|---|---|
| Admin | `admin@pakrent.pk` |
| Branch Staff | `staff@pakrent.pk` |
| Fleet Manager | `fleet@pakrent.pk` |
| Driver | `driver@pakrent.pk` |
| Customer | `customer@pakrent.pk` |

These are demo-only credentials. Do not reuse them in a public or production deployment.

## What the prototype covers

- Session sign-in, customer registration, role checks and role-specific actions.
- Branch and category setup, account controls, fleet inventory, editable rates, vehicle photos and status.
- CNIC/licence uploads with staff review and self-drive age/licence checks.
- Date-overlap availability checks, pickup/drop-off branch selection, simulated deposits, cancellations and driver assignment.
- Pickup and return inspections, digital agreement acceptance, itemized charges and simulated refunds.
- Maintenance scheduling, feedback/complaints, notifications, dashboards and CSV reports.

The payment and notification workflows are local simulations. Uploaded identity documents stay outside the public web folder; fleet photos are served separately as public vehicle images. A production deployment would need real payment and messaging providers, hardened authentication/CSRF controls, backups, audit trails and privacy policies.

The demo billing rules are deliberately visible in `BillingService` and its charge classes: the deposit is 30% of estimated rent, included distance is 250 km per rental day, and the sample charges are PKR 4,500/day for a driver, PKR 600/hour late, PKR 25/km extra distance and PKR 180 per percentage point of fuel shortfall. Branch transfer fees are configured per return branch.

The billing module applies each invoice item through the `RentalCharge` interface, so a charge rule can be added without rewriting the invoice coordinator. Self-drive age and licence checks live in `SelfDriveEligibilityPolicy`; controllers handle HTTP access while services enforce rental rules and persistence.

Run the focused checks with `mvn test`.

## Configuration

The default H2 database is intended for a zero-setup demo. Configure `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` to point at a MySQL database. Never commit real database credentials or customer documents.
