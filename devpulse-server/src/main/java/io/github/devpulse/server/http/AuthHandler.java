package io.github.devpulse.server.http;

import io.github.devpulse.server.json.Json;
import io.muserver.Cookie;
import io.muserver.CookieBuilder;
import io.muserver.MuHandler;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import java.io.IOException;
import java.net.URI;

/**
 * Authentication and CSRF guard for the loopback server.
 *
 * <p>Three ways in:
 *
 * <ul>
 *   <li>the boot token in {@code ?token=...}, printed in the server log: it sets an HttpOnly,
 *       SameSite=Strict session cookie and redirects to the same path without the query, so the
 *       secret does not stay in the address bar;
 *   <li>that session cookie on later browser requests;
 *   <li>the {@code X-Devpulse-Client} header for the CLI, which is a CSRF guard rather than
 *       authentication and is accepted for a single-user local tool.
 * </ul>
 *
 * <p>The Host check stays first: it rejects DNS-rebinding before any credential is inspected. The
 * explicit no-browser-auth mode skips credentials but still rejects cross-origin browser requests;
 * any local process can otherwise use the API.
 */
public final class AuthHandler implements MuHandler {
    /** The browser session cookie. */
    public static final String COOKIE_NAME = "devpulse_session";

    private static final String TOKEN_PARAM = "token";

    private final String token;
    private final boolean noBrowserAuth;

    public AuthHandler(String token) {
        this(token, false);
    }

    public AuthHandler(String token, boolean noBrowserAuth) {
        if (!noBrowserAuth && (token == null || token.isBlank())) {
            throw new IllegalArgumentException("A boot token is required.");
        }
        this.token = token;
        this.noBrowserAuth = noBrowserAuth;
    }

    @Override
    public boolean handle(MuRequest request, MuResponse response) throws IOException {
        if (!Auth.hostAllowed(request.headers().get("Host"), request.serverURI().getPort())) {
            write(response, 400, "BAD_HOST", "The Host header does not name this server.");
            return true;
        }
        var requestPath = request.uri().getPath();
        if (requestPath != null && requestPath.startsWith("/openapi.")) {
            // The generated contract and its viewer are read-only; the Host check still applies.
            return false;
        }
        if (noBrowserAuth) {
            if (!sameOriginBrowserRequest(request)) {
                write(
                        response,
                        403,
                        "CROSS_SITE_BLOCKED",
                        "Cross-origin browser requests are blocked when browser authentication is"
                                + " disabled.");
                return true;
            }
            // An old browser can omit both Origin and Sec-Fetch-Site on a simple form POST.
            // Keep reads open, but make unsafe requests prove they are a deliberate client.
            if (!safeMethod(request.method()) && !Auth.clientHeader(clientHeader(request))) {
                write(
                        response,
                        403,
                        "CLIENT_HEADER_REQUIRED",
                        "Send "
                                + Auth.CLIENT_HEADER
                                + " for unsafe requests when browser"
                                + " authentication is disabled.");
                return true;
            }
            return false;
        }
        if (Auth.TOKEN_PATH.equals(requestPath)) {
            if (!Auth.loopback(request.remoteAddress())) {
                write(
                        response,
                        403,
                        "LOCAL_ONLY",
                        "The boot token is only issued to loopback peers.");
                return true;
            }
            if (!Auth.clientHeader(clientHeader(request))) {
                write(
                        response,
                        403,
                        "CLIENT_HEADER_REQUIRED",
                        "Send " + Auth.CLIENT_HEADER + " to fetch the boot token.");
                return true;
            }
            // The endpoint is also the login stop: IntelliJ keeps this cookie and never has to
            // persist the token in an environment file.
            response.addCookie(sessionCookie());
            return false;
        }
        var presented = request.query().get(TOKEN_PARAM);
        if (presented != null) {
            if (!SessionTokens.matches(token, presented)) {
                write(response, 403, "AUTH_INVALID", "The boot token is not valid.");
                return true;
            }
            response.addCookie(sessionCookie());
            response.redirect(path(request));
            return true;
        }
        if (cookieAuthenticated(request) || Auth.clientHeader(clientHeader(request))) {
            return false;
        }
        write(
                response,
                401,
                "AUTH_REQUIRED",
                "Open the token URL printed at server startup to authenticate this browser.");
        return true;
    }

    private Cookie sessionCookie() {
        return CookieBuilder.newCookie()
                .withName(COOKIE_NAME)
                .withValue(token)
                .withPath("/")
                .httpOnly(true)
                .withSameSite("Strict")
                .build();
    }

    private boolean cookieAuthenticated(MuRequest request) {
        return request.cookies().stream()
                .anyMatch(cookie ->
                        COOKIE_NAME.equals(cookie.name())
                                && SessionTokens.matches(token, cookie.value()));
    }

    private static String clientHeader(MuRequest request) {
        return request.headers().get(Auth.CLIENT_HEADER);
    }

    private static boolean sameOriginBrowserRequest(MuRequest request) {
        var fetchSite = request.headers().get("Sec-Fetch-Site");
        if (fetchSite != null
                && !"same-origin".equalsIgnoreCase(fetchSite)
                && !"none".equalsIgnoreCase(fetchSite)) {
            return false;
        }
        var origin = request.headers().get("Origin");
        if (origin == null) {
            return true;
        }
        try {
            var parsed = URI.create(origin);
            var path = parsed.getRawPath();
            return parsed.isAbsolute()
                    && parsed.getHost() != null
                    && parsed.getUserInfo() == null
                    && (path == null || path.isEmpty() || "/".equals(path))
                    && parsed.getRawQuery() == null
                    && parsed.getRawFragment() == null
                    && parsed.getScheme().equalsIgnoreCase(request.serverURI().getScheme())
                    && parsed.getRawAuthority().equalsIgnoreCase(request.headers().get("Host"));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean safeMethod(io.muserver.Method method) {
        return method == io.muserver.Method.GET
                || method == io.muserver.Method.HEAD
                || method == io.muserver.Method.OPTIONS;
    }

    private static String path(MuRequest request) {
        var path = request.uri().getPath();
        return path == null || path.isBlank() ? "/" : path;
    }

    private static void write(MuResponse response, int status, String code, String message)
            throws IOException {
        response.contentType("application/json");
        response.status(status);
        response.write(
                Json.toJson(
                        new ErrorEnvelope(new ErrorEnvelope.ErrorBody(code, message, null, null))));
    }
}
