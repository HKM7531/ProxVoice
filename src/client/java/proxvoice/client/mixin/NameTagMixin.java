package proxvoice.client.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import proxvoice.client.Speaking;

/** Puts a green note to the right of the name of a player we can hear right now. */
@Mixin(EntityRenderer.class)
abstract class NameTagMixin {
	@Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true)
	private void proxvoice$speaking(Entity entity, CallbackInfoReturnable<Component> cir) {
		Component name = cir.getReturnValue();
		if (name != null && entity instanceof Player && Speaking.isHeard(entity.getUUID())) {
			cir.setReturnValue(Component.empty().append(name).append(Component.literal(" ♪").withStyle(ChatFormatting.GREEN)));
		}
	}
}
