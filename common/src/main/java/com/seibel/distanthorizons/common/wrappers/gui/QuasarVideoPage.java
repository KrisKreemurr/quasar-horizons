/*
 *    This file is part of the Distant Horizons mod
 *    licensed under the GNU LGPL v3 License.
 */

package com.seibel.distanthorizons.common.wrappers.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.seibel.distanthorizons.api.enums.config.DisallowSelectingViaConfigGui;
import com.seibel.distanthorizons.common.wrappers.gui.classicConfig.ClassicConfigGUI;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.config.ConfigHandler;
import com.seibel.distanthorizons.core.config.types.AbstractConfigBase;
import com.seibel.distanthorizons.core.config.types.ConfigCategory;
import com.seibel.distanthorizons.core.config.types.ConfigEntry;
import com.seibel.distanthorizons.core.config.types.ConfigUIButton;
import com.seibel.distanthorizons.core.config.types.ConfigUiLinkedEntry;
import com.seibel.distanthorizons.core.util.AnnotationUtil;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Quasar MC: Distant Horizons' quick settings as a page of Quasium's Video Settings, in the
 * same two-column grid as its other pages. This replaces the small DH button next to FOV.
 * Below them, "Advanced Options": every category of DH's own config screens as a collapsible section on the same
 * page (click a category to expand it; subcategories nest the same way).
 * Called by name, so Quasium does not depend on Horizons.
 */
public final class QuasarVideoPage
{
	private static final int COLUMN = 150;
	private static final int ROW = 310;
	/** Categories expanded on the Advanced Options list (kept while the game runs). */
	private static final Set<String> EXPANDED = new HashSet<>();
	/** Not for players: the server's own settings, and DH's test screens. */
	private static final Set<String> SKIPPED = Set.of("server", "client.advanced.debugging.exampleConfigScreen");
	private static final String CONFIG = "distanthorizons.config.";
	private static final String PAGE = "distanthorizons.quasar.page.";

	private QuasarVideoPage() { }

	/**
	 * @param host    the screen the rows live in; DH's own screens return to it
	 * @param header  adds a section header
	 * @param big     adds a full-width row (unused here)
	 * @param small   adds a two-column row (the second widget may be null)
	 * @param rebuild rebuilds the host page (a preset changes other settings)
	 * @return nothing to tick (null)
	 */
	public static Runnable buildEmbeddedPage(Screen host, Consumer<Component> header,
			Consumer<AbstractWidget> big,
			BiConsumer<AbstractWidget, AbstractWidget> small,
			Runnable rebuild)
	{
		header.accept(Component.translatable(PAGE + "header"));
		small.accept(
				toggle(Config.Client.quickEnableRendering, "rendering"),
				new DistanceSlider(Config.Client.Advanced.Graphics.Quality.lodChunkRenderDistanceRadius));
		// a preset rewrites other settings, so the page is rebuilt to show them
		small.accept(
				cycle(Config.Client.qualityPresetSetting, "quality", rebuild),
				cycle(Config.Client.threadPresetSetting, "cpu", rebuild));
		small.accept(
				cycle(Config.Common.WorldGenerator.generatorPlan, "world_gen", null),
				cycle(Config.Common.WorldGenerator.showGenerationProgress, "gen_progress", null));

		small.accept(toggle(Config.Client.Advanced.Graphics.GenericRendering.enableCloudRendering, "clouds"), null);

		header.accept(Component.translatableWithFallback(PAGE + "advanced_section", "Advanced Options"));
		addCategory(destination(Config.Client.advanced), 0, big, small, rebuild);
		return null;
	}



	//==================//
	// advanced options //
	//==================//

	/** The category key whose entries a category button shows (DH's own screens open the same one). */
	private static String destination(ConfigCategory category)
	{
		String destination = category.getDestination();
		return destination != null ? destination : category.getNameAndCategory();
	}

	/** Every entry DH's screen for {@code category} would show, in its order; categories collapsible. */
	private static void addCategory(String category, int depth, Consumer<AbstractWidget> big,
			BiConsumer<AbstractWidget, AbstractWidget> small, Runnable rebuild)
	{
		List<AbstractConfigBase<?>> all = ConfigHandler.INSTANCE.configBaseList;
		for (AbstractConfigBase<?> base : all)
		{
			if (!base.getCategory().equals(category) || !base.getAppearance().showInGui)
			{
				continue;
			}
			try
			{
				if (base instanceof ConfigCategory)
				{
					String dest = destination((ConfigCategory) base);
					if (SKIPPED.contains(dest) || SKIPPED.contains(base.getNameAndCategory()) || dest.equals(category))
					{
						continue;
					}
					boolean open = EXPANDED.contains(dest);
					Component name = Component.translatable(CONFIG + base.getNameAndCategory());
					String indent = "  ".repeat(depth);
					Button button = Button.builder(Component.literal(indent + (open ? "\u25BC " : "\u25B6 ")).append(name), b ->
					{
						if (!EXPANDED.remove(dest))
						{
							EXPANDED.add(dest);
						}
						rebuild.run();
					}).width(ROW).build();
					big.accept(button);
					if (open && depth < 4)
					{
						addCategory(dest, depth + 1, big, small, rebuild);
					}
					continue;
				}
				AbstractConfigBase<?> target = base instanceof ConfigUiLinkedEntry ? ((ConfigUiLinkedEntry) base).get() : base;
				if (target instanceof ConfigUIButton)
				{
					ConfigUIButton action = (ConfigUIButton) target;
					big.accept(Button.builder(Component.translatable(CONFIG + target.getNameAndCategory()),
							b -> action.runAction()).width(ROW).build());
				}
				else if (target instanceof ConfigEntry)
				{
					addEntry((ConfigEntry<?>) target, big, small, rebuild);
				}
				// comments and spacers only decorate DH's own screens
			}
			catch (Throwable t)
			{
				// one odd entry must not take the whole page down
			}
		}
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void addEntry(ConfigEntry<?> entry, Consumer<AbstractWidget> big,
			BiConsumer<AbstractWidget, AbstractWidget> small, Runnable rebuild)
	{
		Component name = Component.translatable(CONFIG + entry.getNameAndCategory());
		Class<?> type = entry.getType();
		if (type == Boolean.class)
		{
			Button b = toggle((ConfigEntry<Boolean>) entry, name);
			b.setWidth(ROW);
			big.accept(b);
		}
		else if (type.isEnum())
		{
			Button b = cycle((ConfigEntry) entry, name, null);
			b.setWidth(ROW);
			big.accept(b);
		}
		else if ((type == Integer.class || type == Double.class || type == Float.class)
				&& entry.getMin() != null && entry.getMax() != null
				&& ((Number) entry.getMax()).doubleValue() - ((Number) entry.getMin()).doubleValue() <= 100_000)
		{
			big.accept(new NumberSlider((ConfigEntry<Number>) entry, name));
		}
		else if (type == Integer.class || type == Double.class || type == Float.class || type == String.class)
		{
			StringWidget label = new StringWidget(COLUMN, 20, name, Minecraft.getInstance().font);
			label.setTooltip(tooltip(entry));
			EditBox box = new EditBox(Minecraft.getInstance().font, COLUMN, 20, name);
			box.setMaxLength(256);
			box.setValue(String.valueOf(entry.get()));
			box.setTooltip(tooltip(entry));
			box.active = !entry.apiIsOverriding();
			box.setResponder(text ->
			{
				Object value = parse(type, text);
				boolean ok = value != null && ((ConfigEntry) entry).getValidity(value)
						== com.seibel.distanthorizons.core.config.types.enums.EConfigValidity.VALID;
				box.setTextColor(ok ? 0xFFE0E0E0 : 0xFFFF5555);
				if (ok && !value.equals(entry.get()))
				{
					((ConfigEntry) entry).uiSet(value);
				}
			});
			small.accept(label, box);
		}
		// lists and other types: DH's own file only
	}

	private static Object parse(Class<?> type, String text)
	{
		try
		{
			if (type == Integer.class) return Integer.parseInt(text.trim());
			if (type == Double.class) return Double.parseDouble(text.trim());
			if (type == Float.class) return Float.parseFloat(text.trim());
			return text;
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	/** An int / decimal setting with a range; whole steps for ints, two decimals otherwise. */
	private static final class NumberSlider extends AbstractSliderButton
	{
		private final ConfigEntry<Number> entry;
		private final Component name;
		private final double min;
		private final double max;
		private final boolean whole;

		NumberSlider(ConfigEntry<Number> entry, Component name)
		{
			super(0, 0, ROW, 20, Component.empty(), 0);
			this.entry = entry;
			this.name = name;
			this.min = entry.getMin().doubleValue();
			this.max = entry.getMax().doubleValue();
			this.whole = entry.getType() == Integer.class;
			double v = entry.get().doubleValue();
			this.value = this.max > this.min ? Math.max(0, Math.min(1, (v - this.min) / (this.max - this.min))) : 0;
			this.active = !entry.apiIsOverriding();
			this.setTooltip(tooltip(entry));
			this.updateMessage();
		}

		private double current()
		{
			double v = this.min + (this.max - this.min) * this.value;
			return this.whole ? Math.round(v) : Math.round(v * 100.0) / 100.0;
		}

		@Override
		protected void updateMessage()
		{
			double v = this.current();
			String text = this.whole ? Long.toString((long) v) : String.format("%.2f", v);
			this.setMessage(CommonComponents.optionNameValue(this.name, Component.literal(text)));
		}

		@Override
		@SuppressWarnings("unchecked")
		protected void applyValue()
		{
			double v = this.current();
			Class<?> type = this.entry.getType();
			Number n = type == Integer.class ? (Number) (int) v : type == Float.class ? (Number) (float) v : (Number) v;
			if (!n.equals(this.entry.get()))
			{
				this.entry.uiSet(n);
			}
		}
	}



	//=========//
	// widgets //
	//=========//

	private static Tooltip tooltip(ConfigEntry<?> entry)
	{
		return Tooltip.create(Component.translatable(CONFIG + entry.getNameAndCategory() + ".@tooltip"));
	}

	private static Button toggle(ConfigEntry<Boolean> entry, String nameKey)
	{
		return toggle(entry, Component.translatable(PAGE + nameKey));
	}

	private static Button toggle(ConfigEntry<Boolean> entry, Component name)
	{
		Button button = Button.builder(onOff(name, entry.get()), b ->
		{
			entry.uiSet(!entry.get());
			b.setMessage(onOff(name, entry.get()));
		}).width(COLUMN).build();
		button.setTooltip(tooltip(entry));
		button.active = !entry.apiIsOverriding();
		return button;
	}

	private static Component onOff(Component name, boolean on)
	{
		return CommonComponents.optionNameValue(name, on ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
	}

	/** Cycles an enum setting like DH's own screen does: skips values DH hides from its GUI; shift goes back. */
	private static <E extends Enum<E>> Button cycle(ConfigEntry<E> entry, String nameKey, Runnable after)
	{
		return cycle(entry, Component.translatable(PAGE + nameKey), after);
	}

	private static <E extends Enum<E>> Button cycle(ConfigEntry<E> entry, Component name, Runnable after)
	{
		Button button = Button.builder(enumLabel(name, entry.get()), b ->
		{
			E[] values = entry.get().getDeclaringClass().getEnumConstants();
			int start = entry.get().ordinal();
			boolean shift = InputConstants.isKeyDown(InputConstants.KEY_LSHIFT)
					|| InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
			int step = shift ? -1 : 1;
			int index = start;
			do
			{
				index = Math.floorMod(index + step, values.length);
			}
			while (index != start && !selectable(entry, values[index]));
			entry.uiSet(values[index]);
			b.setMessage(enumLabel(name, entry.get()));
			if (after != null)
			{
				after.run();
			}
		}).width(COLUMN).build();
		button.setTooltip(tooltip(entry));
		button.active = !entry.apiIsOverriding();
		return button;
	}

	private static boolean selectable(ConfigEntry<?> entry, Enum<?> value)
	{
		if (AnnotationUtil.doesEnumHaveAnnotation(value, DisallowSelectingViaConfigGui.class))
		{
			return false;
		}
		ConfigEntry.IShowEnumOptionFunc show = entry.getShowEnumOptionFunc();
		return show == null || show.shouldShowEnum(value);
	}

	private static Component enumLabel(Component name, Enum<?> value)
	{
		return CommonComponents.optionNameValue(name, Component.translatable(
				CONFIG + "enum." + value.getDeclaringClass().getSimpleName() + "." + value));
	}

	/**
	 * LOD render distance, 32 to 4096 chunks. The slider is logarithmic so the everyday
	 * range (a few hundred chunks) gets most of its length; it snaps to 16 chunks up to
	 * 512, 64 up to 2048 and 256 above.
	 */
	private static final class DistanceSlider extends AbstractSliderButton
	{
		private final ConfigEntry<Integer> entry;
		private final int min;
		private final int max;

		DistanceSlider(ConfigEntry<Integer> entry)
		{
			super(0, 0, COLUMN, 20, Component.empty(), 0);
			this.entry = entry;
			this.min = entry.getMin() != null ? entry.getMin() : 32;
			this.max = entry.getMax() != null ? entry.getMax() : 4096;
			this.value = this.fraction(entry.get());
			this.active = !entry.apiIsOverriding();
			this.setTooltip(tooltip(entry));
			this.updateMessage();
		}

		private double fraction(int chunks)
		{
			double f = Math.log(Math.max(this.min, chunks) / (double) this.min) / Math.log(this.max / (double) this.min);
			return Math.max(0, Math.min(1, f));
		}

		private int chunks()
		{
			double raw = this.min * Math.pow(this.max / (double) this.min, this.value);
			int snap = raw <= 512 ? 16 : raw <= 2048 ? 64 : 256;
			int v = (int) Math.round(raw / snap) * snap;
			return Math.max(this.min, Math.min(this.max, v));
		}

		@Override
		protected void updateMessage()
		{
			this.setMessage(CommonComponents.optionNameValue(Component.translatable(PAGE + "distance"),
					Component.translatable(PAGE + "distance.value", this.chunks())));
		}

		@Override
		protected void applyValue()
		{
			int v = this.chunks();
			if (v != this.entry.get())
			{
				this.entry.uiSet(v);
			}
		}
	}

}
