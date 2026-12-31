package online.arlindhyseni.dataforge.data;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;
import online.arlindhyseni.dataforge.read.JsonTable;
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
    private static final int SECONDS = 20, MOST_PAGES = 20;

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

    /** A page of an answer, and the address of the next one, if the server names it. */
    private record Answer(byte[] content, String next) {}

    public byte[] download(String address) { return get(direct(address), null, null).content(); }

    /** The address in the browser shows a page around the table. These lead to the table itself. */
    static String direct(String address) {
        var sheet = Pattern.compile("^https://docs\\.google\\.com/spreadsheets/d/([\\w-]+)(?:/[^?#]*)?(?:\\?[^#]*)?(?:#(.*))?$").matcher(address.strip());
        if (sheet.matches() && !address.contains("/pub") && !address.contains("/export")) {
            var tab = Pattern.compile("gid=(\\d+)").matcher(address);
            return "https://docs.google.com/spreadsheets/d/" + sheet.group(1) + "/export?format=csv" + (tab.find() ? "&gid=" + tab.group(1) : "");
        }
        var github = Pattern.compile("^https://github\\.com/([^/]+/[^/]+)/blob/(.+)$").matcher(address.strip());
        return github.matches() ? "https://raw.githubusercontent.com/" + github.group(1) + "/" + github.group(2) : address;
    }

    /** All pages of an API, as texts. A server names the next page with "Link", or it has a number for the page in its address. */
    public List<String> pages(String address, String header, String secret, String pageBy) {
        var pages = new ArrayList<String>();
        var size = 0;
        var next = pageBy == null ? address : with(address, pageBy, 1);
        while (next != null && pages.size() < MOST_PAGES) {
            var answer = get(next, header, secret);
            var text = RawFile.decode(answer.content());
            size += answer.content().length;
            if (size > RawFile.MOST_BYTES) throw Problem.badInput("The answer has more than 5 MB.");
            // An empty page is the end. Some servers give the last page again and again.
            if (!pages.isEmpty() && (text.equals(pages.getLast()) || JsonTable.count(text, null) == 0)) break;
            pages.add(text);
            next = pageBy != null ? with(address, pageBy, pages.size() + 1) : answer.next();
        }
        return pages;
    }

    private static String with(String address, String name, int page) {
        var plain = address.strip().replaceFirst("([?&])" + Pattern.quote(name) + "=[^&#]*&?", "$1").replaceFirst("[?&]$", "");
        return plain + (plain.contains("?") ? "&" : "?") + URLEncoder.encode(name, StandardCharsets.UTF_8) + "=" + page;
    }

    private Answer get(String address, String header, String secret) {
        var from = check(address);
        var request = new HttpGet(from);
        request.setHeader("Accept", "application/json, text/csv, */*;q=0.8");
        if (secret != null) {
            request.setHeader(header, secret);
            // Another server could be behind a redirect, and it must not get the key.
            request.setConfig(RequestConfig.custom().setRedirectsEnabled(false).setResponseTimeout(15, TimeUnit.SECONDS).build());
        }
        // The other limits are for one pause. This one is for all of it, against servers that send one letter at a time.
        var limit = clock.schedule(request::cancel, SECONDS, TimeUnit.SECONDS);
        try {
            return client.execute(request, response -> {
                var left = response.getFirstHeader("X-RateLimit-Remaining");
                if (response.getCode() == 429 || response.getCode() == 403 && left != null && "0".equals(left.getValue())) throw Problem.badInput("The address had too many requests from this server. Try again later, or use a key.");
                if (response.getCode() == 401 || response.getCode() == 403) throw Problem.badInput("The address asks for a sign-in or a key (status " + response.getCode() + ").");
                if (response.getCode() >= 300 && response.getCode() < 400) throw Problem.badInput("The address has moved. Write the new one, so your key goes only there.");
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
                return new Answer(result.toByteArray(), next(from, response.getHeaders("Link")));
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

    /** Only on the same server, because the key is sent along. */
    private static String next(URI from, org.apache.hc.core5.http.Header[] links) {
        for (var link : links) {
            var found = Pattern.compile("<([^>]+)>\\s*;[^,]*rel=\"?next\"?").matcher(link.getValue());
            if (!found.find()) continue;
            try {
                var next = from.resolve(found.group(1));
                if (from.getHost().equalsIgnoreCase(next.getHost()) && from.getScheme().equalsIgnoreCase(next.getScheme()) && from.getPort() == next.getPort()) return next.toString();
            } catch (IllegalArgumentException wrong) { /* Then there is no next page. */ }
        }
        return null;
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
