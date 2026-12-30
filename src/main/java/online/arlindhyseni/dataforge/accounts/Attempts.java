package online.arlindhyseni.dataforge.accounts;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Counts sign-ins for each address and minute, so nobody can try thousands of passwords. */
@Component
class Attempts {
    private final Clock clock;
    private final int most;
    private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private volatile long minute;

    Attempts(Clock clock, @Value("${dataforge.sign-ins-per-minute:10}") int most) {
        this.clock = clock;
        this.most = most;
    }

    void count(String address) {
        var now = clock.instant().getEpochSecond() / 60;
        if (now != minute) { minute = now; counts.clear(); }
        if (counts.computeIfAbsent(address, key -> new AtomicInteger()).incrementAndGet() > most) throw new Problem(HttpStatus.TOO_MANY_REQUESTS, "That was too often. Wait a minute.");
    }
}
