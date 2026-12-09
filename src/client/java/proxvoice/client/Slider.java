package proxvoice.client;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/** Slider over 0..max. */
final class Slider extends AbstractSliderButton {
	private final double max;
	private final DoubleFunction<Component> label;
	private final DoubleConsumer onChange;

	Slider(int x, int y, int width, double current, double max, DoubleFunction<Component> label, DoubleConsumer onChange) {
		super(x, y, width, 20, label.apply(current), Math.clamp(current / max, 0, 1));
		this.max = max;
		this.label = label;
		this.onChange = onChange;
	}

	@Override
	protected void updateMessage() {
		setMessage(label.apply(value * max));
	}

	@Override
	protected void applyValue() {
		onChange.accept(value * max);
	}

	static Component percent(String key, double fraction) {
		return Component.translatable(key, Math.round(fraction * 100));
	}
}
