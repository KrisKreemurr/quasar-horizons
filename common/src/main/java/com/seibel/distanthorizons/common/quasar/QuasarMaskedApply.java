/*
 *    This file is part of Quasar Horizons, a fork of the Distant Horizons mod,
 *    licensed under the GNU LGPL v3 License.
 */

package com.seibel.distanthorizons.common.quasar;

#if MC_VER < MC_26_4_0
public final class QuasarMaskedApply
{
	public static boolean active() { return false; }
	public static void request(Object renderParams) { }
	public static void applyIfPending() { }
}
#else

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.seibel.distanthorizons.common.render.blaze.BlazeDhMetaRenderer;
import com.seibel.distanthorizons.common.render.blaze.util.BlazePostProcessUtil;
import com.seibel.distanthorizons.common.render.blaze.wrappers.RenderPassWrapper;
import com.seibel.distanthorizons.common.render.blaze.wrappers.RenderPipelineBuilderWrapper;
import com.seibel.distanthorizons.common.render.blaze.wrappers.texture.BlazeTextureViewWrapper;
import com.seibel.distanthorizons.common.render.blaze.wrappers.texture.BlazeTextureWrapper;
import com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper;
import com.seibel.distanthorizons.common.render.blaze.wrappers.uniform.BlazeUniformBufferWrapper;
import com.seibel.distanthorizons.core.render.RenderParams;
import com.seibel.distanthorizons.core.util.RenderUtil;
import com.seibel.distanthorizons.core.util.math.DhMat4f;
import com.mojang.renderpearl.api.pipeline.BlendFunction;

/**
 * Quasar Horizons (MC 26.4): DH's "Apply to MC" step, moved after Minecraft's main pass.
 *
 * <p>DH renders the LODs at the head of {@code LevelRenderer.prepareTranslucents} and used to copy its whole picture
 * onto Minecraft's colour target right there. On 26.4 the main pass that follows opens with a clear of that target
 * (and, with improved fog, blits the sky over every pixel still at far depth), so the copy was wiped every frame and
 * no LOD reached the screen. Now the copy only marks itself pending; at the head of {@code executeOutline} (right
 * after the main pass) the LODs are pasted where Minecraft's depth is still far and DH drew something, which also
 * leaves vanilla's own sky (sun, stars, gradient) in place everywhere else.</p>
 */
public final class QuasarMaskedApply
{
	private static boolean pending;
	private static boolean init;
	private static boolean failed;
	private static RenderPipeline pipeline;
	private static GpuBuffer screenVbo;
	private static BlazeTextureWrapper dummyDepth;
	private static final BlazeTextureViewWrapper MC_COLOR = new BlazeTextureViewWrapper();
	private static final BlazeTextureViewWrapper MC_DEPTH = new BlazeTextureViewWrapper();
	private static final BlazeUniformBufferWrapper UNIFORMS = new BlazeUniformBufferWrapper("maskedApplyUniformBlock");
	private static final DhMat4f invMvmProj = new DhMat4f();
	private static final DhMat4f mcInvMvmProj = new DhMat4f();
	
	private QuasarMaskedApply() { }
	
	public static boolean active() { return !failed; }
	
	/** In place of DH's full-screen copy: paste after the main pass instead (also does DH's far fade). */
	public static void request(RenderParams renderParams)
	{
		invMvmProj.set(renderParams.dhInverseMvmProjectionMatrix);
		mcInvMvmProj.set(renderParams.mcProjectionMatrix);
		mcInvMvmProj.multiply(renderParams.mcModelViewMatrix);
		mcInvMvmProj.invert();
		pending = true;
	}
	
	/** LevelRenderer.executeOutline HEAD. */
	public static void applyIfPending()
	{
		if (!pending) return;
		pending = false;
		try
		{
			tryInit();
			dummyDepth.tryCreateOrResizeToScreenSize();
			MC_COLOR.tryWrap(MinecraftRenderWrapper.INSTANCE.getRenderTarget().getColorTexture());
			MC_DEPTH.tryWrap(MinecraftRenderWrapper.INSTANCE.getRenderTarget().getDepthTexture());
			float far = RenderUtil.getFarClipPlaneDistanceInBlocks(); // same band as DH's far fade
			UNIFORMS.putMat4f(invMvmProj).putMat4f(mcInvMvmProj).putFloat(far * 0.5f).putFloat(far * 0.9f).finishAndUpload();
			try (RenderPassWrapper pass = new RenderPassWrapper(() -> "distantHorizons:QuasarMaskedApply", MC_COLOR, dummyDepth))
			{
				pass.bindTexture("uDhColorTexture", BlazeDhMetaRenderer.INSTANCE.dhColorTextureWrapper);
				pass.bindTexture("uDhDepthTexture", BlazeDhMetaRenderer.INSTANCE.dhDepthTextureWrapper);
				pass.bindTexture("uMcDepthTexture", MC_DEPTH);
				pass.setUniform("maskedApplyUniformBlock", UNIFORMS);
				pass.setVertexBuffer(screenVbo);
				pass.setPipeline(pipeline);
				pass.draw(4);
			}
		}
		catch (Throwable t)
		{
			failed = true;
			System.err.println("[Quasar Horizons] masked LOD apply failed; falling back to DH's own copy (LODs may not show on 26.4): " + t);
			t.printStackTrace();
		}
	}
	
	private static void tryInit()
	{
		if (init) return;
		init = true;
		dummyDepth = BlazeTextureWrapper.createDepth("quasar_masked_apply_depth");
		RenderPipelineBuilderWrapper b = new RenderPipelineBuilderWrapper();
		b.withFaceCulling(false);
		b.withDepthWrite(false);
		b.withDepthTest(RenderPipelineBuilderWrapper.EDhDepthTest.NONE);
		b.withColorWrite(true);
		b.withBlend(BlendFunction.TRANSLUCENT);
		b.withPolygonMode(RenderPipelineBuilderWrapper.EDhPolygonMode.FILL);
		b.withName("quasar_masked_apply");
		b.withUniformBuffer("maskedApplyUniformBlock");
		b.withVertexShader("copy/blaze/vert");
		b.withFragmentShader("quasar/apply/masked");
		b.withSampler("uDhColorTexture");
		b.withSampler("uDhDepthTexture");
		b.withSampler("uMcDepthTexture");
		b.withVertexFormat(BlazePostProcessUtil.createVertexFormat());
		b.withVertexMode(RenderPipelineBuilderWrapper.EDhVertexMode.TRIANGLE_FAN);
		pipeline = b.build();
		screenVbo = BlazePostProcessUtil.createAndUploadScreenVertexData("QuasarMaskedApply");
	}
}
#endif
