package proxvoice;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

public final class ProxVoice implements ModInitializer {
	public static final String ID = "proxvoice";
	public static final Logger LOG = LoggerFactory.getLogger(ID);

	/** Client to server: one Opus frame from the microphone. */
	public record Mic(byte[] opus) implements CustomPacketPayload {
		public static final Type<Mic> TYPE = new Type<>(Identifier.fromNamespaceAndPath(ID, "mic"));
		static final StreamCodec<RegistryFriendlyByteBuf, Mic> CODEC = StreamCodec.composite(
				ByteBufCodecs.byteArray(Mix.MAX_PACKET), Mic::opus, Mic::new);

		@Override
		public Type<Mic> type() {
			return TYPE;
		}
	}

	/** Server to client: another player's frame, how loud it is and from which side. */
	public record Voice(UUID speaker, float gain, float pan, byte[] opus) implements CustomPacketPayload {
		public static final Type<Voice> TYPE = new Type<>(Identifier.fromNamespaceAndPath(ID, "voice_stereo"));
		static final StreamCodec<RegistryFriendlyByteBuf, Voice> CODEC = StreamCodec.composite(
				UUIDUtil.STREAM_CODEC, Voice::speaker,
				ByteBufCodecs.FLOAT, Voice::gain,
				ByteBufCodecs.FLOAT, Voice::pan,
				ByteBufCodecs.byteArray(Mix.MAX_PACKET), Voice::opus,
				Voice::new);

		@Override
		public Type<Voice> type() {
			return TYPE;
		}
	}

	private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("proxvoice-server.properties");
	private static Mix.Mode mode = Mix.Mode.DISTANCE;
	private static int maxDistance = 48;

	// A client talks at 50 frames/s; the slack covers bursts after a lag spike.
	private static final double FRAMES_PER_SECOND = 60, BURST = 30;
	private static final Map<UUID, double[]> BUDGET = new HashMap<>();

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(Mic.TYPE, Mic.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Voice.TYPE, Voice.CODEC);
		load();
		ServerPlayNetworking.registerGlobalReceiver(Mic.TYPE, (payload, context) -> relay(context.player(), payload.opus()));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> BUDGET.remove(handler.player.getUUID()));
		CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> {
			var command = Commands.literal(ID)
					.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
					.executes(c -> report(c.getSource()))
					.then(Commands.literal("maxdistance").then(Commands.argument("blocks", IntegerArgumentType.integer(1, 10000)).executes(c -> {
						maxDistance = IntegerArgumentType.getInteger(c, "blocks");
						save();
						return report(c.getSource());
					})));
			for (Mix.Mode value : Mix.Mode.values()) {
				command.then(Commands.literal("mode").then(Commands.literal(name(value)).executes(c -> {
					mode = value;
					save();
					return report(c.getSource());
				})));
			}
			dispatcher.register(command);
		});
	}

	private static void relay(ServerPlayer speaker, byte[] opus) {
		if (!allow(speaker.getUUID())) return;
		Hooks.frame(speaker, opus);
		for (ServerPlayer listener : speaker.level().getServer().getPlayerList().getPlayers()) {
			if (listener == speaker || !ServerPlayNetworking.canSend(listener, Voice.TYPE)) continue;
			boolean sameLevel = listener.level() == speaker.level();
			float gain = Hooks.gain(speaker, listener, Mix.gain(mode, sameLevel, listener.distanceTo(speaker), maxDistance));
			if (gain <= 0) continue;
			// Global voice, or a voice a hook carries to another dimension, has no direction: it stays centered.
			float pan = mode == Mix.Mode.GLOBAL || !sameLevel ? 0 : Mix.pan(speaker.getX() - listener.getX(),
					speaker.getY() - listener.getY(), speaker.getZ() - listener.getZ(), listener.getYRot());
			ServerPlayNetworking.send(listener, new Voice(speaker.getUUID(), gain, pan, opus));
		}
	}

	private static boolean allow(UUID player) {
		double now = System.nanoTime() / 1e9;
		double[] bucket = BUDGET.computeIfAbsent(player, k -> new double[]{BURST, now});
		bucket[0] = Math.min(BURST, bucket[0] + (now - bucket[1]) * FRAMES_PER_SECOND);
		bucket[1] = now;
		if (bucket[0] < 1) return false;
		bucket[0]--;
		return true;
	}

	private static int report(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("[proxvoice] mode=" + name(mode) + ", maxdistance=" + maxDistance), false);
		return 1;
	}

	private static String name(Mix.Mode value) {
		return value.name().toLowerCase(Locale.ROOT);
	}

	private static void load() {
		if (!Files.exists(CONFIG)) {
			save();
			return;
		}
		Properties properties = new Properties();
		try (var reader = Files.newBufferedReader(CONFIG)) {
			properties.load(reader);
		} catch (IOException e) {
			LOG.warn("Could not read {}, using defaults", CONFIG, e);
			return;
		}
		// Each value is read on its own, so one typo does not discard the other.
		try {
			maxDistance = Math.clamp(Integer.parseInt(properties.getProperty("maxdistance", "48").trim()), 1, 10000);
		} catch (NumberFormatException e) {
			LOG.warn("Bad maxdistance in {}, using {}", CONFIG, maxDistance);
		}
		try {
			mode = Mix.Mode.valueOf(properties.getProperty("mode", "distance").trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			LOG.warn("Bad mode in {}, using {}", CONFIG, name(mode));
		}
	}

	private static void save() {
		try (var writer = Files.newBufferedWriter(CONFIG)) {
			writer.write("# mode: global (everyone, any dimension), area (same volume within maxdistance), distance (fades within maxdistance)\n");
			writer.write("mode=" + name(mode) + "\nmaxdistance=" + maxDistance + "\n");
		} catch (IOException e) {
			LOG.warn("Could not save {}", CONFIG, e);
		}
	}
}
