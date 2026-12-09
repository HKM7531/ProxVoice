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

	/** -1 (left) .. 1 (right) for a speaker at offset (dx, dy, dz) from a listener facing yaw degrees. */
	public static float pan(double dx, double dy, double dz, float yaw) {
		double angle = Math.toRadians(yaw);
		// Yaw 0 faces +Z, which puts the listener's right hand towards -X.
		double right = -dx * Math.cos(angle) - dz * Math.sin(angle);
		// The floor of 1 block keeps a speaker standing inside you from jumping between ears.
		return (float) Math.clamp(right / Math.max(1, Math.sqrt(dx * dx + dy * dy + dz * dz)), -1, 1);
	}

	/** Interleaves mono into stereo, quieting the ear facing away; it keeps 20 % so it is never silent. */
	public static void stereo(short[] mono, int samples, float pan, short[] out) {
		float left = 1 - 0.8f * Math.max(0, pan), right = 1 + 0.8f * Math.min(0, pan);
		for (int i = 0; i < samples; i++) {
			out[2 * i] = (short) Math.round(mono[i] * left);
			out[2 * i + 1] = (short) Math.round(mono[i] * right);
		}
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
