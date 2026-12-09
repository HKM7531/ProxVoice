package proxvoice;

import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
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

	private static final Set<GainOverride> FAILED = ConcurrentHashMap.newKeySet();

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

	/** Client: true while the local player hears others muffled (low-pass). Set by the game mod. */
	private static volatile BooleanSupplier muffled = () -> false;
	/** Cutoff of the muffle filter in Hz. */
	public static volatile float muffleCutoff = 800;

	private static boolean muffleFailed;

	public static void muffledWhen(BooleanSupplier supplier) {
		muffled = supplier;
		muffleFailed = false;
	}

	/** A supplier that throws counts as "not muffled", so voice keeps playing. */
	public static boolean isMuffled() {
		try {
			return muffled.getAsBoolean();
		} catch (RuntimeException e) {
			if (!muffleFailed) LOG.warn("The muffle hook threw; treating it as off (logged once)", e);
			muffleFailed = true;
			return false;
		}
	}

	/** One-pole low-pass; keep one per speaker, since it remembers the last sample. */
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
