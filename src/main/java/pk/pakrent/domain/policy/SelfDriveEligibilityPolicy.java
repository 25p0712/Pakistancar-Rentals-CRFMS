package pk.pakrent.domain.policy;

import java.time.LocalDate;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class SelfDriveEligibilityPolicy {
    public void validate(LocalDate birthDate, LocalDate licenseExpiry, String verificationStatus) {
        if (birthDate == null || birthDate.plusYears(21).isAfter(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Self-drive rentals are available to customers aged 21 and over.");
        }
        if (!"APPROVED".equals(verificationStatus)
            || licenseExpiry == null
            || licenseExpiry.isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Self-drive requires approved documents and a valid driving licence.");
        }
    }
}
