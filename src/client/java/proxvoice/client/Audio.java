package proxvoice.client;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusException;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import org.lwjgl.sdl.SDL_AudioSpec;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import proxvoice.Hooks;
import proxvoice.Mix;
import proxvoice.ProxVoice;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.lwjgl.sdl.SDLAudio.*;
import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLInit.SDL_INIT_AUDIO;
import static org.lwjgl.sdl.SDLInit.SDL_InitSubSystem;
import static org.lwjgl.sdl.SDLStdinc.SDL_free;

/**
 * Microphone and speakers through the SDL3 that ships with the game. Client thread only.
 * shortcut: the mic is drained once per client tick (50 ms), move to its own thread if latency or low-FPS stutter bothers.
 */
final class Audio {
	/** Mono 16-bit, as captured; playback is stereo and twice this. */
	private static final int FRAME_BYTES = Mix.FRAME * 2;
	/** Silence queued before a speaker starts, to absorb tick-sized bursts. */
	private static final int PREBUFFER_BYTES = FRAME_BYTES * 2 * 5;
	private static final int MAX_QUEUED_BYTES = FRAME_BYTES * 25;
	private static final int MAX_PLAYBACK_BYTES = MAX_QUEUED_BYTES * 2;
	/** Frames still sent after the voice drops below the threshold, so word endings survive. */
	private static final int HANGOVER = 15;

	private record Speaker(long stream, OpusDecoder decoder, Hooks.LowPass filter) {
	}

	private static final Map<UUID, Speaker> SPEAKERS = new HashMap<>();
	private static final ByteBuffer BUFFER = MemoryUtil.memAlloc(FRAME_BYTES * 2);
	// Reused every frame; the client thread is the only user.
	private static final short[] MIC_PCM = new short[Mix.FRAME], PLAY_PCM = new short[Mix.FRAME], STEREO = new short[Mix.FRAME * 2];
	private static final byte[] PACKET = new byte[Mix.MAX_PACKET];
	private static final ByteBuffer SILENCE = MemoryUtil.memCalloc(PREBUFFER_BYTES);
	private static boolean initialized, micFailed, outputFailed;
	private static long mic;
	private static int output;
	private static OpusEncoder encoder;
	private static int hangover;
	/** Latest mic peak 0..1 after gain, for the gauge. */
	static float level;

	private static boolean init() {
		if (!initialized) {
			initialized = SDL_InitSubSystem(SDL_INIT_AUDIO);
			if (!initialized) ProxVoice.LOG.warn("SDL audio unavailable: {}", SDL_GetError());
		}
		return initialized;
	}

	/** Device name to SDL id. */
	static Map<String, Integer> devices(boolean recording) {
		Map<String, Integer> result = new LinkedHashMap<>();
		if (!init()) return result;
		IntBuffer ids = recording ? SDL_GetAudioRecordingDevices() : SDL_GetAudioPlaybackDevices();
		if (ids == null) return result;
		for (int i = 0; i < ids.limit(); i++) {
			String name = SDL_GetAudioDeviceName(ids.get(i));
			if (name != null) result.put(name, ids.get(i));
		}
		SDL_free(ids);
		return result;
	}

	private static SDL_AudioSpec spec(MemoryStack stack, int channels) {
		return SDL_AudioSpec.calloc(stack).format(SDL_AUDIO_S16).channels(channels).freq(Mix.RATE);
	}

	/** Reads the mic; {@code transmit} sends what passes the threshold to the server. */
	static void capture(boolean open, boolean transmit) {
		if (!open || micFailed || !init()) {
			closeMic();
			return;
		}
		Settings settings = Settings.INSTANCE;
		if (mic == 0) {
			int device = devices(true).getOrDefault(settings.inputDevice, SDL_AUDIO_DEVICE_DEFAULT_RECORDING);
			try (MemoryStack stack = MemoryStack.stackPush()) {
				mic = SDL_OpenAudioDeviceStream(device, spec(stack, 1), null, 0);
			}
			if (mic == 0 || !SDL_ResumeAudioStreamDevice(mic)) {
				ProxVoice.LOG.warn("Could not open microphone: {}", SDL_GetError());
				closeMic();
				micFailed = true;
				return;
			}
			ProxVoice.LOG.info("Microphone opened");
		}
		// Drop stale audio after a freeze instead of sending it late.
		if (SDL_GetAudioStreamAvailable(mic) > MAX_QUEUED_BYTES) SDL_ClearAudioStream(mic);
		short[] pcm = MIC_PCM;
		while (SDL_GetAudioStreamAvailable(mic) >= FRAME_BYTES) {
			BUFFER.clear().limit(FRAME_BYTES);
			if (SDL_GetAudioStreamData(mic, BUFFER) != FRAME_BYTES) break;
			BUFFER.asShortBuffer().get(pcm);
			level = Mix.amplify(pcm, settings.micGain);
			if (Mix.meter(level) >= settings.threshold) hangover = HANGOVER;
			else if (hangover > 0) hangover--;
			if (transmit && hangover > 0) send(pcm);
		}
	}

	private static void send(short[] pcm) {
		try {
			if (encoder == null) {
				encoder = new OpusEncoder(Mix.RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
				encoder.setBitrate(32000);
			}
			byte[] packet = PACKET;
			int length = encoder.encode(pcm, 0, Mix.FRAME, packet, 0, packet.length);
			ClientPlayNetworking.send(new ProxVoice.Mic(Arrays.copyOf(packet, length)));
			Speaking.sent();
		} catch (OpusException e) {
			ProxVoice.LOG.warn("Opus encode failed", e);
		}
	}

	static void play(ProxVoice.Voice voice) {
		Settings settings = Settings.INSTANCE;
		if (settings.deafened || outputFailed || !init()) return;
		if (output == 0) {
			int device = devices(false).getOrDefault(settings.outputDevice, SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK);
			try (MemoryStack stack = MemoryStack.stackPush()) {
				output = SDL_OpenAudioDevice(device, spec(stack, 2));
			}
			if (output == 0) {
				ProxVoice.LOG.warn("Could not open speakers: {}", SDL_GetError());
				outputFailed = true;
				return;
			}
		}
		try {
			Speaker speaker = SPEAKERS.get(voice.speaker());
			if (speaker == null) {
				long stream;
				try (MemoryStack stack = MemoryStack.stackPush()) {
					stream = SDL_CreateAudioStream(spec(stack, 2), spec(stack, 2));
				}
				if (stream == 0 || !SDL_BindAudioStream(output, stream)) {
					ProxVoice.LOG.warn("Could not create voice stream: {}", SDL_GetError());
					if (stream != 0) SDL_DestroyAudioStream(stream);
					return;
				}
				speaker = new Speaker(stream, new OpusDecoder(Mix.RATE, 1), new Hooks.LowPass());
				SPEAKERS.put(voice.speaker(), speaker);
			}
			short[] pcm = PLAY_PCM;
			int samples = speaker.decoder().decode(voice.opus(), 0, voice.opus().length, pcm, 0, Mix.FRAME, false);
			if (Hooks.isMuffled()) speaker.filter().apply(pcm, samples, Hooks.muffleCutoff, Mix.RATE);
			Hooks.pcm(voice.speaker(), pcm, samples);
			Speaking.heard(voice.speaker());
			float volume = settings.volumes.getOrDefault(voice.speaker().toString(), 1f);
			SDL_SetAudioStreamGain(speaker.stream(), Math.clamp(voice.gain(), 0, 1) * Math.clamp(volume, 0, 2));
			int queued = SDL_GetAudioStreamQueued(speaker.stream());
			if (queued > MAX_PLAYBACK_BYTES) SDL_ClearAudioStream(speaker.stream());
			if (queued == 0 || queued > MAX_PLAYBACK_BYTES) SDL_PutAudioStreamData(speaker.stream(), SILENCE);
			short[] stereo = STEREO;
			Mix.stereo(pcm, samples, Math.clamp(voice.pan(), -1, 1), stereo);
			BUFFER.clear();
			BUFFER.asShortBuffer().put(stereo, 0, samples * 2);
			BUFFER.limit(samples * 4);
			SDL_PutAudioStreamData(speaker.stream(), BUFFER);
		} catch (Exception | AssertionError e) {
			// The bytes come from another player's client; a bad frame must not crash the game.
			ProxVoice.LOG.debug("Dropped bad voice frame from {}", voice.speaker(), e);
		}
	}

	private static void closeMic() {
		if (mic != 0) SDL_DestroyAudioStream(mic);
		mic = 0;
		level = 0;
		hangover = 0;
	}

	static void closeOutput() {
		SPEAKERS.values().forEach(s -> SDL_DestroyAudioStream(s.stream()));
		SPEAKERS.clear();
		if (output != 0) SDL_CloseAudioDevice(output);
		output = 0;
	}

	/** Close everything so the next use reopens with the current device settings. */
	static void reset() {
		closeMic();
		closeOutput();
		retry();
	}

	/** Try again devices that failed to open, without cutting what is playing. */
	static void retry() {
		micFailed = outputFailed = false;
	}
}
