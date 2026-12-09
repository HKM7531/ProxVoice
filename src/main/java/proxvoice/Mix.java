package proxvoice;

public final class Mix {
	/** 48 kHz mono, 20 ms frames. */
	public static final int RATE = 48000, FRAME = 960, MAX_PACKET = 1000;

	/** GLOBAL: everyone. AREA: full volume within max distance. DISTANCE: fades out towards max distance. */
	public enum Mode {
		GLOBAL, AREA, DISTANCE
	}

	/** How loud a listener hears a speaker; 0 means not at all. */
	public static float gain(Mode mode, boolean sameDimension, double distance, double max) {
		if (mode == Mode.GLOBAL) return 1;
		if (!sameDimension || distance >= max) return 0;
		return mode == Mode.AREA ? 1 : (float) (1 - distance / max);
	}

	/** Peak sample amplitude (0..1) to gauge position (0..1), covering -60 dB to 0 dB. */
	public static float meter(float peak) {
		return peak <= 0 ? 0 : (float) Math.clamp(1 + Math.log10(peak) / 3, 0, 1);
	}

	/** Applies mic gain in place with clipping and returns the peak (0..1). */
	public static float amplify(short[] pcm, float gain) {
		int peak = 0;
		for (int i = 0; i < pcm.length; i++) {
			pcm[i] = (short) Math.clamp(Math.round(pcm[i] * gain), Short.MIN_VALUE, Short.MAX_VALUE);
			peak = Math.max(peak, Math.abs(pcm[i]));
		}
		return Math.min(1, peak / 32767f);
	}
}
