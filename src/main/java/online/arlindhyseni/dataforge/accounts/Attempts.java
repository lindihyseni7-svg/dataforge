package online.arlindhyseni.dataforge.accounts;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Counts sign-ins and downloads for each minute, so nobody can try thousands of passwords. */
@Component
public class Attempts {
    private final Clock clock;
    private final int most;
    private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private volatile long minute;

    Attempts(Clock clock, @Value("${dataforge.sign-ins-per-minute:10}") int most) {
        this.clock = clock;
        this.most = most;
    }

    void count(String address) { count(address, most); }

    /** Also for downloads, so nobody can use this server to knock on many doors. */
    public void countDownload(java.util.UUID user) { count("d" + user, most * 3); }

    private void count(String address, int most) {
        var now = clock.instant().getEpochSecond() / 60;
        if (now != minute) { minute = now; counts.clear(); }
        if (counts.computeIfAbsent(address, key -> new AtomicInteger()).incrementAndGet() > most) throw new Problem(HttpStatus.TOO_MANY_REQUESTS, "That was too often. Wait a minute.");
    }
}
