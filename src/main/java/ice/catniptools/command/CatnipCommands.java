package ice.catniptools.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ice.catniptools.feature.chatlog.ChatLogCleanFeature;
import ice.catniptools.feature.publicwarp.PublicWarpSuggestionFeature;
import ice.catniptools.server.CatnipServer;
import ice.catniptools.server.CatnipServerState;
import ice.catniptools.server.CatnipServerTracker;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.NonNull;

/**
 * Registers client-side commands under /catniptools and /ctools.
 */
public final class CatnipCommands {
	private CatnipCommands() {
	}

	public static void init() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			registerRoot(dispatcher, "catniptools");
			registerRoot(dispatcher, "ctools");
		});
	}

	private static void registerRoot(CommandDispatcher<FabricClientCommandSource> dispatcher, @NonNull String rootName) {
		LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal(rootName)
				.executes(ctx -> sendHelp(ctx.getSource()))
				.then(ClientCommands.literal("status")
						.executes(ctx -> sendStatus(ctx.getSource())))
				.then(ClientCommands.literal("public")
						.executes(ctx -> sendStatus(ctx.getSource()))
						.then(ClientCommands.literal("toggle")
								.executes(ctx -> {
									boolean enabled = PublicWarpSuggestionFeature.toggleEnabled();
									ctx.getSource().sendFeedback(prefix()
											.append(Component.literal("公傳點離線補全已").withStyle(ChatFormatting.WHITE))
											.append(Component.literal(enabled ? "開啟" : "關閉")
													.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
									return 1;
								}))
						.then(ClientCommands.literal("refresh")
								.executes(ctx -> refreshPublicWarps(ctx.getSource())))
						.then(ClientCommands.literal("status")
								.executes(ctx -> sendStatus(ctx.getSource()))))
				.then(ClientCommands.literal("log")
						.executes(ctx -> sendStatus(ctx.getSource()))
						.then(ClientCommands.literal("toggle")
								.executes(ctx -> {
									boolean enabled = ChatLogCleanFeature.toggleEnabled();
									ctx.getSource().sendFeedback(prefix()
											.append(Component.literal("聊天 Log 圖片／頭像淨化已").withStyle(ChatFormatting.WHITE))
											.append(Component.literal(enabled ? "開啟" : "關閉")
													.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
									return 1;
								}))
						.then(ClientCommands.literal("status")
								.executes(ctx -> sendStatus(ctx.getSource())))
						.then(ClientCommands.literal("debug")
								.executes(ctx -> {
									boolean debug = ChatLogCleanFeature.toggleDebugEnabled();
									ctx.getSource().sendFeedback(prefix()
											.append(Component.literal("聊天 Log 除錯紀錄已").withStyle(ChatFormatting.WHITE))
											.append(Component.literal(debug ? "開啟" : "關閉")
													.withStyle(debug ? ChatFormatting.GREEN : ChatFormatting.RED))
											.append(Component.literal(debug ? "（原始 Component 結構將寫入 latest.log）" : "")
													.withStyle(ChatFormatting.GRAY)));
									return 1;
								})));

		dispatcher.register(root);
	}

	private static int refreshPublicWarps(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("正在更新公傳點清單...").withStyle(ChatFormatting.GRAY)));
		Minecraft client = source.getClient();
		PublicWarpSuggestionFeature.refreshNow().thenAccept(result -> {
			client.execute(() -> {
				MutableComponent msg = prefix().append(
						Component.literal(result.success()
								? "公傳點清單更新完成，共 " + result.count() + " 個活躍公傳點"
								: "公傳點清單更新失敗：" + result.message())
								.withStyle(result.success() ? ChatFormatting.GREEN : ChatFormatting.RED));
				client.gui.hud.getChat().addClientSystemMessage(msg);
			});
		});
		return 1;
	}

	private static int sendHelp(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("可用指令（亦可使用 /ctools）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - /ctools public toggle : 開關 /to by 公傳點離線補全").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools public refresh : 立即重新抓取活躍公傳點清單").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools public status : 查看伺服器與公傳點補全狀態").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools log toggle : 開關聊天 Log 圖片／頭像淨化").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools log status : 查看聊天 Log 淨化與伺服器狀態").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools log debug : 開關聊天 Log 原始 Component 除錯紀錄").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int sendStatus(FabricClientCommandSource source) {
		CatnipServerState state = CatnipServerTracker.getCurrentState();
		CatnipServer server = state.server();
		String rawAddress = CatnipServerTracker.getCurrentRawAddress();
		String addressDisplay = rawAddress.isEmpty() ? "無" : rawAddress;
		String apiUrl = state.publicsApiUrl();
		long fetchedAt = PublicWarpSuggestionFeature.getLastFetchedAtMs();
		String fetchedDisplay = fetchedAt > 0L
				? Math.max(0L, (System.currentTimeMillis() - fetchedAt) / 1000L) + " 秒前"
				: "尚未更新";
		String lastError = PublicWarpSuggestionFeature.getLastError();

		source.sendFeedback(prefix().append(Component.literal("目前狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 伺服器: " + server.displayName() + " (" + addressDisplay + ")").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 環境: " + state.environmentDisplayName()).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 公傳點補全開關: " + (PublicWarpSuggestionFeature.isEnabled() ? "開啟" : "關閉")).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 聊天 Log 淨化開關: " + (ChatLogCleanFeature.isEnabled() ? "開啟" : "關閉")).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 聊天 Log 除錯紀錄: " + (ChatLogCleanFeature.isDebugEnabled() ? "開啟" : "關閉")).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 快取公傳點數量: " + PublicWarpSuggestionFeature.getCachedCount()).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - API 來源: " + (apiUrl != null ? apiUrl : "無")).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 上次更新時間: " + fetchedDisplay).withStyle(ChatFormatting.GRAY));
		if (!lastError.isEmpty()) {
			source.sendFeedback(Component.literal(" - 最近錯誤: " + lastError).withStyle(ChatFormatting.RED));
		}
		return 1;
	}

	private static MutableComponent prefix() {
		return Component.literal("[CatnipTools] ").withStyle(ChatFormatting.GREEN);
	}
}
