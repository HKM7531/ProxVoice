package proxvoice.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.Comparator;
import java.util.List;

/** Per-player volume, 0 to 200 %. */
final class PlayersScreen extends Screen {
	private static final int WIDTH = 260, ROW = 24;
	private final Screen parent;
	private int page;
	private boolean empty;

	PlayersScreen(Screen parent) {
		super(Component.translatable("proxvoice.players"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		Settings settings = Settings.INSTANCE;
		List<PlayerInfo> players = minecraft.getConnection() == null ? List.of() : minecraft.getConnection().getOnlinePlayers().stream()
				.filter(p -> !p.getProfile().id().equals(minecraft.getUser().getProfileId()))
				.sorted(Comparator.comparing((PlayerInfo p) -> p.getProfile().name(), String.CASE_INSENSITIVE_ORDER))
				.toList();
		empty = players.isEmpty();

		int x = (width - WIDTH) / 2, perPage = Math.max(1, (height - 64) / ROW);
		int pages = Math.max(1, (players.size() + perPage - 1) / perPage);
		page = Math.clamp(page, 0, pages - 1);
		int y = 30;
		for (PlayerInfo player : players.subList(page * perPage, Math.min(players.size(), (page + 1) * perPage))) {
			String id = player.getProfile().id().toString(), name = player.getProfile().name();
			addRenderableWidget(new Slider(x, y, WIDTH, settings.volumes.getOrDefault(id, 1f), 2,
					v -> Component.literal(name + ": " + Math.round(v * 100) + "%"),
					v -> settings.volumes.put(id, (float) v)));
			y += ROW;
		}

		int bottom = height - 28;
		if (pages > 1) {
			addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1)).bounds(x, bottom, 20, 20).build()).active = page > 0;
			addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1)).bounds(x + WIDTH - 20, bottom, 20, 20).build()).active = page < pages - 1;
		}
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(x + 24, bottom, WIDTH - 48, 20).build());
	}

	private void turn(int by) {
		page += by;
		rebuildWidgets();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.centeredText(font, title, width / 2, 12, 0xFFFFFFFF);
		if (empty) graphics.centeredText(font, Component.translatable("proxvoice.players.empty"), width / 2, 40, 0xFFAAAAAA);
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
