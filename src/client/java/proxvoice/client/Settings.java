package proxvoice.client;

import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import proxvoice.ProxVoice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

final class Settings {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("proxvoice-client.json");
	static final Settings INSTANCE = load();

	/** Device names; empty means the system default. */
	String inputDevice = "", outputDevice = "";
	/** Mic gain 0..4. */
	float micGain = 1;
	/** Gauge position (0..1) below which nothing is sent. */
	float threshold = 0.35f;
	/** Muted until the player turns it on, so nobody is heard without opting in. */
	boolean muted = true, deafened;
	/** Player UUID to volume 0..2. */
	Map<String, Float> volumes = new HashMap<>();

	private static Settings load() {
		try {
			if (Files.exists(FILE)) {
				Settings read = new GsonBuilder().create().fromJson(Files.readString(FILE), Settings.class);
				if (read != null && read.volumes != null && read.inputDevice != null && read.outputDevice != null) return read;
			}
		} catch (IOException | RuntimeException e) {
			ProxVoice.LOG.warn("Could not read {}, using defaults", FILE, e);
		}
		return new Settings();
	}

	void save() {
		try {
			Files.writeString(FILE, new GsonBuilder().setPrettyPrinting().create().toJson(this));
		} catch (IOException e) {
			ProxVoice.LOG.warn("Could not save {}", FILE, e);
		}
	}
}
