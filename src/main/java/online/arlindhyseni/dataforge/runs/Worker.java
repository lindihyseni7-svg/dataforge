package online.arlindhyseni.dataforge.runs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Looks every second if there is something to do. */
@Component
@ConditionalOnBooleanProperty("dataforge.worker")
class Worker {
    private final Runs runs;

    Worker(Runs runs) { this.runs = runs; }

    @Scheduled(fixedDelay = 1_000)
    void work() {
        while (runs.doNext()) { /* Until the queue is empty. */ }
    }

    @Scheduled(fixedDelay = 30_000)
    void plan() {
        runs.endLost();
        runs.startScheduled();
    }
}
