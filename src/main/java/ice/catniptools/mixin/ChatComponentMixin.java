package ice.catniptools.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ice.catniptools.feature.chatlog.ChatLogCleanFeature;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Intercepts chat log serialization in {@link ChatComponent#logChatMessage} to clean
 * Catnip server prefixes, custom-font avatars, and image previews in log files only.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@WrapOperation(
			method = "logChatMessage",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/network/chat/Component;getString()Ljava/lang/String;"
			)
	)
	private String catniptools$cleanChatLogMessage(Component content, Operation<String> original) {
		String cleaned = ChatLogCleanFeature.isActive() ? ChatLogCleanFeature.formatForLog(content) : null;
		ChatLogCleanFeature.logDebugIfEnabled(content, cleaned);
		if (cleaned != null) {
			return cleaned;
		}
		return original.call(content);
	}
}
