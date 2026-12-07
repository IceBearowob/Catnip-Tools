package ice.catniptools.feature.knowledge;

import org.jspecify.annotations.NonNull;

import ice.catniptools.CatnipToolsClient;
import ice.catniptools.server.CatnipServerTracker;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Mirrors Knowledge Guide Title/Subtitle responses into the client chat HUD on Catnip servers.
 */
public final class KnowledgeGuideFeature {
	private static final long DEDUP_WINDOW_MS = 2_000L;
	private static final String ENTER_SIGNAL = "進入知識指導中";
	private static final String EXIT_SIGNAL = "離開知識指導中";
	private static final String EVACUATION_PREFIX = "準備撤退中";
	private static final String CUSTOM_DIMENSION_ID = "minecraft:custom";

	private static boolean enabled = true;
	private static boolean debug = false;
	private static boolean active = false;
	private static boolean enteredKnowledgeWorld = false;
	private static String knowledgeDimensionName = "";
	private static String lastForwardedText = null;
	private static long lastForwardedAtMs = 0L;

	private KnowledgeGuideFeature() {
	}

	public static void init() {
		ClientReceiveMessageEvents.GAME.register(KnowledgeGuideFeature::onReceiveGameMessage);
		ClientReceiveMessageEvents.TITLE.register(message -> onReceiveTitleOrSubtitle("Title", message));
		ClientReceiveMessageEvents.SUBTITLE.register(message -> onReceiveTitleOrSubtitle("Subtitle", message));
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(KnowledgeGuideFeature::onAfterLevelChange);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> resetSession());
	}

	public static boolean isEnabled() {
		return enabled;
	}

	public static void setEnabled(boolean value) {
		enabled = value;
		if (!enabled) {
			resetSession();
		} else {
			clearDedupCache();
		}
	}

	public static boolean toggleEnabled() {
		setEnabled(!enabled);
		return enabled;
	}

	public static boolean isDebug() {
		return debug;
	}

	public static boolean toggleDebug() {
		debug = !debug;
		return debug;
	}

	public static String getStateName() {
		return active ? "知識引導中" : "未啟用";
	}

	public static String getKnowledgeDimensionName() {
		return knowledgeDimensionName.isEmpty() ? "無" : knowledgeDimensionName;
	}

	private static void onReceiveGameMessage(Component message, boolean overlay) {
		if (!enabled || !CatnipServerTracker.isOnCatnipNetwork() || message == null) {
			return;
		}

		String cleaned = sanitizeTitleText(message.getString());
		if (cleaned.isEmpty()) {
			return;
		}

		String source = overlay ? "ActionBar" : "GameChat";
		if (cleaned.contains(ENTER_SIGNAL)) {
			enterSession(source);
		} else if (cleaned.contains(EXIT_SIGNAL)) {
			exitSession("收到離開提示 (" + source + ")");
		}
	}

	private static void onReceiveTitleOrSubtitle(String source, Component message) {
		if (!enabled || !CatnipServerTracker.isOnCatnipNetwork() || message == null) {
			return;
		}

		String raw = message.getString();
		String cleaned = sanitizeTitleText(raw);
		if (cleaned.isEmpty()) {
			debugLog("忽略空白或純圖示 " + source + " (rawLength=" + raw.length() + ")");
			return;
		}

		if (cleaned.contains(ENTER_SIGNAL)) {
			enterSession(source);
			return;
		}

		if (cleaned.contains(EXIT_SIGNAL)) {
			exitSession("收到離開提示 (" + source + ")");
			return;
		}

		if (!active) {
			debugLog("未在知識引導模式中，忽略 " + source + ": " + cleaned);
			return;
		}

		if (shouldIgnoreForwarding(cleaned)) {
			debugLog("略過非問答提示 (" + source + "): " + cleaned);
			return;
		}

		long now = System.currentTimeMillis();
		if (cleaned.equals(lastForwardedText) && (now - lastForwardedAtMs) < DEDUP_WINDOW_MS) {
			debugLog("略過重複 " + source + ": " + cleaned);
			return;
		}

		lastForwardedText = cleaned;
		lastForwardedAtMs = now;
		forwardToChat(source, message, cleaned);
	}

	private static void enterSession(String source) {
		active = true;
		clearDedupCache();

		Minecraft client = Minecraft.getInstance();
		if (client.level != null && CUSTOM_DIMENSION_ID.equals(client.level.dimension().identifier().toString())) {
			enteredKnowledgeWorld = true;
			knowledgeDimensionName = CUSTOM_DIMENSION_ID;
		} else {
			enteredKnowledgeWorld = false;
			knowledgeDimensionName = "";
		}

		debugLog("已進入知識引導模式（來源: " + source + "，維度: " + getKnowledgeDimensionName() + "）");
	}

	private static void onAfterLevelChange(Minecraft client, ClientLevel world) {
		if (!CatnipServerTracker.isOnCatnipNetwork()) {
			resetSession();
			return;
		}

		if (world == null) {
			return;
		}

		String currentDim = world.dimension().identifier().toString();
		debugLog("偵測到世界切換 -> " + currentDim);

		if (!enabled || !active) {
			return;
		}

		if (!enteredKnowledgeWorld) {
			enteredKnowledgeWorld = true;
			knowledgeDimensionName = currentDim;
			debugLog("已記錄知識引導維度: " + currentDim);
		} else {
			exitSession("偵測到世界切換 -> " + currentDim);
		}
	}

	private static void forwardToChat(String source, Component originalMessage, @NonNull String cleanedText) {
		Minecraft client = Minecraft.getInstance();
		
		MutableComponent prefix = Component.literal("[知識引導] ").withStyle(ChatFormatting.AQUA);
		MutableComponent body = containsPrivateUse(originalMessage.getString())
				? Component.literal(cleanedText).withStyle(ChatFormatting.WHITE)
				: Component.empty().withStyle(ChatFormatting.WHITE).append(originalMessage.copy());

		client.gui.hud.getChat().addClientSystemMessage(Component.empty().append(prefix).append(body));
		debugLog("已轉發 " + source + " 至聊天欄: " + cleanedText);
	}

	public static boolean shouldIgnoreForwarding(String cleaned) {
		return cleaned == null || cleaned.isEmpty() || cleaned.startsWith(EVACUATION_PREFIX);
	}

	private static void exitSession(String reason) {
		if (active) {
			debugLog("結束知識引導模式（" + reason + "）");
		}
		resetSession();
	}

	private static void resetSession() {
		active = false;
		enteredKnowledgeWorld = false;
		knowledgeDimensionName = "";
		clearDedupCache();
	}

	private static void clearDedupCache() {
		lastForwardedText = null;
		lastForwardedAtMs = 0L;
	}

	private static void debugLog(@NonNull String text) {
		if (!debug) {
			return;
		}

		CatnipToolsClient.LOGGER.info("[KnowledgeDebug] {}", text);
		Minecraft client = Minecraft.getInstance();
		if (client.gui != null && client.gui.hud != null && client.gui.hud.getChat() != null) {
			MutableComponent msg = Component.literal("[CTools Debug] ")
					.withStyle(ChatFormatting.GRAY)
					.append(Component.literal(text).withStyle(ChatFormatting.DARK_GRAY));
			client.gui.hud.getChat().addClientSystemMessage(msg);
		}
	}

	/**
	 * Strips legacy formatting codes, Private Use Area glyphs, and control characters,
	 * then collapses whitespace for clean comparison and chat output.
	 */
	public static String sanitizeTitleText(String raw) {
		if (raw == null || raw.isEmpty()) {
			return "";
		}

		StringBuilder sb = new StringBuilder(raw.length());
		boolean lastWasSpace = true;

		for (int i = 0; i < raw.length(); ) {
			int cp = raw.codePointAt(i);
			int charCount = Character.charCount(cp);

			if (cp == '§' && i + charCount < raw.length()) {
				i += charCount;
				i += Character.charCount(raw.codePointAt(i));
				continue;
			}

			int type = Character.getType(cp);
			if (type == Character.PRIVATE_USE || type == Character.FORMAT || Character.isISOControl(cp)) {
				i += charCount;
				continue;
			}

			if (Character.isWhitespace(cp)) {
				if (!lastWasSpace) {
					sb.append(' ');
					lastWasSpace = true;
				}
			} else {
				sb.appendCodePoint(cp);
				lastWasSpace = false;
			}

			i += charCount;
		}

		int len = sb.length();
		if (len > 0 && sb.charAt(len - 1) == ' ') {
			sb.setLength(len - 1);
		}
		return sb.toString();
	}

	private static boolean containsPrivateUse(String raw) {
		if (raw == null || raw.isEmpty()) {
			return false;
		}
		for (int i = 0; i < raw.length(); ) {
			int cp = raw.codePointAt(i);
			if (Character.getType(cp) == Character.PRIVATE_USE) {
				return true;
			}
			i += Character.charCount(cp);
		}
		return false;
	}
}
