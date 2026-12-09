package proxvoice.client;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import proxvoice.Mix;
import proxvoice.ProxVoice;

import java.util.Arrays;

/** The second player of the e2e check: streams a quiet tone, 50 frames a second, instead of a microphone. */
public final class Guest implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		if (!Boolean.getBoolean("proxvoice.guest")) return;
		try {
			var encoder = new OpusEncoder(Mix.RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
			short[] pcm = new short[Mix.FRAME];
			for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (300 * Math.sin(2 * Math.PI * 400 * i / Mix.RATE));
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (client.getConnection() == null || !ClientPlayNetworking.canSend(ProxVoice.Mic.TYPE)) return;
				try {
					for (int n = 0; n < 2; n++) { // two to three frames per 50 ms tick
						byte[] packet = new byte[Mix.MAX_PACKET];
						int length = encoder.encode(pcm, 0, Mix.FRAME, packet, 0, packet.length);
						ClientPlayNetworking.send(new ProxVoice.Mic(Arrays.copyOf(packet, length)));
					}
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			});
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}
}
