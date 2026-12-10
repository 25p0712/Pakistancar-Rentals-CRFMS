package pk.pakrent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PakistanCarRentalsApplication {
    public static void main(String[] args) {
        SpringApplication.run(PakistanCarRentalsApplication.class, args);
    }
}
