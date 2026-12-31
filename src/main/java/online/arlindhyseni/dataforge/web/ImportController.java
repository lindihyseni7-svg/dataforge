package online.arlindhyseni.dataforge.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import online.arlindhyseni.dataforge.accounts.Attempts;
import online.arlindhyseni.dataforge.data.Datasets;
import online.arlindhyseni.dataforge.data.Fetcher;
import online.arlindhyseni.dataforge.data.History;
import online.arlindhyseni.dataforge.data.Origin;
import online.arlindhyseni.dataforge.data.OtherDatabase;
import online.arlindhyseni.dataforge.data.Samples;
import online.arlindhyseni.dataforge.data.Secrets;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** All the ways to bring data in. Each one ends in a new dataset with a suggested recipe, which has not run yet. */
@RestController
class ImportController {
    record Created(UUID id) {}
    record FromText(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 2_000_000) String text) {}
    record FromAddress(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 2000) String address) {}
    record FromApi(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 2000) String address, @Pattern(regexp = "[A-Za-z0-9-]{1,60}", message = "can only have letters, numbers and -") String header, @Size(max = 4000) String secret, @Pattern(regexp = "[A-Za-z0-9_.-]{1,40}", message = "can only have letters and numbers") String pageBy) {}
    record Login(@NotBlank @Size(max = 253) String host, @Min(1) @Max(65535) int port, @NotBlank @Size(max = 63) String database, @NotBlank @Size(max = 63) String username, @Size(max = 500) String password) {
        OtherDatabase.Login login() { return new OtherDatabase.Login(host.strip(), port, database.strip(), username.strip(), password); }
    }
    record FromDatabase(@NotBlank @Size(max = 80) String name, @NotNull @Valid Login login, @NotBlank @Size(max = 200) String table) {}
    record FromTwo(@NotBlank @Size(max = 80) String name, @NotNull UUID left, @NotNull UUID right, @NotBlank @Size(max = 120) String leftKey, @NotBlank @Size(max = 120) String rightKey, boolean keepAll) {}
    record FromSample(@NotBlank String key) {}
    record About(List<Samples.Sample> samples, boolean keepsSecrets) {}

    private final Datasets datasets;
    private final Fetcher fetcher;
    private final OtherDatabase databases;
    private final Secrets secrets;
    private final Samples samples;
    private final History history;
    private final Attempts attempts;

    ImportController(Datasets datasets, Fetcher fetcher, OtherDatabase databases, Secrets secrets, Samples samples, History history, Attempts attempts) {
        this.datasets = datasets;
        this.fetcher = fetcher;
        this.databases = databases;
        this.secrets = secrets;
        this.samples = samples;
        this.history = history;
        this.attempts = attempts;
    }

    private Created save(UUID user, String name, Origin origin, String secret, UUID left, UUID right, Fetcher.Fetched fetched) {
        var title = name.strip();
        if (title.isEmpty() || title.length() > 80) throw Problem.badInput("Give it a name with at most 80 letters.");
        var id = datasets.create(user, title, origin, secrets.lock(secret), left, right, fetched);
        history.add(user, id, title, History.Kind.CREATED, fetched.found().format());
        return new Created(id);
    }

    private Created live(UUID user, String name, Origin origin, String secret, UUID left, UUID right) {
        attempts.countDownload(user);
        return save(user, name, origin, secret, left, right, fetcher.fetch(user, origin, secret, left, right, null));
    }

    @GetMapping("/api/sources")
    About about() { return new About(samples.all(), secrets.canKeep()); }

    @PostMapping("/api/datasets/file")
    Created file(@RequestParam String name, @RequestParam MultipartFile file, Authentication who) throws IOException {
        return save(Security.user(who), name, Origin.of(Origin.Kind.FILE, file.getOriginalFilename()), null, null, null, Fetcher.Fetched.of(file.getBytes(), null));
    }

    @PostMapping("/api/datasets/text")
    Created text(@Valid @RequestBody FromText body, Authentication who) {
        return save(Security.user(who), body.name(), Origin.of(Origin.Kind.PASTE, null), null, null, null, Fetcher.Fetched.of(body.text().getBytes(StandardCharsets.UTF_8), null));
    }

    @PostMapping("/api/datasets/sample")
    Created sample(@Valid @RequestBody FromSample body, Authentication who) {
        var sample = samples.get(body.key());
        return save(Security.user(who), sample.name(), Origin.of(Origin.Kind.SAMPLE, sample.file()), null, null, null, Fetcher.Fetched.of(samples.content(sample), null));
    }

    @PostMapping("/api/datasets/address")
    Created address(@Valid @RequestBody FromAddress body, Authentication who) { return live(Security.user(who), body.name(), Origin.address(body.address().strip()), null, null, null); }

    @PostMapping("/api/datasets/api")
    Created api(@Valid @RequestBody FromApi body, Authentication who) {
        var secret = body.secret() == null || body.secret().isBlank() ? null : body.secret().strip();
        if (secret != null && body.header() == null) throw Problem.badInput("Write the name of the header for the key, such as Authorization.");
        if (secret != null && !secret.matches("[\\x20-\\x7e]+")) throw Problem.badInput("The key has letters that are not possible.");
        return live(Security.user(who), body.name(), Origin.api(body.address().strip(), secret == null ? null : body.header(), body.pageBy()), secret, null, null);
    }

    @PostMapping("/api/sources/database/tables")
    List<String> tables(@Valid @RequestBody Login body, Authentication who) {
        attempts.countDownload(Security.user(who));
        return databases.tables(body.login());
    }

    @PostMapping("/api/datasets/database")
    Created database(@Valid @RequestBody FromDatabase body, Authentication who) {
        var login = body.login().login();
        return live(Security.user(who), body.name(), Origin.database(login.host(), login.port(), login.database(), login.username(), body.table()), login.password(), null, null);
    }

    @PostMapping("/api/datasets/join")
    Created join(@Valid @RequestBody FromTwo body, Authentication who) {
        if (body.left().equals(body.right())) throw Problem.badInput("Choose two different datasets.");
        return live(Security.user(who), body.name(), Origin.join(body.leftKey(), body.rightKey(), body.keepAll()), null, body.left(), body.right());
    }
}
