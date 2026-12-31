package online.arlindhyseni.dataforge.web;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/** The web app decides itself what to show, so all its addresses get the same page. */
@Controller
class PageController {
    private final JdbcClient db;

    PageController(JdbcClient db) { this.db = db; }

    @GetMapping({"/login", "/register", "/desk", "/desk/**", "/p/*", "/settings", "/map", "/history", "/photos"})
    String page() { return "forward:/index.html"; }

    @GetMapping("/api/health")
    @ResponseBody
    Map<String, String> health() {
        db.sql("select 1").query(Integer.class).single();
        return Map.of("status", "ok");
    }
}
