package proxvoice.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import proxvoice.ProxVoice;

public final class ProxVoiceClient implements ClientModInitializer {
	private static boolean told;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ProxVoice.ID, "main"));
		KeyMapping settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.proxvoice.settings", InputConstants.KEY_V, category));
		KeyMapping micKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.proxvoice.mute", InputConstants.KEY_M, category));
		KeyMapping headsetKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.proxvoice.deafen", InputConstants.KEY_N, category));

		Speaking.register();
		ClientPlayNetworking.registerGlobalReceiver(ProxVoice.Voice.TYPE, (payload, context) -> Audio.play(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
			told = false;
			Audio.reset();
			Speaking.clear();
		}));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (settingsKey.consumeClick()) client.gui.setScreen(new VoiceScreen(client.gui.screen()));
			while (micKey.consumeClick()) {
				toggleMic();
				announce(client, micLabel());
			}
			while (headsetKey.consumeClick()) {
				toggleHeadset();
				announce(client, headsetLabel());
			}

			Settings settings = Settings.INSTANCE;
			boolean voiceServer = voiceServer();
			// Tell a muted player once per server, otherwise nobody hears them and they don't know why.
			if (voiceServer && !told && client.player != null) {
				told = true;
				if (settings.muted) announce(client, micLabel());
			}
			boolean transmit = voiceServer && !settings.muted && !settings.deafened;
			// The mic stays closed unless we are sending or the gauge is on screen.
			Audio.capture(transmit || client.gui.screen() instanceof VoiceScreen, transmit);
		});
	}

	/** Turning the mic on while deafened also turns the headset back on. */
	static void toggleMic() {
		Settings settings = Settings.INSTANCE;
		if (settings.deafened) settings.deafened = settings.muted = false;
		else settings.muted = !settings.muted;
		settings.save();
	}

	static void toggleHeadset() {
		Settings settings = Settings.INSTANCE;
		settings.deafened = !settings.deafened;
		if (settings.deafened) Audio.closeOutput();
		settings.save();
	}

	private static void announce(Minecraft client, Component message) {
		if (client.player != null) client.player.sendOverlayMessage(message);
	}

	/** Deafening also silences the mic. */
	static Component micLabel() {
		Settings settings = Settings.INSTANCE;
		return Component.translatable(settings.muted || settings.deafened ? "proxvoice.mic.off" : "proxvoice.mic.on");
	}

	static Component headsetLabel() {
		return Component.translatable(Settings.INSTANCE.deafened ? "proxvoice.headset.off" : "proxvoice.headset.on");
	}

	static boolean voiceServer() {
		return Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(ProxVoice.Mic.TYPE);
	}
}
