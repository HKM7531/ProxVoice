package proxvoice;

import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/** Registration points for game mods. Defaults leave Proxvoice behaving exactly as before. */
public final class Hooks {
	// Not ProxVoice.LOG: that class needs the game loaded, and SelfCheck runs without it.
	private static final Logger LOG = LoggerFactory.getLogger("proxvoice");

	private Hooks() {
	}

	/** Server: returns the gain this listener hears this speaker at; 0 drops the frame. */
	@FunctionalInterface
	public interface GainOverride {
		float apply(ServerPlayer speaker, ServerPlayer listener, float gain);
	}

	private static final List<GainOverride> OVERRIDES = new CopyOnWriteArrayList<>();

	/** Overrides run in registration order, each seeing the previous result. */
	public static void onGain(GainOverride override) {
		OVERRIDES.add(override);
	}

	private static final Set<Object> FAILED = ConcurrentHashMap.newKeySet();

	/**
	 * Result of the chain, 0..1 (NaN counts as 0). A hook may raise a gain of 0, e.g. a speaking tube.
	 * A hook that throws is skipped for that call, so one bug in a game mod cannot silence everyone.
	 */
	public static float gain(ServerPlayer speaker, ServerPlayer listener, float gain) {
		for (GainOverride override : OVERRIDES) {
			try {
				gain = override.apply(speaker, listener, gain);
			} catch (RuntimeException e) {
				if (FAILED.add(override)) LOG.warn("A gain hook threw; its result is skipped (logged once per hook)", e);
			}
		}
		return gain > 0 ? Math.min(gain, 1) : 0;
	}

	/**
	 * Server: a speaker's frame arrived, before it is relayed. Observe only; each call gets its own copy of the bytes.
	 * Called on the server thread (the packet receiver runs there), so keep it short.
	 */
	@FunctionalInterface
	public interface FrameListener {
		void accept(ServerPlayer speaker, byte[] opus);
	}

	private static final List<FrameListener> FRAME_LISTENERS = new CopyOnWriteArrayList<>();

	public static void onFrame(FrameListener listener) {
		FRAME_LISTENERS.add(listener);
	}

	/** Costs one empty-list check when nothing is registered. A listener that throws is skipped for that call. */
	public static void frame(ServerPlayer speaker, byte[] opus) {
		if (FRAME_LISTENERS.isEmpty()) return;
		for (FrameListener listener : FRAME_LISTENERS) {
			try {
				listener.accept(speaker, opus.clone());
			} catch (RuntimeException e) {
				if (FAILED.add(listener)) LOG.warn("A frame hook threw; it is skipped for that frame (logged once per hook)", e);
			}
		}
	}

	/**
	 * Client: edits a decoded voice frame (mono, Mix.RATE) in place, before it is panned and played.
	 * Called on the client's render thread (the packet receiver runs there), so keep it short.
	 * The pcm array is reused for every frame: do not keep a reference to it, copy what you need.
	 */
	@FunctionalInterface
	public interface PcmProcessor {
		void process(UUID speaker, short[] pcm, int samples);
	}

	private static final List<PcmProcessor> PROCESSORS = new CopyOnWriteArrayList<>();

	/** Processors run in registration order. Keep per-speaker state in your own map, keyed by the UUID. */
	public static void processPcm(PcmProcessor processor) {
		PROCESSORS.add(processor);
	}

	public static void pcm(UUID speaker, short[] pcm, int samples) {
		if (PROCESSORS.isEmpty()) return;
		for (PcmProcessor processor : PROCESSORS) {
			try {
				processor.process(speaker, pcm, samples);
			} catch (RuntimeException e) {
				if (FAILED.add(processor)) LOG.warn("A pcm hook threw; it is skipped for that frame (logged once per hook)", e);
			}
		}
	}

	/** @deprecated Use {@link #processPcm}; the muffle filter will leave Proxvoice. Kept so existing mods keep working. */
	@Deprecated
	private static volatile BooleanSupplier muffled = () -> false;
	/** @deprecated See {@link #muffledWhen}. */
	@Deprecated
	public static volatile float muffleCutoff = 800;

	private static boolean muffleFailed;

	/** @deprecated Use {@link #processPcm}. Client: true while the local player hears others muffled (low-pass). */
	@Deprecated
	public static void muffledWhen(BooleanSupplier supplier) {
		muffled = supplier;
		muffleFailed = false;
	}

	/** A supplier that throws counts as "not muffled", so voice keeps playing. */
	@Deprecated
	public static boolean isMuffled() {
		try {
			return muffled.getAsBoolean();
		} catch (RuntimeException e) {
			if (!muffleFailed) LOG.warn("The muffle hook threw; treating it as off (logged once)", e);
			muffleFailed = true;
			return false;
		}
	}

	/** @deprecated Copy this class into your mod and call it from {@link #processPcm}. One-pole low-pass; keep one per speaker. */
	@Deprecated
	public static final class LowPass {
		private float state;

		/** Filters in place; cutoff in Hz at the given sample rate. */
		public void apply(short[] pcm, int samples, float cutoff, int rate) {
			float a = (float) (1 - Math.exp(-2 * Math.PI * cutoff / rate));
			for (int i = 0; i < samples; i++) {
				state += a * (pcm[i] - state);
				pcm[i] = (short) Math.round(state);
			}
		}
	}
}
