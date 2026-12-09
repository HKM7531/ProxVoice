package proxvoice.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import proxvoice.Mix;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class VoiceScreen extends Screen {
	private static final int WIDTH = 260, ROW = 24;
	private final @Nullable Screen parent;
	private int top, gaugeY;

	VoiceScreen(@Nullable Screen parent) {
		super(Component.translatable("proxvoice.title"));
		this.parent = parent;
		Audio.reset(); // retry devices that failed to open earlier
	}

	@Override
	protected void init() {
		Settings settings = Settings.INSTANCE;
		int x = (width - WIDTH) / 2, half = (WIDTH - 4) / 2;
		int y = top = Math.max(22, height / 2 - 96);

		addRenderableWidget(Button.builder(ProxVoiceClient.micLabel(), button -> {
			ProxVoiceClient.toggleMic();
			rebuildWidgets();
		}).bounds(x, y, half, 20).build());
		addRenderableWidget(Button.builder(ProxVoiceClient.headsetLabel(), button -> {
			ProxVoiceClient.toggleHeadset();
			rebuildWidgets();
		}).bounds(x + half + 4, y, half, 20).build());

		deviceButton(x, y += ROW, "proxvoice.input", true, settings.inputDevice, name -> settings.inputDevice = name);
		deviceButton(x, y += ROW, "proxvoice.output", false, settings.outputDevice, name -> settings.outputDevice = name);

		addRenderableWidget(new Slider(x, y += ROW, WIDTH, settings.micGain, 4,
				v -> Slider.percent("proxvoice.gain", v), v -> settings.micGain = (float) v));
		addRenderableWidget(new Slider(x, y += ROW, WIDTH, settings.threshold, 1,
				v -> Slider.percent("proxvoice.threshold", v), v -> settings.threshold = (float) v));
		gaugeY = y += ROW;

		addRenderableWidget(Button.builder(Component.translatable("proxvoice.players"),
				button -> minecraft.gui.setScreen(new PlayersScreen(this))).bounds(x, y += ROW, WIDTH, 20).build())
				.active = minecraft.getConnection() != null;
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).bounds(x, y + ROW, WIDTH, 20).build());
	}

	private void deviceButton(int x, int y, String key, boolean recording, String current, Consumer<String> set) {
		List<String> names = new ArrayList<>();
		names.add("");
		names.addAll(Audio.devices(recording).keySet());
		addRenderableWidget(CycleButton.<String>builder(
						name -> name.isEmpty() ? Component.translatable("proxvoice.default") : Component.literal(name),
						names.contains(current) ? current : "")
				.withValues(names)
				.create(x, y, WIDTH, 20, Component.translatable(key), (button, name) -> {
					set.accept(name);
					Audio.reset();
				}));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.centeredText(font, title, width / 2, top - 14, 0xFFFFFFFF);

		// Mic gauge: green above the send threshold, gray below, white line at the threshold.
		int x = (width - WIDTH) / 2;
		float meter = Mix.meter(Audio.level), threshold = Settings.INSTANCE.threshold;
		graphics.fill(x, gaugeY + 4, x + WIDTH, gaugeY + 16, 0xFF202020);
		graphics.fill(x + 1, gaugeY + 5, x + 1 + Math.round(meter * (WIDTH - 2)), gaugeY + 15,
				meter >= threshold ? 0xFF3CC85A : 0xFF808080);
		int mark = x + 1 + Math.round(threshold * (WIDTH - 3));
		graphics.fill(mark, gaugeY + 3, mark + 1, gaugeY + 17, 0xFFFFFFFF);
	}

	@Override
	public void removed() {
		Settings.INSTANCE.save();
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}
}
