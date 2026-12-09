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
		assert Mix.meter(0) == 0 && Mix.meter(1) == 1 && Math.abs(Mix.meter(0.001f)) < 1e-4;
		short[] loud = {20000, -20000, 100};
		assert Mix.amplify(loud, 4) == 1 && loud[0] == Short.MAX_VALUE && loud[1] == Short.MIN_VALUE && loud[2] == 400;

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
