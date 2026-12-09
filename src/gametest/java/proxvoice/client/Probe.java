package proxvoice.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import org.lwjgl.sdl.SDLAudio;
import proxvoice.Hooks;
import proxvoice.ProxVoice;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * The host of the e2e check. Opens a LAN world, waits for the Guest client and checks, for each setup,
 * what the host hears: the volume of the speaker's stream, the side, and that something is queued to play.
 * The host faces yaw 0 (south); west of it is on its right.
 */
public final class Probe implements FabricClientGameTest {
	private static final float NONE = -1, ANY = Float.NaN;
	private static volatile float pan;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(client -> {
			Settings.INSTANCE.muted = true;
			Settings.INSTANCE.deafened = false;
			Settings.INSTANCE.volumes.clear();
			// Same as the real receiver, but remembers the side the server sent.
			ClientPlayNetworking.unregisterGlobalReceiver(ProxVoice.Voice.TYPE.id());
			ClientPlayNetworking.registerGlobalReceiver(ProxVoice.Voice.TYPE, (payload, ctx) -> {
				pan = payload.pan();
				Audio.play(payload);
			});
		});
		try (var world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runOnServer(s -> {
				s.setUsesAuthentication(false);
				if (!s.publishServer(MinecraftServer.MultiplayerScope.LAN, true, 25599)) throw new AssertionError("LAN failed");
			});
			ProxVoice.LOG.info("PROBE host ready");
			server.waitFor(s -> s.getPlayerList().getPlayerCount() == 2, 12000);
			context.waitTicks(100);
			server.runCommand("gamemode creative @a");
			server.runCommand("tp @a 0 -60 0 0 0");
			server.runCommand("proxvoice mode distance");
			server.runCommand("proxvoice maxdistance 48");

			check(context, server, "distance: 24 of 48 blocks, on the right", "tp Guest -24 -60 0", 0.5f, 1);
			check(context, server, "distance: on the left", "tp Guest 24 -60 0", 0.5f, -1);
			check(context, server, "distance: ahead", "tp Guest 0 -60 24", 0.5f, 0);
			check(context, server, "distance: beyond max", "tp Guest -100 -60 0", NONE, ANY);
			server.runCommand("proxvoice maxdistance 200");
			check(context, server, "distance: 100 of 200 blocks", "tp Guest -100 -60 0", 0.5f, 1);
			server.runCommand("proxvoice mode area");
			check(context, server, "area: full volume, still has a side", "tp Guest -60 -60 0", 1, 1);
			server.runCommand("proxvoice mode global");
			check(context, server, "global: full volume, centered", "tp Guest -10 -60 0", 1, 0);

			context.runOnClient(client -> client.getConnection().getOnlinePlayers().forEach(
					p -> Settings.INSTANCE.volumes.put(p.getProfile().id().toString(), 0.3f)));
			check(context, server, "player volume 30%", "tp Guest -10 -60 0", 0.3f, ANY);
			nameTag(context, "speaking guest has a note after the name", true);
			context.runOnClient(client -> ProxVoiceClient.toggleHeadset());
			check(context, server, "headset off", "tp Guest -10 -60 0", NONE, ANY);
			nameTag(context, "unheard guest has no note", false);
			hotbarIcon(context);
			context.runOnClient(client -> ProxVoiceClient.toggleHeadset());
			check(context, server, "headset on again", "tp Guest -10 -60 0", 0.3f, ANY);

			context.runOnClient(client -> Settings.INSTANCE.volumes.clear());
			Hooks.onGain((speaker, listener, gain) -> 0.25f); // cannot be removed, so it is the last check
			check(context, server, "hook overrides the volume", "tp Guest -10 -60 0", 0.25f, ANY);
			ProxVoice.LOG.info("PROBE ALL PASSED");
		}
	}

	/** {@code gain} NONE means nothing may be heard; a NaN {@code side} is not checked. */
	private static void check(ClientGameTestContext context, TestServerContext server, String what, String command, float gain, float side) {
		server.runCommand(command);
		context.waitTicks(10); // frames the server sent before the command may still be arriving
		context.runOnClient(client -> Audio.closeOutput()); // forget the previous speaker, so the next frame starts it fresh
		pan = ANY;
		context.waitTicks(30);
		float[] heard = context.computeOnClient(client -> speaker());
		// The sound card drains the queue as it plays, so look at the fullest of a few samples.
		for (int i = 0; i < 5; i++) {
			context.waitTicks(2);
			heard[1] = Math.max(heard[1], context.<float[], RuntimeException>computeOnClient(client -> speaker())[1]);
		}
		ProxVoice.LOG.info("PROBE {}: gain expected {} got {}, side expected {} got {}, queued {} bytes", what, gain, heard[0], side, pan, heard[1]);
		if (Math.abs(heard[0] - gain) > 0.02f) throw new AssertionError(what + ": gain");
		if (!Float.isNaN(side) && Math.abs(pan - side) > 0.02f) throw new AssertionError(what + ": side");
		if (gain != NONE && heard[1] < 3840) throw new AssertionError(what + ": nothing queued to play");
	}

	/** The name tag as the renderer builds it (through the mixin) for the Guest, which must or must not carry the note. */
	private static void nameTag(ClientGameTestContext context, String what, boolean note) {
		String tag = context.computeOnClient(client -> {
			var guest = client.level.players().stream().filter(p -> p != client.player).findFirst().orElseThrow();
			try {
				var method = EntityRenderer.class.getDeclaredMethod("getNameTag", Entity.class);
				method.setAccessible(true);
				return ((Component) method.invoke(client.getEntityRenderDispatcher().getRenderer(guest), guest)).getString();
			} catch (ReflectiveOperationException e) {
				throw new RuntimeException(e);
			}
		});
		ProxVoice.LOG.info("PROBE {}: name tag '{}'", what, tag);
		if (tag.contains("♪") != note) throw new AssertionError(what);
	}

	/**
	 * Which icon the hotbar would draw. The pixels themselves are not checked (the game test cannot read the frame),
	 * so the drawing is on the PR's list of things to look at in the game.
	 */
	private static void hotbarIcon(ClientGameTestContext context) {
		context.runOnClient(client -> {
			Settings s = Settings.INSTANCE;
			s.muted = false;
			s.deafened = false;
			Speaking.clear();
			expect(Speaking.icon(s), Speaking.Icon.NONE, "mic on, silent");
			Speaking.sent();
			expect(Speaking.icon(s), Speaking.Icon.MIC, "mic on, sending");
			s.muted = true;
			expect(Speaking.icon(s), Speaking.Icon.MUTED, "muted");
			s.muted = false;
			s.deafened = true;
			expect(Speaking.icon(s), Speaking.Icon.MUTED, "headset off");
			s.muted = true;
			s.deafened = true; // as the caller left it, so the next toggle turns the headset on
			Speaking.clear();
		});
	}

	private static void expect(Speaking.Icon got, Speaking.Icon want, String what) {
		ProxVoice.LOG.info("PROBE hotbar icon, {}: expected {} got {}", what, want, got);
		if (got != want) throw new AssertionError("hotbar icon: " + what);
	}

	/** Volume and queued bytes of the one speaker, or NONE if nobody is playing. Reads Audio's private state. */
	private static float[] speaker() {
		try {
			Field field = Audio.class.getDeclaredField("SPEAKERS");
			field.setAccessible(true);
			Map<?, ?> speakers = (Map<?, ?>) field.get(null);
			if (speakers.isEmpty()) return new float[]{NONE, 0};
			Object speaker = speakers.values().iterator().next();
			var stream = speaker.getClass().getDeclaredMethod("stream");
			stream.setAccessible(true);
			long handle = (long) stream.invoke(speaker);
			return new float[]{SDLAudio.SDL_GetAudioStreamGain(handle), SDLAudio.SDL_GetAudioStreamQueued(handle)};
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}
}
