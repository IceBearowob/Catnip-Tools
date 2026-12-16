package ice.catniptools;

import ice.catniptools.command.CatnipCommands;
import ice.catniptools.feature.chatlog.ChatLogCleanFeature;
import ice.catniptools.feature.publicwarp.PublicWarpSuggestionFeature;
import ice.catniptools.server.CatnipServerTracker;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for Catnip Tools.
 */
public final class CatnipToolsClient implements ClientModInitializer {
	public static final String MOD_ID = "catnip-tools";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		CatnipServerTracker.init();
		ChatLogCleanFeature.init();
		PublicWarpSuggestionFeature.init();
		CatnipCommands.init();
		LOGGER.info("Catnip Tools client initialized.");
	}
}
