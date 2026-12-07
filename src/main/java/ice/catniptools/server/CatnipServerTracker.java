package ice.catniptools.server;

import ice.catniptools.CatnipToolsClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;

/**
 * Tracks whether the client is currently connected to a supported Catnip server.
 */
public final class CatnipServerTracker {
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
	}

	private static void reset() {
		currentServer = CatnipServer.NONE;
		currentRawAddress = "";
	}
}
