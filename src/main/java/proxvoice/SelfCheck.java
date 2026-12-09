package proxvoice;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;

public final class SelfCheck {
	public static void main(String[] args) throws Exception {
		assert Mix.gain(Mix.Mode.GLOBAL, false, 9999, 48) == 1;
		assert Mix.gain(Mix.Mode.AREA, true, 47, 48) == 1 && Mix.gain(Mix.Mode.AREA, true, 48, 48) == 0 && Mix.gain(Mix.Mode.AREA, false, 0, 48) == 0;
		assert Mix.gain(Mix.Mode.DISTANCE, true, 0, 48) == 1 && Mix.gain(Mix.Mode.DISTANCE, true, 24, 48) == 0.5f;
		assert Mix.gain(Mix.Mode.DISTANCE, true, 99, 48) == 0 && Mix.gain(Mix.Mode.DISTANCE, false, 0, 48) == 0;
		// Facing south (yaw 0): west is on the right. Facing west (yaw 90): north is on the right.
		assert Mix.pan(-10, 0, 0, 0) == 1 && Mix.pan(10, 0, 0, 0) == -1 && Math.abs(Mix.pan(0, 0, 10, 0)) < 1e-6;
		assert Math.abs(Mix.pan(0, 0, -10, 90) - 1) < 1e-6 && Mix.pan(0, 10, 0, 0) == 0 && Mix.pan(0, 0, 0, 0) == 0;
		short[] both = new short[2];
		Mix.stereo(new short[]{1000}, 1, 0, both);
		assert both[0] == 1000 && both[1] == 1000;
		Mix.stereo(new short[]{1000}, 1, 1, both);
		assert both[0] == 200 && both[1] == 1000;
		Mix.stereo(new short[]{1000}, 1, -1, both);
		assert both[0] == 1000 && both[1] == 200;
		assert Mix.meter(0) == 0 && Mix.meter(1) == 1 && Math.abs(Mix.meter(0.001f)) < 1e-4;
		short[] loud = {20000, -20000, 100};
		assert Mix.amplify(loud, 4) == 1 && loud[0] == Short.MAX_VALUE && loud[1] == Short.MIN_VALUE && loud[2] == 400;

		// gain hooks: none = unchanged, chained in order, can raise 0, clamped to 0..1
		Hooks.onGain((s, l, g) -> {
			throw new IllegalStateException("a broken hook"); // must not stop the others
		});
		Hooks.muffledWhen(() -> {
			throw new IllegalStateException("a broken hook");
		});
		assert !Hooks.isMuffled();
		Hooks.muffledWhen(() -> false);
		assert Hooks.gain(null, null, 0.4f) == 0.4f;
		Hooks.onGain((s, l, g) -> g == 0 ? 0.5f : g);
		Hooks.onGain((s, l, g) -> g * 0.5f);
		assert Hooks.gain(null, null, 0) == 0.25f && Hooks.gain(null, null, 1) == 0.5f;
		Hooks.onGain((s, l, g) -> 7);
		assert Hooks.gain(null, null, 0.1f) == 1;
		Hooks.onGain((s, l, g) -> Float.NaN);
		assert Hooks.gain(null, null, 1) == 0;
		// low-pass: a 100 Hz tone passes, a 10 kHz tone is mostly removed, state carries across frames
		for (float[] tone : new float[][]{{100, 0.8f, 2}, {10000, 0.01f, 0.3f}}) {
			var lowPass = new Hooks.LowPass();
			short[] wave = new short[Mix.FRAME * 5];
			double peakIn = 0, peakOut = 0;
			for (int i = 0; i < wave.length; i++) wave[i] = (short) (10000 * Math.sin(2 * Math.PI * tone[0] * i / Mix.RATE));
			for (int f = 0; f < 5; f++) {
				short[] frame = java.util.Arrays.copyOfRange(wave, f * Mix.FRAME, (f + 1) * Mix.FRAME);
				lowPass.apply(frame, Mix.FRAME, 800, Mix.RATE);
				if (f >= 1) for (short v : frame) peakOut = Math.max(peakOut, Math.abs(v));
			}
			peakIn = 10000;
			assert peakOut / peakIn > tone[1] && peakOut / peakIn < tone[2] : tone[0] + " Hz -> " + peakOut / peakIn;
		}

		// Fake consumer of the three public hooks. The explicit types make build fail if a signature changes.
		Hooks.GainOverride gainHook = (net.minecraft.server.level.ServerPlayer s, net.minecraft.server.level.ServerPlayer l, float g) -> g;
		Hooks.FrameListener frameHook = (net.minecraft.server.level.ServerPlayer s, byte[] opus) -> opus[0] = 99; // must only change its own copy
		Hooks.PcmProcessor pcmHook = (java.util.UUID s, short[] pcm, int samples) -> pcm[0] = 7;
		float gainResult = gainHook.apply(null, null, 0.5f);
		assert gainResult == 0.5f;
		byte[] sent = {1, 2};
		short[] decoded = new short[Mix.FRAME];
		Hooks.frame(null, sent); // nothing registered: no-op
		Hooks.pcm(null, decoded, 1);
		assert sent[0] == 1 && decoded[0] == 0;
		Hooks.onFrame((net.minecraft.server.level.ServerPlayer s, byte[] opus) -> {
			throw new IllegalStateException("a broken hook");
		});
		Hooks.onFrame(frameHook);
		Hooks.processPcm((java.util.UUID s, short[] pcm, int samples) -> {
			throw new IllegalStateException("a broken hook");
		});
		Hooks.processPcm(pcmHook);
		Hooks.frame(null, sent);
		assert sent[0] == 1 : "frame hook must not change the relayed bytes";
		Hooks.pcm(null, decoded, 1);
		assert decoded[0] == 7 : "pcm hook must run after a broken one";

		var encoder = new OpusEncoder(Mix.RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
		encoder.setBitrate(32000);
		var decoder = new OpusDecoder(Mix.RATE, 1);
		short[] in = new short[Mix.FRAME], out = new short[Mix.FRAME];
		byte[] packet = new byte[Mix.MAX_PACKET];
		for (int frame = 0; frame < 5; frame++) {
			for (int i = 0; i < Mix.FRAME; i++) {
				in[i] = (short) (10000 * Math.sin(2 * Math.PI * 440 * (frame * Mix.FRAME + i) / Mix.RATE));
			}
			int length = encoder.encode(in, 0, Mix.FRAME, packet, 0, packet.length);
			assert length > 0 && length < 400 : length;
			assert decoder.decode(packet, 0, length, out, 0, Mix.FRAME, false) == Mix.FRAME;
		}
		assert Mix.amplify(out, 1) > 0.2f : "decoded audio is silent";
		System.out.println("self-check ok");
	}
}
