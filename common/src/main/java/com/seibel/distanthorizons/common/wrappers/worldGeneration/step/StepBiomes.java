/*
 *    This file is part of the Distant Horizons mod
 *    licensed under the GNU LGPL v3 License.
 *
 *    Copyright (C) 2020 James Seibel
 *
 *    This program is free software: you can redistribute it and/or modify
 *    it under the terms of the GNU Lesser General Public License as published by
 *    the Free Software Foundation, version 3.
 *
 *    This program is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU Lesser General Public License for more details.
 *
 *    You should have received a copy of the GNU Lesser General Public License
 *    along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.seibel.distanthorizons.common.wrappers.worldGeneration.step;

#if MC_VER > MC_1_12_2
import java.util.ArrayList;

import com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper;
import com.seibel.distanthorizons.common.wrappers.worldGeneration.DhChunkGenerator;
import com.seibel.distanthorizons.common.wrappers.worldGeneration.params.ThreadWorldGenParams;

import com.seibel.distanthorizons.common.wrappers.worldGeneration.mimicObject.DhLitWorldGenRegion;
import com.seibel.distanthorizons.core.util.gridList.ArrayGridList;
import net.minecraft.world.level.chunk.ChunkAccess;

#if MC_VER >= MC_1_18_2
import net.minecraft.world.level.levelgen.blending.Blender;
#endif

#if MC_VER <= MC_1_20_4
import net.minecraft.world.level.chunk.ChunkStatus;
#else
import net.minecraft.world.level.chunk.status.ChunkStatus;
#endif

public final class StepBiomes extends AbstractWorldGenStep
{
	private final DhChunkGenerator dhChunkGen;
	
	public static final ChunkStatus STATUS = ChunkStatus.BIOMES;
	
	
	
	//=============//
	// constructor //
	//=============//
	
	public StepBiomes(DhChunkGenerator dhChunkGen) { this.dhChunkGen = dhChunkGen; }
	
	
	
	//==================//
	// abstract methods //
	//==================//
	
	@Override
	public ChunkStatus getChunkStatus() { return STATUS; }
	
	@Override
	public void generateGroup(
		ThreadWorldGenParams tParams, DhLitWorldGenRegion worldGenRegion,
		ArrayGridList<ChunkWrapper> chunkWrappers)
	{
		ArrayList<ChunkWrapper> chunksToGen = this.getChunkWrappersToGenerate(chunkWrappers);
		
		#if MC_VER >= MC_26_4_0
		// 26.4 splits biomes in two, as vanilla's NOISE_BIOMES / BIOMES steps: every proto chunk first gets
		// its noise biomes (quarter resolution), then each chunk is upscaled to a biome per block reading its
		// neighbours' noise biomes (or, for chunks already further along, their stored biomes).
		java.util.Map<Long, ChunkAccess> byPos = new java.util.HashMap<>();
		for (ChunkWrapper wrapper : chunkWrappers)
		{
			ChunkAccess access = wrapper.getChunk();
			byPos.put(access.getPos().pack(), access);
			if (access instanceof net.minecraft.world.level.chunk.ProtoChunk proto && proto.getNoiseBiomeChunk() == null
				&& !proto.getPersistedStatus().isOrAfter(ChunkStatus.BIOMES))
			{
				this.dhChunkGen.confirmFutureWasRunSynchronously(
					this.dhChunkGen.globalParams.generator.createNoiseBiomes(
						this.dhChunkGen.globalParams.randomState,
						Blender.of(worldGenRegion),
						proto,
						this.dhChunkGen.globalParams.mcServerLevel.palettedContainerFactory()));
			}
		}
		net.minecraft.world.level.biome.NoiseBiomeResolver resolver = (quartX, quartY, quartZ) ->
		{
			ChunkAccess access = byPos.get(net.minecraft.world.level.ChunkPos.pack(
				net.minecraft.core.QuartPos.toSection(quartX), net.minecraft.core.QuartPos.toSection(quartZ)));
			if (access == null)
			{
				// outside the group: whatever the chunk under it would hold (vanilla always has the neighbours)
				access = byPos.values().iterator().next();
			}
			if (access instanceof net.minecraft.world.level.chunk.ProtoChunk proto && proto.getNoiseBiomeChunk() != null)
			{
				return proto.getNoiseBiomeChunk().getNoiseBiome(quartX, quartY, quartZ);
			}
			return access.getBiome(net.minecraft.core.QuartPos.toBlock(quartX), net.minecraft.core.QuartPos.toBlock(quartY), net.minecraft.core.QuartPos.toBlock(quartZ));
		};
		#endif
		
		for (ChunkWrapper chunkWrapper : chunksToGen)
		{
			ChunkAccess chunk = chunkWrapper.getChunk();
			
			
			#if MC_VER < MC_1_18_2
			this.dhChunkGen.globalParams.generator.createBiomes(this.dhChunkGen.globalParams.biomes, chunk);
			#elif MC_VER < MC_1_19_2
			chunk = this.dhChunkGen.confirmFutureWasRunSynchronously(
						this.dhChunkGen.globalParams.generator.createBiomes(
							this.dhChunkGen.globalParams.biomes, 
							Runnable::run, 
							Blender.of(worldGenRegion),
							tParams.structFeatManager.forWorldGenRegion(worldGenRegion), 
							chunk)
					);
			#elif MC_VER < MC_1_19_4
			chunk = this.dhChunkGen.confirmFutureWasRunSynchronously(
						this.dhChunkGen.globalParams.generator.createBiomes(
							this.dhChunkGen.globalParams.biomes, 
							Runnable::run, 
							this.dhChunkGen.globalParams.randomState, Blender.of(worldGenRegion),
							tParams.structFeatManager.forWorldGenRegion(worldGenRegion), 
							chunk)
					);
			#elif MC_VER < MC_1_21_1
			chunk = this.dhChunkGen.confirmFutureWasRunSynchronously(
						this.dhChunkGen.globalParams.generator.createBiomes(
							Runnable::run, 
							this.dhChunkGen.globalParams.randomState, 
							Blender.of(worldGenRegion),
							tParams.structFeatManager.forWorldGenRegion(worldGenRegion), 
							chunk)
					);
			#elif MC_VER < MC_26_4_0
			chunk = this.dhChunkGen.confirmFutureWasRunSynchronously(
						this.dhChunkGen.globalParams.generator.createBiomes(
							this.dhChunkGen.globalParams.randomState, 
							Blender.of(worldGenRegion),
							tParams.structFeatManager.forWorldGenRegion(worldGenRegion), 
							chunk)
					);
			#else
			chunk = this.dhChunkGen.confirmFutureWasRunSynchronously(
						this.dhChunkGen.globalParams.generator.createBiomes(
							resolver,
							this.dhChunkGen.globalParams.randomState,
							chunk)
					);
			#endif
		}
	}
	
}
#endif