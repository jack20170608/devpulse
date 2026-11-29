package io.github.devpulse.server.http;

/**
 * The two request checks a loopback-only server still needs.
 *
 * <p>There is no account or password: the product is a single-user local tool, and the network peer
 * is always the machine itself. A per-boot token authenticates browser sessions; these two checks
 * close the remaining local-browser risks:
 *
 * <ul>
 *   <li>A browser page on another origin can rebind a hostname to {@code 127.0.0.1} and reach this
 *       port. Validating {@code Host} blocks that.
 *   <li>A cross-site form can send a simple POST without a CORS preflight. Requiring a custom
 *       header forces the preflight, which the browser then refuses.
 * </ul>
 */
public final class Auth {
    /** The header every client must send; its value is not secret, its presence is the point. */
    public static final String CLIENT_HEADER = "X-Devpulse-Client";

    /** The local-only endpoint that returns the current boot token to a client with the header. */
    public static final String TOKEN_PATH = "/api/session/token";

    private Auth() {}

    /** Whether the Host header names this loopback server. */
    public static boolean hostAllowed(String host, int port) {
        if (host == null) {
            return false;
        }
        var expected = Integer.toString(port);
        return host.equals("127.0.0.1:" + expected)
                || host.equals("localhost:" + expected)
                || host.equals("[::1]:" + expected);
    }

    /**
     * Whether the request announced itself as a devpulse client.
     *
     * <p>Values are ignored on purpose: this is a CSRF guard, not authentication. Any value works,
     * but a cross-origin form cannot set it without a preflight.
     */
    public static boolean clientHeader(String value) {
        return value != null && !value.isBlank();
    }

    /** Whether the peer is the loopback interface. */
    public static boolean loopback(String address) {
        if (address == null) {
            return false;
        }
        return address.equals("127.0.0.1")
                || address.equals("::1")
                || address.equals("0:0:0:0:0:0:0:1")
                || address.startsWith("/127.0.0.1:")
                || address.startsWith("127.0.0.1:");
    }
}
