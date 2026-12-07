package ice.catniptools.command;

import org.jspecify.annotations.NonNull;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ice.catniptools.feature.knowledge.KnowledgeGuideFeature;
import ice.catniptools.server.CatnipServer;
import ice.catniptools.server.CatnipServerTracker;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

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
				.then(ClientCommands.literal("knowledge")
						.executes(ctx -> sendStatus(ctx.getSource()))
						.then(ClientCommands.literal("toggle")
								.executes(ctx -> {
									boolean enabled = KnowledgeGuideFeature.toggleEnabled();
									ctx.getSource().sendFeedback(prefix()
											.append(Component.literal("知識引導轉聊天欄已")
													.withStyle(ChatFormatting.WHITE))
											.append(Component.literal(enabled ? "開啟" : "關閉")
													.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
									return 1;
								}))
						.then(ClientCommands.literal("status")
								.executes(ctx -> sendStatus(ctx.getSource())))
						.then(ClientCommands.literal("debug")
								.executes(ctx -> {
									boolean debug = KnowledgeGuideFeature.toggleDebug();
									ctx.getSource().sendFeedback(prefix()
											.append(Component.literal("知識引導除錯模式已")
													.withStyle(ChatFormatting.WHITE))
											.append(Component.literal(debug ? "開啟" : "關閉")
													.withStyle(debug ? ChatFormatting.YELLOW : ChatFormatting.GRAY)));
									return 1;
								})));

		dispatcher.register(root);
	}

	private static int sendHelp(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("可用指令（亦可使用 /ctools）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - /ctools knowledge toggle : 開關知識引導轉聊天欄").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools knowledge status : 查看伺服器與知識引導狀態").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /ctools knowledge debug : 開關除錯記錄").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int sendStatus(FabricClientCommandSource source) {
		CatnipServer server = CatnipServerTracker.getCurrentServer();
		String rawAddress = CatnipServerTracker.getCurrentRawAddress();
		String addressDisplay = rawAddress.isEmpty() ? "無" : rawAddress;
		Minecraft client = source.getClient();
		String currentDim = client != null && client.level != null
				? client.level.dimension().identifier().toString()
				: "無";

		source.sendFeedback(prefix().append(Component.literal("目前狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 伺服器: " + server.displayName() + " (" + addressDisplay + ")").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 目前維度: " + currentDim).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 功能開關: " + (KnowledgeGuideFeature.isEnabled() ? "開啟" : "關閉")).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 知識引導狀態: " + KnowledgeGuideFeature.getStateName()
				+ "（記錄維度: " + KnowledgeGuideFeature.getKnowledgeDimensionName() + "）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 除錯模式: " + (KnowledgeGuideFeature.isDebug() ? "開啟" : "關閉")).withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static MutableComponent prefix() {
		return Component.literal("[CatnipTools] ").withStyle(ChatFormatting.GREEN);
	}
}
