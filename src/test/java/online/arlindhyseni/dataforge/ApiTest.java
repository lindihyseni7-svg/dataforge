package online.arlindhyseni.dataforge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import online.arlindhyseni.dataforge.accounts.Accounts;
import online.arlindhyseni.dataforge.accounts.Guests;
import online.arlindhyseni.dataforge.runs.Runs;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The whole way of the data through the real database. The test itself is the worker, so nothing happens by chance. */
@SpringBootTest(properties = {"spring.datasource.url=${TEST_DATABASE_URL:jdbc:postgresql://localhost:5432/dataforge_test}", "dataforge.worker=false", "dataforge.demo-url=", "dataforge.allow-private-addresses=true", "dataforge.secrets-key=only for tests", "dataforge.sign-ins-per-minute=1000"})
@AutoConfigureMockMvc
class ApiTest {
    private static final String ORDERS = "Order No;City;Total\n1; Prizren;10\n2;PRIZREN;20,50\n3;Peja;soon\n4;Peja;5\n4;Peja;5\n5;Prizren;7\n6;Prizren;1\n7;Prizren;1\n8;Prizren;1\n9;Prizren;1\n10;Prizren;1\n11;Prizren;1\n";

    @Autowired MockMvc web;
    @Autowired JsonMapper json;
    @Autowired JdbcClient db;
    @Autowired Runs runs;
    @Autowired Accounts accounts;
    @Autowired Guests guests;

    private record Answer(int status, String text, JsonNode json) {}

    private class Person {
        Cookie cookie;

        Person() {
            var answer = call("POST", "/api/account/register", "{\"name\":\"Arta\",\"email\":\"" + UUID.randomUUID() + "@example.com\",\"password\":\"long enough\"}");
            assertThat(answer.status()).isEqualTo(200);
        }

        Answer call(String method, String path, String body) {
            try {
                var call = request(HttpMethod.valueOf(method), java.net.URI.create(path));
                if (body != null) call.contentType(MediaType.APPLICATION_JSON).content(body);
                if (cookie != null) call.cookie(cookie);
                return answer(web.perform(call).andReturn().getResponse());
            } catch (Exception problem) { throw new IllegalStateException(problem); }
        }

        Answer get(String path) { return call("GET", path, null); }

        String upload(String text) throws Exception {
            var answer = answer(web.perform(multipart("/api/datasets/file").file(new MockMultipartFile("file", text.getBytes(StandardCharsets.UTF_8))).param("name", "Orders").cookie(cookie)).andReturn().getResponse());
            assertThat(answer.status()).as(answer.text()).isEqualTo(200);
            return "/api/datasets/" + answer.json().get("id").asString();
        }

        Answer replace(String dataset, String text, String names) throws Exception {
            var call = multipart(dataset + "/file").file(new MockMultipartFile("file", "next.csv", "text/csv", text.getBytes(StandardCharsets.UTF_8))).cookie(cookie);
            if (names != null) call.param("names", names);
            return answer(web.perform(call).andReturn().getResponse());
        }

        private Answer answer(org.springframework.mock.web.MockHttpServletResponse response) throws Exception {
            if (response.getCookie("SESSION") != null) cookie = response.getCookie("SESSION");
            var text = response.getContentAsString(StandardCharsets.UTF_8);
            return new Answer(response.getStatus(), text, text.startsWith("{") || text.startsWith("[") ? json.readTree(text) : null);
        }

        /** Saves the recipe as it is and does the run. */
        JsonNode run(String dataset) {
            assertThat(call("PUT", dataset + "/recipe", get(dataset).json().get("recipe").toString()).status()).isEqualTo(202);
            return finish(dataset);
        }

        JsonNode finish(String dataset) {
            while (runs.doNext()) { /* Other tests could have left something. */ }
            return get(dataset + "/runs").json().get(0);
        }
    }

    private long tables() { return db.sql("select count(*) from pg_tables where schemaname = 'warehouse'").query(Long.class).single(); }

    @Test
    void aFileBecomesATable() throws Exception {
        var arta = new Person();
        var dataset = arta.upload(ORDERS);
        var run = arta.run(dataset);
        assertThat(run.get("problem").isNull()).as(run.toString()).isTrue();
        assertThat(new int[] {run.get("read").asInt(), run.get("loaded").asInt(), run.get("removed").asInt(), run.get("rejected").asInt()}).containsExactly(12, 10, 1, 1);
        assertThat(run.at("/report/profile/1/different").asInt()).isEqualTo(2);

        var rejected = arta.get(dataset + "/runs/" + run.get("id").asString() + "/rejected").json();
        assertThat(rejected.at("/0/reason").asString()).isEqualTo("Total: \"soon\" is not a number");
        assertThat(rejected.at("/0/line").asInt()).isEqualTo(4);

        var rows = arta.get(dataset + "/rows?sort=c2&down=true&search=priz").json();
        assertThat(rows.get("total").asInt()).isEqualTo(9);
        assertThat(rows.at("/rows/0").toString()).isEqualTo("[2,\"Prizren\",20.5]");
        assertThat(arta.get(dataset + "/rows?filter=c1&value=Peja").json().get("total").asInt()).isEqualTo(1);
        assertThat(arta.get(dataset + "/rows?sort=line;drop").status()).isEqualTo(400);
        assertThat(arta.get(dataset + "/export?filter=c1&value=Peja").text()).isEqualTo("\ufeffOrder No,City,Total\r\n4,Peja,5\r\n");

        var chart = arta.get(dataset + "/chart?by=c1&measure=SUM&of=c2").json();
        assertThat(chart.at("/points/0/label").asString()).isEqualTo("Prizren");
        assertThat(chart.at("/points/0/value").asDouble()).isEqualTo(43.5);
        assertThat(arta.get(dataset + "/chart?by=c2&measure=COUNT").json().get("kind").asString()).isEqualTo("RANGES");
        assertThat(arta.get(dataset + "/chart?by=c1&measure=SUM&of=c1").status()).isEqualTo(400);
    }

    @Test
    void thePreviewSavesNothing() throws Exception {
        var arta = new Person();
        var dataset = arta.upload(ORDERS);
        var recipe = (ObjectNode) arta.get(dataset).json().get("recipe");
        recipe.withArray("/rules").addObject().put("kind", "RANGE").put("column", "Total").put("min", 6);
        var preview = arta.call("POST", dataset + "/preview", recipe.toString()).json();
        assertThat(preview.get("rejected").asInt()).isEqualTo(8);
        assertThat(preview.at("/rows/0/before/1").asString()).isEqualTo(" Prizren");
        assertThat(preview.at("/rows/0/after/1").asString()).isEqualTo("Prizren");
        assertThat(arta.get(dataset).json().at("/recipe/rules").size()).isEqualTo(1);
        assertThat(arta.get(dataset + "/runs").json().size()).isZero();
    }

    @Test
    void aStepCanAddACalculatedColumn() throws Exception {
        var arta = new Person();
        var dataset = arta.upload(ORDERS);
        var recipe = (ObjectNode) arta.get(dataset).json().get("recipe");
        recipe.withArray("/columns").addObject().put("name", "Letters").put("label", "Letters").put("type", "TEXT").put("keep", true).put("made", true);
        recipe.withArray("/steps").addObject().put("kind", "PART").put("column", "Letters").put("find", "City").put("value", "FIRST");
        var preview = arta.call("POST", dataset + "/preview", recipe.toString()).json();
        assertThat(preview.at("/rows/0/after/3").asString()).isEqualTo("Prizren");
        assertThat(arta.call("PUT", dataset + "/draft", recipe.toString()).status()).isLessThan(300);
        assertThat(arta.get(dataset).json().at("/recipe/columns/3/made").asBoolean()).isTrue();
    }

    @Test
    void aFailedRunKeepsTheLastGoodData() throws Exception {
        var arta = new Person();
        var content = new AtomicReference<>("id,name\n1,a\n2,b\n");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> { var bytes = content.get().getBytes(); exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close(); });
        server.start();
        try {
            var created = arta.call("POST", "/api/datasets/address", "{\"name\":\"List\",\"address\":\"http://127.0.0.1:" + server.getAddress().getPort() + "/list.csv\"}");
            var dataset = "/api/datasets/" + created.json().get("id").asString();
            assertThat(arta.run(dataset).get("loaded").asInt()).isEqualTo(2);
            var before = tables();

            content.set("id,title\n1,a\n");
            arta.call("POST", dataset + "/runs", null);
            var failed = arta.finish(dataset);
            assertThat(failed.get("status").asString()).isEqualTo("FAILED");
            assertThat(failed.get("problem").asString()).isEqualTo("The file has no column \"name\" any more.");
            assertThat(arta.get(dataset + "/rows").json().get("total").asInt()).isEqualTo(2);

            // A new column and another order are no problem.
            content.set("extra,name,id\nx,c,3\n");
            db.sql("update datasets set every_hours = 24, next_run_at = now() - interval '1 minute' where id = ?").param(UUID.fromString(created.json().get("id").asString())).update();
            runs.startScheduled();
            runs.startScheduled();
            assertThat(arta.finish(dataset).get("status").asString()).isEqualTo("DONE");
            assertThat(arta.get(dataset + "/runs").json().size()).isEqualTo(3);
            assertThat(arta.get(dataset + "/rows").json().at("/rows/0").toString()).isEqualTo("[3,\"c\"]");
            assertThat(arta.get(dataset).json().at("/recipe/columns/2/keep").asBoolean()).isFalse();
            assertThat(tables()).isEqualTo(before);
        } finally { server.stop(0); }
    }

    @Test
    void onlyOneRunWaitsAndLostRunsEnd() throws Exception {
        var arta = new Person();
        var dataset = arta.upload(ORDERS);
        var id = UUID.fromString(dataset.substring(dataset.lastIndexOf('/') + 1));
        runs.start(id, "PERSON");
        runs.start(id, "PERSON");
        assertThat(arta.get(dataset + "/runs").json().size()).isEqualTo(1);
        db.sql("update runs set status = 'RUNNING', started_at = now() - interval '11 minutes' where dataset_id = ?").param(id).update();
        runs.endLost();
        assertThat(arta.get(dataset + "/runs").json().at("/0/status").asString()).isEqualTo("FAILED");
    }

    @Test
    void nobodySeesTheDataOfSomebodyElse() throws Exception {
        var arta = new Person();
        var other = new Person();
        var dataset = arta.upload(ORDERS);
        var run = arta.run(dataset).get("id").asString();
        var recipe = arta.get(dataset).json().get("recipe").toString();
        for (var path : new String[] {"", "/runs", "/profile", "/changes", "/rows", "/export", "/chart?by=c1&measure=COUNT", "/runs/" + run + "/rejected"}) {
            assertThat(other.get(dataset + path).status()).as(path).isEqualTo(404);
        }
        assertThat(other.call("POST", dataset + "/preview", recipe).status()).isEqualTo(404);
        assertThat(other.call("PUT", dataset + "/recipe", recipe).status()).isEqualTo(404);
        assertThat(other.call("PUT", dataset, "{\"name\":\"Mine\"}").status()).isEqualTo(404);
        assertThat(other.call("PUT", dataset + "/share", "{\"isShared\":true}").status()).isEqualTo(404);
        assertThat(other.call("POST", dataset + "/runs", null).status()).isEqualTo(404);
        assertThat(other.call("DELETE", dataset, null).status()).isEqualTo(404);
        other.cookie = null;
        assertThat(other.get(dataset).status()).isEqualTo(401);
    }

    @Test
    void thePublicPageLivesAsLongAsItIsShared() throws Exception {
        var arta = new Person();
        var dataset = arta.upload(ORDERS);
        arta.run(dataset);
        arta.call("PUT", dataset + "/chart", "{\"by\":\"c1\",\"measure\":\"SUM\",\"of\":\"c2\"}");
        arta.call("PUT", dataset + "/share", "{\"isShared\":true}");
        var code = arta.get(dataset).json().get("shareCode").asString();
        var visitor = new Person();
        visitor.cookie = null;
        var page = visitor.get("/api/public/" + code).json();
        assertThat(page.get("rows").asInt()).isEqualTo(10);
        assertThat(page.at("/chart/measure").asString()).isEqualTo("SUM");
        assertThat(page.has("recipe")).isFalse();
        assertThat(visitor.get("/api/public/" + code + "/rows").json().get("total").asInt()).isEqualTo(10);
        arta.call("PUT", dataset + "/share", "{\"isShared\":false}");
        assertThat(visitor.get("/api/public/" + code + "/rows").status()).isEqualTo(404);
    }

    @Test
    void deletingTakesTheTablesToo() throws Exception {
        while (runs.doNext()) { /* First everything that is left. */ }
        var before = tables();
        var arta = new Person();
        arta.run(arta.upload(ORDERS));
        var second = arta.upload(ORDERS);
        arta.run(second);
        assertThat(tables()).isEqualTo(before + 2);
        assertThat(arta.call("DELETE", second, null).status()).isEqualTo(204);
        assertThat(tables()).isEqualTo(before + 1);
        assertThat(arta.call("DELETE", "/api/account", null).status()).isEqualTo(204);
        assertThat(tables()).isEqualTo(before);
        assertThat(arta.get("/api/datasets").status()).isEqualTo(401);
    }

    @Test
    void theDemoIsReadyAndGoesAway() {
        var guest = new Person();
        assertThat(guest.call("POST", "/api/account/demo", null).json().at("/user/isDemo").asBoolean()).isTrue();
        while (runs.doNext()) { /* The run of the demo. */ }
        var all = guest.get("/api/datasets").json();
        assertThat(all).extracting(item -> item.get("name").asString()).containsExactly("Orders with their customers", "Customers (made up)", "Shop orders (made up)");
        assertThat(all).allMatch(item -> item.get("status").asString().equals("DONE"));
        var orders = all.get(2);
        assertThat(orders.get("rows").asInt()).isEqualTo(471);
        assertThat(orders.get("scoreAfter").asInt()).isGreaterThan(orders.get("scoreBefore").asInt());
        assertThat(guest.get("/api/datasets/" + orders.get("id").asString() + "/changes").json().at("/0/changes/0/column").asString()).isEqualTo("Paid");
        assertThat(all.get(1).get("personal").asInt()).isEqualTo(1);
        var both = "/api/datasets/" + all.get(0).get("id").asString();
        assertThat(guest.get(both + "/rows").json().get("total").asInt()).isEqualTo(471);
        assertThat(guest.get(both).json().get("madeFrom").size()).isEqualTo(2);
        db.sql("update users set created_at = now() - interval '25 hours' where is_demo").update();
        accounts.deleteOldDemos();
        assertThat(guest.get("/api/account/me").json().get("user").isNull()).isTrue();
    }

    @Test
    void aFilledDemoWaitsForItsVisitor() {
        guests.prepare();
        db.sql("update users set created_at = now() - interval '3 days' where is_waiting").update();
        accounts.deleteOldDemos();
        var waiting = db.sql("select id from users where is_waiting").query(java.util.UUID.class).list();
        assertThat(waiting).hasSize(1);
        var guest = new Person();
        assertThat(guest.call("POST", "/api/account/demo", null).json().at("/user/id").asString()).isEqualTo(waiting.getFirst().toString());
        accounts.deleteOldDemos();
        assertThat(guest.get("/api/datasets").json()).hasSize(3);
        assertThat(db.sql("select count(*) from users where is_waiting").query(Integer.class).single()).isZero();
    }

    @Test
    void signingInNeedsTheRightPassword() {
        var arta = new Person();
        var email = arta.get("/api/account/me").json().at("/user/email").asString();
        var old = arta.cookie;
        assertThat(arta.call("POST", "/api/account/login", "{\"email\":\"" + email + "\",\"password\":\"something else\"}").status()).isEqualTo(401);
        assertThat(arta.call("POST", "/api/account/register", "{\"name\":\"B\",\"email\":\"" + email.toUpperCase() + "\",\"password\":\"long enough\"}").status()).isEqualTo(409);
        assertThat(arta.call("POST", "/api/account/register", "{\"name\":\"B\",\"email\":\"b@example.com\",\"password\":\"short\"}").status()).isEqualTo(400);
        assertThat(arta.call("POST", "/api/account/logout", null).status()).isEqualTo(204);
        arta.cookie = old;
        assertThat(arta.get("/api/datasets").status()).isEqualTo(401);
    }

    @Test
    void textJsonAndSamplesBecomeDatasetsToo() throws Exception {
        var arta = new Person();
        var pasted = "/api/datasets/" + arta.call("POST", "/api/datasets/text", "{\"name\":\"Pasted\",\"text\":\"City\\tPeople\\nPeja\\t5\\nPrizren\\t6\"}").json().get("id").asString();
        assertThat(arta.run(pasted).get("loaded").asInt()).isEqualTo(2);
        var sample = "/api/datasets/" + arta.call("POST", "/api/datasets/sample", "{\"key\":\"customers\"}").json().get("id").asString();
        var detail = arta.get(sample).json();
        assertThat(detail.at("/file/format").asString()).isEqualTo("EXCEL");
        assertThat(detail.at("/file/parts").size()).isEqualTo(2);
        assertThat(arta.get(sample + "/profile").json().get("findings")).extracting(finding -> finding.get("kind").asString()).contains("EMAIL", "PHONE", "IBAN", "SPACES", "SIMILAR", "FAR");
        assertThat(arta.call("PUT", sample + "/part", "{\"part\":\"Cities\"}").status()).isEqualTo(204);
        assertThat(arta.run(sample).get("loaded").asInt()).isEqualTo(7);
        assertThat(arta.call("PUT", sample + "/part", "{\"part\":\"Nothing\"}").status()).isEqualTo(404);
        var deliveries = "/api/datasets/" + arta.call("POST", "/api/datasets/sample", "{\"key\":\"deliveries\"}").json().get("id").asString();
        arta.run(deliveries);
        assertThat(arta.get(deliveries).json().get("fields")).extracting(field -> field.get("label").asString()).contains("courier.name", "address.city", "sentAt");
        assertThat(arta.call("POST", deliveries + "/runs", null).status()).isEqualTo(400);
    }

    @Test
    void readsATableOfAnotherDatabase() {
        db.sql("create table if not exists public.source_test (id int primary key, \"The \"\"name\"\"\" text, ok boolean, at timestamptz)").update();
        db.sql("insert into public.source_test values (1, 'a,b', true, '2026-01-02 03:04:05+00'), (2, null, false, null) on conflict do nothing").update();
        var arta = new Person();
        var address = java.net.URI.create(System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://localhost:5432/dataforge_test").substring(5));
        var login = "{\"host\":\"" + address.getHost() + "\",\"port\":" + address.getPort() + ",\"database\":\"" + address.getPath().substring(1) + "\",\"username\":\"dataforge\",\"password\":\"dataforge\"}";
        assertThat(arta.call("POST", "/api/sources/database/tables", login).text()).contains("public.source_test");
        assertThat(arta.call("POST", "/api/sources/database/tables", login.replace("\"password\":\"dataforge\"", "\"password\":\"wrong\"")).json().get("detail").asString()).isEqualTo("The database refused the user or the password.");
        assertThat(arta.call("POST", "/api/datasets/database", "{\"name\":\"T\",\"login\":" + login + ",\"table\":\"public.users; drop table x\"}").status()).isEqualTo(400);
        var dataset = "/api/datasets/" + arta.call("POST", "/api/datasets/database", "{\"name\":\"T\",\"login\":" + login + ",\"table\":\"public.source_test\"}").json().get("id").asString();
        arta.run(dataset);
        assertThat(arta.get(dataset + "/rows").json().at("/rows/0").toString()).isEqualTo("[1,\"a,b\",true,\"2026-01-02T03:04:05Z\"]");
        assertThat(arta.get(dataset).text()).doesNotContain("\"password\"").doesNotContain("secret");
        db.sql("insert into public.source_test values (3, 'c', true, null) on conflict do nothing").update();
        assertThat(arta.call("POST", dataset + "/runs", null).status()).isEqualTo(202);
        assertThat(arta.finish(dataset).get("loaded").asInt()).isEqualTo(3);
        db.sql("drop table public.source_test").update();
    }

    @Test
    void aJoinedDatasetFollowsItsParents() throws Exception {
        var arta = new Person();
        var orders = arta.upload("Order,Customer\n1,Ana\n2,Besa\n3,Nobody\n");
        var people = arta.upload("Name,City\nANA,Peja\nBesa,Prizren\n");
        arta.run(orders);
        arta.run(people);
        java.util.function.UnaryOperator<String> id = path -> path.substring(path.lastIndexOf('/') + 1);
        var body = "{\"name\":\"Both\",\"left\":\"" + id.apply(orders) + "\",\"right\":\"" + id.apply(people) + "\",\"leftKey\":\"Customer\",\"rightKey\":\"Name\",\"keepAll\":true}";
        var both = "/api/datasets/" + arta.call("POST", "/api/datasets/join", body).json().get("id").asString();
        arta.run(both);
        assertThat(arta.get(both + "/rows").json().get("rows").toString()).isEqualTo("[[1,\"Ana\",\"Peja\"],[2,\"Besa\",\"Prizren\"],[3,\"Nobody\",null]]");
        assertThat(new Person().call("POST", "/api/datasets/join", body).status()).isEqualTo(404);

        // A new file of a parent makes the joined one again.
        var answer = arta.replace(people, "Name,City\nAna,Gjilan\n", null);
        assertThat(answer.json().get("isUsed").asBoolean()).isTrue();
        while (runs.doNext()) { /* Both runs. */ }
        assertThat(arta.get(both + "/rows?search=gjilan").json().get("total").asInt()).isEqualTo(1);
        assertThat(arta.get(both + "/runs").json().at("/0/startedBy").asString()).isEqualTo("CHAIN");
        assertThat(arta.get(people).json().at("/usedBy/0/name").asString()).isEqualTo("Both");
        arta.call("DELETE", people, null);
        assertThat(arta.get(both).json().get("canLoadAgain").asBoolean()).isFalse();
        assertThat(arta.get(both + "/rows").json().get("total").asInt()).isEqualTo(3);
    }

    @Test
    void aNewFileWithOtherNamesNeedsADecision() throws Exception {
        var arta = new Person();
        var dataset = arta.upload("Id,Customer,Note\n1,Ana,x\n2,Besa,y\n");
        arta.run(dataset);
        var next = "Id,Customer name\n3,Era\n";
        var asked = arta.replace(dataset, next, null).json();
        assertThat(asked.get("isUsed").asBoolean()).isFalse();
        assertThat(asked.get("missing").toString()).isEqualTo("[\"Customer\",\"Note\"]");
        assertThat(asked.at("/changes/0/to").asString()).isEqualTo("Customer name");
        assertThat(arta.get(dataset + "/rows").json().get("total").asInt()).isEqualTo(2);
        assertThat(arta.replace(dataset, next, "{\"Customer\":\"Customer name\",\"Note\":null}").json().get("isUsed").asBoolean()).isTrue();
        arta.finish(dataset);
        assertThat(arta.get(dataset + "/rows").json().get("rows").toString()).isEqualTo("[[3,\"Era\"]]");
        assertThat(arta.get(dataset).json().at("/fields/1/label").asString()).isEqualTo("Customer");
        assertThat(arta.get(dataset + "/changes").json().size()).isEqualTo(1);
        assertThat(arta.get("/api/events?dataset=" + dataset.substring(dataset.lastIndexOf('/') + 1)).json()).extracting(event -> event.get("kind").asString()).containsExactly("NEW_FILE", "CREATED");
    }

    @Test
    void aBadFileIsStoppedAndHiddenValuesStayHidden() throws Exception {
        var arta = new Person();
        var dataset = arta.upload("Id,Email\n1,ana@example.com\n1,ana@example.com\n2,besa@example.com\n2,era@example.com\n");
        var recipe = (ObjectNode) arta.get(dataset).json().get("recipe");
        recipe.withArray("/steps").addObject().put("kind", "MASK").put("column", "Email").put("value", "HIDE");
        assertThat(arta.call("PUT", dataset + "/recipe", recipe.toString()).status()).isEqualTo(202);
        var run = arta.finish(dataset);
        assertThat(run.get("scoreBefore").asInt()).isEqualTo(95);
        assertThat(arta.get(dataset + "/export").text() + arta.get(dataset + "/rows").text() + arta.get(dataset + "/runs").text() + arta.get(dataset + "/runs/" + run.get("id").asString() + "/rejected").text()).doesNotContain("example.com");

        assertThat(arta.call("PUT", dataset, "{\"name\":\"People\",\"leastScore\":99,\"tags\":[\"A\",\"a\"],\"description\":\"x\"}").status()).isEqualTo(204);
        assertThat(arta.run(dataset).get("problem").asString()).isEqualTo("The quality of the file is 95, and you asked for at least 99.");
        assertThat(arta.get(dataset).json().get("tags").toString()).isEqualTo("[\"a\"]");
        assertThat(arta.get("/api/events").json()).extracting(event -> event.get("kind").asString()).contains("STOPPED", "SETTINGS", "RECIPE", "EXPORTED");
        assertThat(arta.call("PUT", dataset + "/notes", "{\"column\":\"Email\",\"text\":\"Where we write to\"}").status()).isEqualTo(204);
        arta.call("PUT", dataset + "/share", "{\"isShared\":true}");
        assertThat(new Person().get("/api/public/" + arta.get(dataset).json().get("shareCode").asString()).json().at("/notes/Email").asString()).isEqualTo("Where we write to");
    }
}
