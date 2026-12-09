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
	 * Returns the public warp API endpoint for this server, or {@code null} when unsupported.
	 */
	public @Nullable String publicsApiUrl() {
		return baseDomain != null ? "https://api." + baseDomain + "/publics" : null;
	}

	/**
	 * Resolves a raw server address (with optional port or subdomain) into a {@link CatnipServer}.
	 */
	public static CatnipServer fromAddress(String rawAddress) {
		if (rawAddress == null || rawAddress.isBlank()) {
			return NONE;
		}

		String host = ServerAddress.parseString(rawAddress.trim()).getHost().toLowerCase(Locale.ROOT);
		while (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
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

	private static boolean matchesDomain(String host, String baseDomain) {
		return host.equals(baseDomain) || host.endsWith("." + baseDomain);
	}
}
