package pk.pakrent.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import pk.pakrent.domain.billing.BillingFacts;
import pk.pakrent.domain.billing.ChargeContext;
import pk.pakrent.domain.billing.InvoiceBreakdown;
import pk.pakrent.domain.billing.RentalCharge;

@Service
public class BillingService {
    private static final int INCLUDED_KM_PER_DAY = 250;

    private final List<RentalCharge> charges;

    public BillingService(List<RentalCharge> charges) {
        this.charges = charges;
    }

    public InvoiceBreakdown calculate(BillingFacts facts) {
        long days = Math.max(1, (long) Math.ceil(
            Duration.between(facts.startsAt(), facts.scheduledEnd()).toMinutes() / 1440.0));
        long lateHours = facts.actualEnd().isAfter(facts.scheduledEnd())
            ? (long) Math.ceil(Duration.between(facts.scheduledEnd(), facts.actualEnd()).toMinutes() / 60.0)
            : 0;
        int fuelShortfall = Math.max(0, facts.pickupFuelPercent() - facts.returnFuelPercent());
        int kilometresDriven = Math.max(0, facts.returnOdometer() - facts.pickupOdometer());
        int includedKilometres = Math.toIntExact(days * INCLUDED_KM_PER_DAY);
        int extraKilometres = Math.max(0, kilometresDriven - includedKilometres);

        ChargeContext context = new ChargeContext(
            facts.dailyRate(), days, lateHours, fuelShortfall, extraKilometres,
            facts.withDriver(), facts.transferFee(), facts.damageCharge()
        );
        Map<String, BigDecimal> amounts = new HashMap<>();
        for (RentalCharge charge : charges) {
            amounts.put(charge.code(), charge.calculate(context));
        }

        BigDecimal rent = amount(amounts, "rent");
        BigDecimal driver = amount(amounts, "driverCharge");
        BigDecimal late = amount(amounts, "lateFine");
        BigDecimal fuel = amount(amounts, "fuelCharge");
        BigDecimal mileage = amount(amounts, "mileageCharge");
        BigDecimal transfer = amount(amounts, "transferFee");
        BigDecimal damage = amount(amounts, "damageCharge");
        BigDecimal total = rent.add(driver).add(late).add(fuel).add(mileage).add(transfer).add(damage);
        BigDecimal refund = facts.deposit().subtract(total).max(BigDecimal.ZERO);
        BigDecimal balanceDue = total.subtract(facts.deposit()).max(BigDecimal.ZERO);
        return new InvoiceBreakdown(rent, driver, late, fuel, mileage, transfer, damage,
            total, facts.deposit(), refund, balanceDue);
    }

    private static BigDecimal amount(Map<String, BigDecimal> amounts, String code) {
        BigDecimal amount = amounts.get(code);
        if (amount == null) {
            throw new IllegalStateException("No billing rule is registered for " + code + ".");
        }
        return amount;
    }
}
