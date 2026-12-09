package ice.catniptools.mixin;

import com.mojang.brigadier.suggestion.Suggestions;
import ice.catniptools.feature.publicwarp.PublicWarpSuggestionFeature;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;

/**
 * Augments pending command suggestions for {@code /to by <player>} with offline public warp owners.
 */
@Mixin(CommandSuggestions.class)
public abstract class CommandSuggestionsMixin {
	@Shadow
	@Final
	private EditBox input;

	@Shadow
	@Nullable
	private CompletableFuture<Suggestions> pendingSuggestions;

	@Inject(
			method = "updateCommandInfo",
			at = @At(
					value = "FIELD",
					target = "Lnet/minecraft/client/gui/components/CommandSuggestions;pendingSuggestions:Ljava/util/concurrent/CompletableFuture;",
					opcode = Opcodes.PUTFIELD,
					ordinal = 0,
					shift = At.Shift.AFTER
			)
	)
	private void catniptools$augmentPublicWarpSuggestions(CallbackInfo ci) {
		if (this.pendingSuggestions == null) {
			return;
		}
		String fullInput = this.input.getValue();
		int cursor = this.input.getCursorPosition();
		this.pendingSuggestions = PublicWarpSuggestionFeature.augmentSuggestions(
				fullInput,
				cursor,
				this.pendingSuggestions,
				candidate -> this.pendingSuggestions == candidate
						&& this.input.getValue().equals(fullInput)
						&& this.input.getCursorPosition() == cursor
		);
	}
}
