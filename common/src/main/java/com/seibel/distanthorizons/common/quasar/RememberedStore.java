/*
 *    This file is part of Quasar Horizons, a fork of the Distant Horizons mod,
 *    licensed under the GNU LGPL v3 License.
 */

package com.seibel.distanthorizons.common.quasar;

#if MC_VER >= MC_26_3_0
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;
import org.joml.Matrix4f;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Quasar MC remembered-disk-1 (user's idea, 2026-12-11): remembered panoramas (far terrain around portals into other
 * dimensions) are saved with the world, so after a restart a portal shows the picture from your last visit right away,
 * not nothing. It is not refreshed until you are near the portal in that world again (then the live one replaces it
 * and is saved in turn).
 *
 * <p>Files: {@code <world>/data/quasar_panoramas/} in single player, {@code quasar_panoramas/<server>/} in the game
 * folder otherwise; one {@code .qpano} per cube (deflated: header, 6 colour faces RGBA8, 6 depth faces float32). The
 * depth of a loaded cube lives in an R32_FLOAT colour image (depth images can't be written from memory here); the
 * portal's panorama shader samples it the same way.</p>
 */
final class RememberedStore
{
	private static final int MAGIC = 0x51504E31; // "QPN1"
	private static final long SAVE_EVERY_MS = 120_000;

	/** a cube on disk or loaded from it */
	static final class Stored
	{
		String dimension;
		double[] center = new double[3];
		float start;
		int size;
		final Matrix4f[] viewProj = new Matrix4f[6];
		final Matrix4f[] invViewProj = new Matrix4f[6];
		Path file;
		// after loading
		GpuTexture[] color, depth;
		GpuTextureView[] colorView, depthView;
		volatile boolean loading;
		boolean failed;
		long lastUsedMs;
	}

	/** decoded on a worker, uploaded on the render thread */
	private static final class Decoded
	{
		Stored target;
		ByteBuffer[] color = new ByteBuffer[6], depth = new ByteBuffer[6];
	}

	private static Object worldKey;
	private static Path dir;
	private static final List<Stored> onDisk = new ArrayList<>();
	private static final ConcurrentLinkedQueue<Decoded> ready = new ConcurrentLinkedQueue<>();
	private static final Map<Object, Long> lastSaved = new IdentityHashMap<>();
	private static boolean failed;
	/** pictures written to disk this session / last save error (F3) */
	private static volatile int written;
	private static volatile String lastError;

	private RememberedStore() {}

	/** the folder for the world being played, re-read when the world changes; null if none */
	private static Path folder()
	{
		Minecraft mc = Minecraft.getInstance();
		Object key = mc.getSingleplayerServer() != null ? mc.getSingleplayerServer() : mc.getCurrentServer();
		if (key == null) return null;
		if (key != worldKey)
		{
			worldKey = key;
			onDisk.clear();
			lastSaved.clear();
			try
			{
				if (mc.getSingleplayerServer() != null)
				{
					dir = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("data").resolve("quasar_panoramas");
				}
				else
				{
					String name = mc.getCurrentServer().ip.replaceAll("[^A-Za-z0-9._-]", "_");
					dir = mc.gameDirectory.toPath().resolve("quasar_panoramas").resolve(name);
				}
				if (Files.isDirectory(dir))
				{
					try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.qpano"))
					{
						for (Path p : ds)
						{
							Stored s = readHeader(p);
							if (s != null) onDisk.add(s);
						}
					}
				}
			}
			catch (Throwable t)
			{
				dir = null;
				System.err.println("[Quasar Horizons] remembered panoramas: no save folder: " + t);
			}
		}
		return dir;
	}

	// ---------------------------------------------------------------------------------------------------------------
	// loading

	/**
	 * A saved cube of {@code dimension} within {@code reach} of (x, y, z) whose images are ready, or null (loading
	 * starts in the background the first time one is asked for).
	 */
	static Stored find(String dimension, double x, double y, double z, double reach)
	{
		if (failed) return null;
		uploadReady();
		if (folder() == null) return null;
		Stored best = null;
		double bestD = reach * reach;
		for (Stored s : onDisk)
		{
			if (s.failed || !dimension.equals(s.dimension)) continue;
			double dx = x - s.center[0], dy = y - s.center[1], dz = z - s.center[2];
			double d = dx * dx + dy * dy + dz * dz;
			if (d <= bestD) { bestD = d; best = s; }
		}
		if (best == null) return null;
		best.lastUsedMs = System.currentTimeMillis();
		if (best.colorView != null) return best;
		if (!best.loading)
		{
			best.loading = true;
			Stored target = best;
			Thread t = new Thread(() -> decode(target), "Quasar Horizons panorama loader");
			t.setDaemon(true);
			t.start();
		}
		return null;
	}

	private static Stored readHeader(Path p)
	{
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(p)))))
		{
			Stored s = new Stored();
			if (!readHeaderInto(in, s)) return null;
			s.file = p;
			return s;
		}
		catch (Throwable t)
		{
			return null;
		}
	}

	private static boolean readHeaderInto(DataInputStream in, Stored s) throws IOException
	{
		if (in.readInt() != MAGIC) return false;
		s.dimension = in.readUTF();
		for (int i = 0; i < 3; i++) s.center[i] = in.readDouble();
		s.start = in.readFloat();
		s.size = in.readInt();
		if (s.size < 16 || s.size > 4096) return false;
		float[] m = new float[16];
		for (int f = 0; f < 6; f++)
		{
			for (int i = 0; i < 16; i++) m[i] = in.readFloat();
			s.viewProj[f] = new Matrix4f().set(m);
			for (int i = 0; i < 16; i++) m[i] = in.readFloat();
			s.invViewProj[f] = new Matrix4f().set(m);
		}
		return true;
	}

	private static void decode(Stored s)
	{
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(s.file)), 1 << 16)))
		{
			Stored check = new Stored();
			if (!readHeaderInto(in, check) || check.size != s.size) throw new IOException("header changed");
			int bytes = s.size * s.size * 4;
			Decoded d = new Decoded();
			d.target = s;
			for (int f = 0; f < 6; f++)
			{
				d.color[f] = readBlock(in, bytes);
				d.depth[f] = readBlock(in, bytes);
			}
			ready.add(d);
		}
		catch (Throwable t)
		{
			s.failed = true;
			s.loading = false;
			System.err.println("[Quasar Horizons] couldn't load remembered panorama " + s.file + ": " + t);
		}
	}

	private static ByteBuffer readBlock(DataInputStream in, int bytes) throws IOException
	{
		byte[] b = new byte[bytes];
		in.readFully(b);
		ByteBuffer buf = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
		buf.put(b).flip();
		return buf;
	}

	/** render thread: decoded cubes into images */
	private static void uploadReady()
	{
		Decoded d;
		while ((d = ready.poll()) != null)
		{
			Stored s = d.target;
			try
			{
				GpuDevice device = RenderSystem.getDevice();
				int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST;
				s.color = new GpuTexture[6];
				s.depth = new GpuTexture[6];
				GpuTextureView[] cv = new GpuTextureView[6], dv = new GpuTextureView[6];
				var encoder = device.createCommandEncoder();
				for (int f = 0; f < 6; f++)
				{
					s.color[f] = device.createTexture("quasar_saved_pano_color_" + f, usage, GpuFormat.RGBA8_UNORM, s.size, s.size, 1, 1);
					s.depth[f] = device.createTexture("quasar_saved_pano_depth_" + f, usage, GpuFormat.R32_FLOAT, s.size, s.size, 1, 1);
					encoder.writeToTexture(s.color[f], d.color[f], 0, 0, 0, 0, s.size, s.size);
					encoder.writeToTexture(s.depth[f], d.depth[f], 0, 0, 0, 0, s.size, s.size);
					cv[f] = device.createTextureView(s.color[f]);
					dv[f] = device.createTextureView(s.depth[f]);
				}
				s.colorView = cv;
				s.depthView = dv;
			}
			catch (Throwable t)
			{
				s.failed = true;
				System.err.println("[Quasar Horizons] couldn't upload remembered panorama: " + t);
			}
			finally
			{
				s.loading = false;
			}
		}
	}

	// ---------------------------------------------------------------------------------------------------------------
	// saving

	/**
	 * A cube was just built: read it back from the GPU and write it to disk (in the background), at most every two
	 * minutes per cube. {@code owner} identifies the live cube.
	 */
	static void save(Object owner, String dimension, double[] center, float start, int size,
			GpuTexture[] color, GpuTexture[] depth, Matrix4f[] viewProj, Matrix4f[] invViewProj)
	{
		if (failed) return;
		Path folder = folder();
		if (folder == null) return;
		long now = System.currentTimeMillis();
		Long last = lastSaved.get(owner);
		if (last != null && now - last < SAVE_EVERY_MS) return;
		lastSaved.put(owner, now);
		try
		{
			GpuDevice device = RenderSystem.getDevice();
			var encoder = device.createCommandEncoder();
			int faceBytes = size * size * 4;
			GpuBuffer buf = device.createBuffer(() -> "Quasar panorama readback", 9, (long) faceBytes * 12);
			int[] left = {12};
			String dim = dimension;
			double[] c = center.clone();
			Matrix4f[] vp = new Matrix4f[6], ivp = new Matrix4f[6];
			for (int f = 0; f < 6; f++) { vp[f] = new Matrix4f(viewProj[f]); ivp[f] = new Matrix4f(invViewProj[f]); }
			Runnable done = () -> {
				if (--left[0] > 0) return;
				byte[] all;
				try (GpuBufferSlice.MappedView read = buf.map(true, false))
				{
					ByteBuffer data = read.data();
					all = new byte[faceBytes * 12];
					data.get(0, all);
				}
				finally
				{
					buf.close();
				}
				Thread t = new Thread(() -> write(folder, dim, c, start, size, vp, ivp, all, faceBytes),
						"Quasar Horizons panorama saver");
				t.setDaemon(true);
				t.start();
			};
			for (int f = 0; f < 6; f++)
			{
				// colour then depth per face, the order the file stores them in
				encoder.copyTextureToBuffer(color[f], buf, (long) faceBytes * (f * 2L), 0); RenderSystem.queueFencedTask(done); // 26.4: no copy callback
				encoder.copyTextureToBuffer(depth[f], buf, (long) faceBytes * (f * 2L + 1), 0); RenderSystem.queueFencedTask(done); // 26.4: no copy callback
			}
		}
		catch (Throwable t)
		{
			failed = true;
			System.err.println("[Quasar Horizons] saving remembered panoramas turned off after an error: " + t);
		}
	}

	private static void write(Path folder, String dimension, double[] center, float start, int size,
			Matrix4f[] vp, Matrix4f[] ivp, byte[] faces, int faceBytes)
	{
		try
		{
			Files.createDirectories(folder);
			String name = dimension.replaceAll("[^A-Za-z0-9._-]", "_") + "_" + Math.round(center[0]) + "_"
					+ Math.round(center[1]) + "_" + Math.round(center[2]) + ".qpano";
			Path file = folder.resolve(name), tmp = folder.resolve(name + ".tmp");
			try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(Files.newOutputStream(tmp)), 1 << 16)))
			{
				out.writeInt(MAGIC);
				out.writeUTF(dimension);
				for (double v : center) out.writeDouble(v);
				out.writeFloat(start);
				out.writeInt(size);
				float[] m = new float[16];
				for (int f = 0; f < 6; f++)
				{
					vp[f].get(m);
					for (float v : m) out.writeFloat(v);
					ivp[f].get(m);
					for (float v : m) out.writeFloat(v);
				}
				out.write(faces, 0, faceBytes * 12);
			}
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			written++;
		}
		catch (Throwable t)
		{
			lastError = t.getClass().getSimpleName();
			System.err.println("[Quasar Horizons] couldn't save a remembered panorama: " + t);
		}
	}

	/** F3: saved cubes known for this world / loaded */
	static String summary()
	{
		int loaded = 0;
		for (Stored s : onDisk) if (s.colorView != null) loaded++;
		return onDisk.size() + " on disk at load (" + loaded + " loaded), " + written + " written this session"
			+ (failed ? ", saving OFF after an error" : "") + (lastError != null ? ", last save error " + lastError : "");
	}
}
#endif
