package ice.catniptools.server;

import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * Supported Catnip network servers identified by their root domain.
 */
public enum CatnipServer {
	NONE("非貓草伺服器", null),
	CATBUD("貓芽", "catbud.net"),
	CATREALM("貓域", "catrealm.net");

	private final String displayName;
	private final String baseDomain;

	CatnipServer(String displayName, String baseDomain) {
		this.displayName = displayName;
		this.baseDomain = baseDomain;
	}

	public String displayName() {
		return displayName;
	}

	public boolean isCatnipNetwork() {
		return this != NONE;
	}

	/**
	 * Returns the public warp API endpoint for this server (production), or {@code null} when unsupported.
	 */
	public @Nullable String publicsApiUrl() {
		return publicsApiUrl(false);
	}

	/**
	 * Returns the public warp API endpoint for this server and environment, or {@code null} when unsupported.
	 */
	public @Nullable String publicsApiUrl(boolean testServer) {
		if (baseDomain == null) {
			return null;
		}
		String subdomain = testServer ? "test-api." : "api.";
		return "https://" + subdomain + baseDomain + "/publics";
	}

	/**
	 * Resolves a raw server address (with optional port or subdomain) into a {@link CatnipServer}.
	 */
	public static CatnipServer fromAddress(String rawAddress) {
		String host = normalizeHost(rawAddress);
		if (host.isEmpty()) {
			return NONE;
		}

		for (CatnipServer server : values()) {
			if (server.baseDomain != null && matchesDomain(host, server.baseDomain)) {
				return server;
			}
		}
		return NONE;
	}

	/**
	 * Returns whether the given raw address targets this server's dedicated test host (e.g. {@code *.test.catrealm.net}).
	 */
	public boolean isTestAddress(String rawAddress) {
		if (baseDomain == null) {
			return false;
		}
		String host = normalizeHost(rawAddress);
		return !host.isEmpty() && matchesDomain(host, "test." + baseDomain);
	}

	private static String normalizeHost(String rawAddress) {
		if (rawAddress == null || rawAddress.isBlank()) {
			return "";
		}

		String host = ServerAddress.parseString(rawAddress.trim()).getHost().toLowerCase(Locale.ROOT);
		while (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
		return host;
	}

	private static boolean matchesDomain(String host, String baseDomain) {
		return host.equals(baseDomain) || host.endsWith("." + baseDomain);
	}
}
