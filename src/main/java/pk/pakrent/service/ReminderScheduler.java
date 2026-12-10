package pk.pakrent.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReminderScheduler {
    private final RentalService rentals;

    public ReminderScheduler(RentalService rentals) {
        this.rentals = rentals;
    }

    @Scheduled(fixedDelay = 60_000)
    public void sendDueReminders() {
        rentals.sendReminders();
    }
}
