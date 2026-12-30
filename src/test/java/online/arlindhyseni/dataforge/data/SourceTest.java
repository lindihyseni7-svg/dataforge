package online.arlindhyseni.dataforge.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SourceTest {
    private HttpServer server;
    private String home;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        home = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/file", exchange -> { exchange.sendResponseHeaders(200, 3); exchange.getResponseBody().write("a,b".getBytes()); exchange.close(); });
        server.createContext("/moved", exchange -> { exchange.getResponseHeaders().add("Location", "/file"); exchange.sendResponseHeaders(302, -1); exchange.close(); });
        server.createContext("/big", exchange -> { exchange.sendResponseHeaders(200, 0); try (var body = exchange.getResponseBody()) { for (var part = 0; part < 100; part++) body.write(new byte[100_000]); } catch (java.io.IOException closed) { /* The other side has stopped, as it should. */ } });
        server.start();
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void downloadsAlsoAfterARedirect() {
        assertThat(new Source(true).download(home + "/moved")).asString().isEqualTo("a,b");
    }

    @Test
    void saysWhatIsWrong() {
        assertThatThrownBy(() -> new Source(true).download(home + "/nothing")).hasMessage("The address answered with status 404.");
        assertThatThrownBy(() -> new Source(true).download(home + "/big")).hasMessage("The file has more than 5 MB.");
        assertThatThrownBy(() -> new Source(true).download("ftp://example.com/a")).hasMessageContaining("https://");
        assertThatThrownBy(() -> new Source(false).download("http://localhost:5432/")).hasMessageContaining("ports");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost/", "http://127.0.0.1/", "http://[::1]/", "http://10.0.0.8/", "http://169.254.169.254/latest", "http://0x7f000001/", "http://2130706433/"})
    void neverReachesThePrivateNetwork(String address) {
        assertThatThrownBy(() -> new Source(false).download(address)).isInstanceOf(online.arlindhyseni.dataforge.web.Problem.class).message().isIn("This address is in a private network.", "There is no website with this name.", "Write the whole address, with https:// at the start.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0.0", "100.64.0.1", "172.16.0.1", "192.168.1.1", "198.18.0.1", "224.0.0.1", "255.255.255.255", "::", "fc00::1", "fe80::1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "2002:a00:1::"})
    void knowsPrivateAddresses(String address) throws Exception {
        assertThat(Source.isPublic(InetAddress.getByName(address))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.1.1.1", "172.32.0.1", "2606:4700::1111"})
    void knowsPublicAddresses(String address) throws Exception {
        assertThat(Source.isPublic(InetAddress.getByName(address))).isTrue();
    }

    @Test
    void textsCannotBecomeFormulasInExcel() {
        assertThat(Warehouse.quote("=1+1")).isEqualTo("'=1+1");
        assertThat(Warehouse.quote("a \"b\", c")).isEqualTo("\"a \"\"b\"\", c\"");
        assertThat(Warehouse.niceStep(37)).isEqualByComparingTo("50");
        assertThat(Warehouse.niceStep(0.12)).isEqualByComparingTo("0.2");
    }
}
