package ice.catniptools.server;

import ice.catniptools.CatnipToolsClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Tracks whether the client is currently connected to a supported Catnip server.
 */
public final class CatnipServerTracker {
	private static final List<Consumer<CatnipServer>> LISTENERS = new CopyOnWriteArrayList<>();
	private static CatnipServer currentServer = CatnipServer.NONE;
	private static String currentRawAddress = "";

	private CatnipServerTracker() {
	}

	public static void init() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> updateFromClient(client, handler));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
	}

	public static CatnipServer getCurrentServer() {
		return currentServer;
	}

	public static String getCurrentRawAddress() {
		return currentRawAddress;
	}

	public static boolean isOnCatnipNetwork() {
		return currentServer.isCatnipNetwork();
	}

	public static boolean isOn(CatnipServer server) {
		return currentServer == server;
	}

	/**
	 * Registers a listener notified whenever the tracked Catnip server changes or resets.
	 */
	public static void registerListener(Consumer<CatnipServer> listener) {
		if (listener != null) {
			LISTENERS.add(listener);
		}
	}

	private static void updateFromClient(Minecraft client, ClientPacketListener handler) {
		ServerData serverData = client.getCurrentServer();
		if (serverData == null && handler != null) {
			serverData = handler.getServerData();
		}

		if (serverData != null && serverData.ip != null) {
			currentRawAddress = serverData.ip;
			currentServer = CatnipServer.fromAddress(serverData.ip);
		} else {
			currentRawAddress = "";
			currentServer = CatnipServer.NONE;
		}

		if (currentServer.isCatnipNetwork()) {
			CatnipToolsClient.LOGGER.info("Connected to Catnip server: {} ({})", currentServer.displayName(), currentRawAddress);
		}
		notifyListeners(currentServer);
	}

	private static void reset() {
		currentServer = CatnipServer.NONE;
		currentRawAddress = "";
		notifyListeners(CatnipServer.NONE);
	}

	private static void notifyListeners(CatnipServer server) {
		for (Consumer<CatnipServer> listener : LISTENERS) {
			listener.accept(server);
		}
	}
}
