package com.seibel.distanthorizons.common.render.blaze.util;

#if MC_VER >= MC_26_4_0
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quasar MC (26.4): every render pass names a {@link RenderPassLayout} (attachment formats and
 * subpasses), and pipelines compile against one of its subpasses. DH's passes are all one
 * subpass, so the layout follows from the textures drawn into: colour, then any depth.
 */
public final class BlazePassLayouts
{
	private static final Map<List<GpuFormat>, RenderPassLayout> LAYOUTS = new ConcurrentHashMap<>();
	
	private BlazePassLayouts() { }
	
	public static RenderPassLayout of(GpuTextureView color, @Nullable GpuTextureView depth)
	{
		GpuFormat colorFormat = color.texture().getFormat();
		List<GpuFormat> key = depth == null ? List.of(colorFormat) : List.of(colorFormat, depth.texture().getFormat());
		return LAYOUTS.computeIfAbsent(key, formats -> formats.size() == 1
			? RenderPassLayout.simple("DH " + formats, formats.get(0))
			: RenderPassLayout.simple("DH " + formats, formats.get(0), formats.get(1)));
	}
}
#else
public final class BlazePassLayouts { }
#endif
