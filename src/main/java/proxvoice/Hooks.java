package proxvoice;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/** Registration points for game mods. Defaults leave Proxvoice behaving exactly as before. */
public final class Hooks {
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

	/** Result of the chain, 0..1 (NaN counts as 0). A hook may raise a gain of 0, e.g. a speaking tube. */
	public static float gain(ServerPlayer speaker, ServerPlayer listener, float gain) {
		for (GainOverride override : OVERRIDES) gain = override.apply(speaker, listener, gain);
		return gain > 0 ? Math.min(gain, 1) : 0;
	}

	/** Client: true while the local player hears others muffled (low-pass). Set by the game mod. */
	private static volatile BooleanSupplier muffled = () -> false;
	/** Cutoff of the muffle filter in Hz. */
	public static volatile float muffleCutoff = 800;

	public static void muffledWhen(BooleanSupplier supplier) {
		muffled = supplier;
	}

	public static boolean isMuffled() {
		return muffled.getAsBoolean();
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
