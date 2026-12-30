package online.arlindhyseni.dataforge;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class DataForge {
    public static void main(String[] args) {
        DatabaseAddress.settings(System.getenv("DATABASE_URL")).forEach(System::setProperty);
        SpringApplication.run(DataForge.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
