package ice.catniptools.server;

import org.jspecify.annotations.Nullable;

/**
 * Snapshot of the currently tracked Catnip server and environment (production vs. test).
 */
public record CatnipServerState(CatnipServer server, boolean testServer) {
	public static final CatnipServerState NONE = new CatnipServerState(CatnipServer.NONE, false);

	public boolean isCatnipNetwork() {
		return server.isCatnipNetwork();
	}

	public @Nullable String publicsApiUrl() {
		return server.publicsApiUrl(testServer);
	}

	public String environmentDisplayName() {
		if (!isCatnipNetwork()) {
			return "無";
		}
		return testServer ? "測試服（試驗）" : "正式服";
	}
}
