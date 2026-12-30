package online.arlindhyseni.dataforge.data;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLException;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Downloads a file that a person named. The address could point into the own network, so each connection is checked, also after a redirect. */
@Component
public class Source {
    private static final int SECONDS = 20;

    static class Refused extends UnknownHostException {
        Refused() { super("private address"); }
    }

    private final CloseableHttpClient client;
    private final boolean allowPrivate;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("downloads").factory());

    Source(@Value("${dataforge.allow-private-addresses}") boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
        // The connection uses exactly the addresses that were checked here, so a second look-up can't give others.
        DnsResolver onlyPublic = new DnsResolver() {
            @Override public InetAddress[] resolve(String host) throws UnknownHostException {
                var addresses = SystemDefaultDnsResolver.INSTANCE.resolve(host);
                if (!allowPrivate && Arrays.stream(addresses).anyMatch(address -> !isPublic(address))) throw new Refused();
                return addresses;
            }
            @Override public String resolveCanonicalHostname(String host) { return host; }
        };
        client = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create().setDnsResolver(onlyPublic)
                        .setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(8, TimeUnit.SECONDS).setSocketTimeout(10, TimeUnit.SECONDS).build()).build())
                .setDefaultRequestConfig(RequestConfig.custom().setMaxRedirects(3).setResponseTimeout(15, TimeUnit.SECONDS).build())
                .disableCookieManagement().disableAutomaticRetries().setUserAgent("DataForge/1.0").build();
    }

    public URI check(String address) {
        try {
            var uri = URI.create(address.strip());
            if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) throw Problem.badInput("Write the whole address, with https:// at the start.");
            if (uri.getUserInfo() != null) throw Problem.badInput("An address with a password is not possible.");
            if (!allowPrivate && uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443) throw Problem.badInput("Only the usual ports 80 and 443 are possible.");
            return uri;
        } catch (IllegalArgumentException wrong) {
            throw Problem.badInput("This is not a correct address.");
        }
    }

    public byte[] download(String address) {
        var request = new HttpGet(check(address));
        // The other limits are for one pause. This one is for all of it, against servers that send one letter at a time.
        var limit = clock.schedule(request::cancel, SECONDS, TimeUnit.SECONDS);
        try {
            return client.execute(request, response -> {
                if (response.getCode() != 200) throw Problem.badInput("The address answered with status " + response.getCode() + ".");
                if (response.getEntity() == null) throw Problem.badInput("The file is empty.");
                var result = new ByteArrayOutputStream();
                try (var content = response.getEntity().getContent()) {
                    var part = new byte[16_384];
                    for (int count; (count = content.read(part)) >= 0; ) {
                        result.write(part, 0, count);
                        // Counted after unpacking, so a small packed file can't fill the memory.
                        if (result.size() > RawFile.MOST_BYTES) { request.cancel(); throw Problem.badInput("The file has more than 5 MB."); }
                    }
                }
                return result.toByteArray();
            });
        } catch (Refused refused) {
            throw Problem.badInput("This address is in a private network.");
        } catch (UnknownHostException unknown) {
            throw Problem.badInput("There is no website with this name.");
        } catch (SSLException insecure) {
            throw Problem.badInput("The connection is not secure: the certificate is wrong.");
        } catch (IOException problem) {
            throw Problem.badInput(limit.isDone() ? "The file did not arrive within " + SECONDS + " seconds." : "The file could not be downloaded.");
        } finally {
            limit.cancel(false);
        }
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        var bytes = address.getAddress();
        int first = bytes[0] & 255, second = bytes[1] & 255;
        if (bytes.length == 4) return !(first == 0 || first >= 240 || first == 100 && second >= 64 && second < 128 || first == 198 && (second == 18 || second == 19) || first == 192 && second == 0 && bytes[2] == 0);
        // Only the public part of IPv6, without the ways to write an IPv4 address in it.
        return (first & 0xe0) == 0x20 && !(first == 0x20 && second == 0x02) && !(first == 0x20 && second == 0x01 && bytes[2] == 0 && bytes[3] == 0);
    }
}
