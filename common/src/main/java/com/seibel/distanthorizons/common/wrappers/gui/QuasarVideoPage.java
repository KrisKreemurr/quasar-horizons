/*
 *    This file is part of the Distant Horizons mod
 *    licensed under the GNU LGPL v3 License.
 */

package com.seibel.distanthorizons.common.wrappers.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.seibel.distanthorizons.api.enums.config.DisallowSelectingViaConfigGui;
import com.seibel.distanthorizons.common.wrappers.gui.classicConfig.ClassicConfigGUI;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.config.types.ConfigEntry;
import com.seibel.distanthorizons.core.util.AnnotationUtil;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Quasar MC: Distant Horizons' quick settings as a page of Quasium's Video Settings, in the
 * same two-column grid as its other pages. This replaces the small DH button next to FOV.
 * Everything past these quick settings stays in DH's own screens, behind "Advanced Options...".
 * Called by name, so Quasium does not depend on Horizons.
 */
public final class QuasarVideoPage
{
	private static final int COLUMN = 150;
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

		Button advanced = Button.builder(Component.translatable(PAGE + "advanced"), b ->
		{
			String destination = Config.Client.advanced.getDestination();
			DhScreenUtil.setScreen(ClassicConfigGUI.getScreen(host, destination != null ? destination : "client.advanced"));
		}).width(COLUMN).build();
		advanced.setTooltip(Tooltip.create(Component.translatable(PAGE + "advanced.tooltip")));
		small.accept(toggle(Config.Client.Advanced.Graphics.GenericRendering.enableCloudRendering, "clouds"), advanced);
		return null;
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
		Component name = Component.translatable(PAGE + nameKey);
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
		Component name = Component.translatable(PAGE + nameKey);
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
