package ice.catniptools.server;

import ice.catniptools.CatnipToolsClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Tracks whether the client is currently connected to a supported Catnip server and environment.
 */
public final class CatnipServerTracker {
	private static final Pattern LEGACY_FORMATTING_PATTERN = Pattern.compile("(?i)§[0-9a-fk-orx]");
	private static final Pattern TEST_PATCH_PATTERN = Pattern.compile("補丁[\\s\\u3000]*試驗");

	private static final List<Consumer<CatnipServerState>> LISTENERS = new CopyOnWriteArrayList<>();
	private static volatile CatnipServerState currentState = CatnipServerState.NONE;
	private static volatile String currentRawAddress = "";

	private CatnipServerTracker() {
	}

	public static void init() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> updateFromClient(client, handler));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
	}

	public static CatnipServerState getCurrentState() {
		return currentState;
	}

	public static CatnipServer getCurrentServer() {
		return currentState.server();
	}

	public static boolean isTestServer() {
		return currentState.testServer();
	}

	public static String getCurrentRawAddress() {
		return currentRawAddress;
	}

	public static boolean isOnCatnipNetwork() {
		return currentState.isCatnipNetwork();
	}

	public static boolean isOn(CatnipServer server) {
		return currentState.server() == server;
	}

	/**
	 * Registers a listener notified whenever the tracked Catnip server state changes or resets.
	 */
	public static void registerListener(Consumer<CatnipServerState> listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	/**
	 * Updates the test-server flag when the Tab list header or footer reports a patch line.
	 */
	public static void onTabListUpdated(@Nullable Component header, @Nullable Component footer) {
		CatnipServerState state = currentState;
		if (!state.isCatnipNetwork()) {
			return;
		}

		Boolean detectedTest = detectTestServerFromTab(header, footer);
		if (detectedTest == null || detectedTest == state.testServer()) {
			return;
		}

		CatnipServerState nextState = new CatnipServerState(state.server(), detectedTest);
		currentState = nextState;
		CatnipToolsClient.LOGGER.info(
				"[CTools] Updated Catnip environment from Tab list: {} - {} ({})",
				nextState.server().displayName(),
				nextState.environmentDisplayName(),
				currentRawAddress
		);
		notifyListeners(nextState);
	}

	/**
	 * Inspects Tab list header/footer components for a Catnip patch line.
	 * Returns {@code true} for test servers ("試驗"), {@code false} for production, or {@code null} if inconclusive.
	 */
	public static @Nullable Boolean detectTestServerFromTab(@Nullable Component header, @Nullable Component footer) {
		StringBuilder sb = new StringBuilder();
		if (header != null) {
			sb.append(header.getString());
		}
		if (footer != null) {
			if (!sb.isEmpty()) {
				sb.append('\n');
			}
			sb.append(footer.getString());
		}
		return detectTestServerFromTabText(sb.toString());
	}

	/**
	 * Inspects plain or legacy-formatted Tab list text for a Catnip patch line.
	 * Returns {@code true} for test servers ("試驗"), {@code false} for production, or {@code null} if inconclusive.
	 */
	public static @Nullable Boolean detectTestServerFromTabText(@Nullable String rawText) {
		if (rawText == null || rawText.isBlank()) {
			return null;
		}
		String stripped = LEGACY_FORMATTING_PATTERN.matcher(rawText).replaceAll("");
		if (!stripped.contains("補丁")) {
			return null;
		}
		return TEST_PATCH_PATTERN.matcher(stripped).find();
	}

	private static void updateFromClient(Minecraft client, ClientPacketListener handler) {
		ServerData serverData = client.getCurrentServer();
		if (serverData == null && handler != null) {
			serverData = handler.getServerData();
		}

		CatnipServerState nextState;
		if (serverData != null && serverData.ip != null) {
			currentRawAddress = serverData.ip;
			CatnipServer server = CatnipServer.fromAddress(serverData.ip);
			boolean testServer = server.isTestAddress(serverData.ip);
			nextState = new CatnipServerState(server, testServer);
		} else {
			currentRawAddress = "";
			nextState = CatnipServerState.NONE;
		}

		currentState = nextState;
		if (nextState.isCatnipNetwork()) {
			CatnipToolsClient.LOGGER.info(
					"[CTools] Connected to Catnip server: {} - {} ({})",
					nextState.server().displayName(),
					nextState.environmentDisplayName(),
					currentRawAddress
			);
		}
		notifyListeners(nextState);
	}

	private static void reset() {
		currentState = CatnipServerState.NONE;
		currentRawAddress = "";
		notifyListeners(CatnipServerState.NONE);
	}

	private static void notifyListeners(CatnipServerState state) {
		for (Consumer<CatnipServerState> listener : LISTENERS) {
			listener.accept(state);
		}
	}
}
