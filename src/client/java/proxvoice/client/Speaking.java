package proxvoice.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import proxvoice.ProxVoice;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Who is heard (or heard from us) right now, and the hotbar icon for our own mic. Client thread only. */
public final class Speaking {
	/** A frame is 20 ms and arrives in 50 ms bursts; this keeps the icon steady between them. */
	private static final long HOLD_NANOS = 300_000_000L;
	private static final Map<UUID, Long> HEARD = new HashMap<>();
	private static long sent;

	/** What the hotbar shows for our own mic: nothing, a mic (sending), or a crossed-out mic (muted or headset off). */
	enum Icon {NONE, MIC, MUTED}

	private Speaking() {
	}

	static void heard(UUID speaker) {
		HEARD.put(speaker, System.nanoTime());
	}

	static void sent() {
		sent = System.nanoTime();
	}

	static void clear() {
		HEARD.clear();
		sent = 0;
	}

	public static boolean isHeard(UUID speaker) {
		Long at = HEARD.get(speaker);
		return at != null && System.nanoTime() - at < HOLD_NANOS;
	}

	static Icon icon(Settings settings) {
		if (settings.muted || settings.deafened) return Icon.MUTED;
		return sent != 0 && System.nanoTime() - sent < HOLD_NANOS ? Icon.MIC : Icon.NONE;
	}

	static void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, Identifier.fromNamespaceAndPath(ProxVoice.ID, "mic"), Speaking::draw);
	}

	private static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!ProxVoiceClient.voiceServer()) return;
		Icon icon = icon(Settings.INSTANCE);
		if (icon == Icon.NONE) return;
		// Left of the hotbar and of the off-hand slot (29 px wide).
		int x = g.guiWidth() / 2 - 91 - 29 - 14, y = g.guiHeight() - 20;
		int white = 0xFFFFFFFF;
		g.fill(x + 3, y, x + 6, y + 6, white); // capsule
		g.fill(x + 1, y + 4, x + 2, y + 7, white); // holder
		g.fill(x + 7, y + 4, x + 8, y + 7, white);
		g.fill(x + 1, y + 7, x + 8, y + 8, white);
		g.fill(x + 4, y + 8, x + 5, y + 10, white); // stem
		g.fill(x + 2, y + 10, x + 7, y + 11, white); // foot
		if (icon == Icon.MUTED) {
			for (int i = 0; i < 10; i++) g.fill(x + i - 1, y + 10 - i, x + i + 2, y + 12 - i, 0xFFFF2020);
		}
	}
}
