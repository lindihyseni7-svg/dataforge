package online.arlindhyseni.dataforge.accounts;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import online.arlindhyseni.dataforge.data.Demo;
import online.arlindhyseni.dataforge.web.Problem;
import online.arlindhyseni.dataforge.web.Security;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account")
class AccountController {
    record NewAccount(@NotBlank @Size(max = 80) String name, @NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(min = 8, max = 72) String password) {}
    record SignIn(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {}
    record Me(Accounts.User user) {}

    private final Accounts accounts;
    private final Attempts attempts;
    private final Demo demo;
    private final SecurityContextRepository contexts;

    AccountController(Accounts accounts, Attempts attempts, Demo demo, SecurityContextRepository contexts) {
        this.accounts = accounts;
        this.attempts = attempts;
        this.demo = demo;
        this.contexts = contexts;
    }

    /** No user means that nobody is signed in, which is not a mistake. */
    @GetMapping("/me")
    Me me(Authentication authentication, HttpServletRequest request) {
        var user = authentication == null ? null : accounts.get(Security.user(authentication));
        if (user == null && authentication != null) end(request);
        return new Me(user);
    }

    @PostMapping("/register")
    Me register(@Valid @RequestBody NewAccount body, HttpServletRequest request, HttpServletResponse response) {
        attempts.count(request.getRemoteAddr());
        return start(accounts.register(body.name(), body.email(), body.password()), request, response);
    }

    @PostMapping("/login")
    Me login(@Valid @RequestBody SignIn body, HttpServletRequest request, HttpServletResponse response) {
        attempts.count(request.getRemoteAddr());
        return start(accounts.signIn(body.email(), body.password()), request, response);
    }

    @PostMapping("/demo")
    Me demo(HttpServletRequest request, HttpServletResponse response) {
        attempts.count(request.getRemoteAddr());
        var id = accounts.createDemo();
        demo.fill(id);
        return start(id, request, response);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) { end(request); }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(Authentication authentication, HttpServletRequest request) {
        accounts.delete(Security.user(authentication));
        end(request);
    }

    private Me start(UUID id, HttpServletRequest request, HttpServletResponse response) {
        // A new session number, so one that somebody planted before is worth nothing.
        end(request);
        request.getSession(true);
        var context = new SecurityContextImpl(new UsernamePasswordAuthenticationToken(id.toString(), null, List.of()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return new Me(accounts.get(id));
    }

    private static void end(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
    }
}
