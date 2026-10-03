package com.lonelyxiya.minecraft.moderncaveterrain.world.carver.cave.mojang;

import com.lonelyxiya.minecraft.moderncaveterrain.noise.MojangNormalNoise;

import java.util.HashMap;
import java.util.Map;

/**
 * A Java 8-friendly approximation of the 1.18 overworld cave density graph.
 *
 * <p>The function layout follows Mojang's cheese, spaghetti, noodle and pillar density functions. The
 * underlying sampler uses a Java 8-friendly subset of Mojang's NormalNoise stack so it can live cleanly in
 * the 1.12.2 codebase.</p>
 */
public class Mojang118CaveDensitySampler {
    private static final double MOJANG_MIN_Y = -64.0D;
    private static final double MOJANG_HEIGHT = 384.0D;
    private static final double OLD_WORLD_MAX_Y = 255.0D;
    private static final int INTERPOLATION_CELL_WIDTH = 4;
    private static final int INTERPOLATION_CELL_HEIGHT = 8;
    /* NoiseRouterData#noodle() constants from Minecraft 1.18.2. */
    private static final double NOODLE_TOGGLE_BIAS = 0.09D;
    private static final double NOODLE_THICKNESS_BIAS = -0.02D;
    private static final double NOODLE_RIDGE_MULTIPLIER = 1.35D;
    private static final int SURFACE_ENTRANCE_MAX_DEPTH = 24;
    private static final double SURFACE_ENTRANCE_VISIBLE_STRENGTH = 0.74D;
    private static final double SURFACE_ENTRANCE_CARVE_STRENGTH = 0.70D;

    private final MojangNormalNoise caveCheese;
    private final MojangNormalNoise caveLayer;
    private final MojangNormalNoise caveEntrance;
    private final MojangNormalNoise spaghetti2D;
    private final MojangNormalNoise spaghetti2DElevation;
    private final MojangNormalNoise spaghetti2DModulator;
    private final MojangNormalNoise spaghetti2DThickness;
    private final MojangNormalNoise spaghetti3D1;
    private final MojangNormalNoise spaghetti3D2;
    private final MojangNormalNoise spaghetti3DRarity;
    private final MojangNormalNoise spaghetti3DThickness;
    private final MojangNormalNoise spaghettiRoughness;
    private final MojangNormalNoise spaghettiRoughnessModulator;
    private final MojangNormalNoise noodle;
    private final MojangNormalNoise noodleThickness;
    private final MojangNormalNoise noodleRidgeA;
    private final MojangNormalNoise noodleRidgeB;
    private final MojangNormalNoise pillar;
    private final MojangNormalNoise pillarRareness;
    private final MojangNormalNoise pillarThickness;

    private final double horizontalScale;
    private final double verticalScale;
    private final Map<Long, Double> interpolatedDensityCache = new HashMap<>();
    private final Map<Long, NoodleNoiseSample> interpolatedNoodleCache = new HashMap<>();

    public Mojang118CaveDensitySampler(long seed, float horizontalScale, float verticalScale) {
        this.horizontalScale = horizontalScale;
        this.verticalScale = verticalScale;

        this.caveCheese = noise(seed, "cave_cheese", -8, 0.5D, 1.0D, 2.0D, 1.0D, 2.0D, 1.0D, 0.0D, 2.0D, 0.0D);
        this.caveLayer = noise(seed, "cave_layer", -8, 1.0D);
        this.caveEntrance = noise(seed, "cave_entrance", -7, 0.4D, 0.5D, 1.0D);
        this.spaghetti2D = noise(seed, "spaghetti_2d", -7, 1.0D);
        this.spaghetti2DElevation = noise(seed, "spaghetti_2d_elevation", -8, 1.0D);
        this.spaghetti2DModulator = noise(seed, "spaghetti_2d_modulator", -11, 1.0D);
        this.spaghetti2DThickness = noise(seed, "spaghetti_2d_thickness", -11, 1.0D);
        this.spaghetti3D1 = noise(seed, "spaghetti_3d_1", -7, 1.0D);
        this.spaghetti3D2 = noise(seed, "spaghetti_3d_2", -7, 1.0D);
        this.spaghetti3DRarity = noise(seed, "spaghetti_3d_rarity", -11, 1.0D);
        this.spaghetti3DThickness = noise(seed, "spaghetti_3d_thickness", -8, 1.0D);
        this.spaghettiRoughness = noise(seed, "spaghetti_roughness", -5, 1.0D);
        this.spaghettiRoughnessModulator = noise(seed, "spaghetti_roughness_modulator", -8, 1.0D);
        this.noodle = noise(seed, "noodle", -8, 1.0D);
        this.noodleThickness = noise(seed, "noodle_thickness", -8, 1.0D);
        this.noodleRidgeA = noise(seed, "noodle_ridge_a", -7, 1.0D);
        this.noodleRidgeB = noise(seed, "noodle_ridge_b", -7, 1.0D);
        this.pillar = noise(seed, "pillar", -7, 1.0D, 1.0D);
        this.pillarRareness = noise(seed, "pillar_rareness", -8, 1.0D);
        this.pillarThickness = noise(seed, "pillar_thickness", -8, 1.0D);
    }

    public double sampleDensity(int blockX, int blockY, int blockZ) {
        double mojangY = toMojangY(blockY);
        double interpolatedDensity = sampleInterpolatedDensity(blockX, mojangY, blockZ);

        // The reference NoiseChunk interpolates the four Noodle inputs on the same cell lattice as the
        // Cheese/Spaghetti route. Keep the final min here so the Noodle branch remains a density clamp.
        return Math.min(squeeze(interpolatedDensity), noodle(blockX, mojangY, blockZ));
    }

    void resetForChunk() {
        interpolatedDensityCache.clear();
        interpolatedNoodleCache.clear();
    }

    private double sampleInterpolatedDensity(int blockX, double mojangY, int blockZ) {
        int cellX = floorDiv(blockX, INTERPOLATION_CELL_WIDTH);
        int cellY = floorDiv((int) Math.floor(mojangY), INTERPOLATION_CELL_HEIGHT);
        int cellZ = floorDiv(blockZ, INTERPOLATION_CELL_WIDTH);
        double xFactor = (blockX - cellX * INTERPOLATION_CELL_WIDTH) / (double) INTERPOLATION_CELL_WIDTH;
        double yFactor = (mojangY - cellY * INTERPOLATION_CELL_HEIGHT) / INTERPOLATION_CELL_HEIGHT;
        double zFactor = (blockZ - cellZ * INTERPOLATION_CELL_WIDTH) / (double) INTERPOLATION_CELL_WIDTH;

        double density000 = sampleDensityCorner(cellX, cellY, cellZ);
        double density100 = sampleDensityCorner(cellX + 1, cellY, cellZ);
        double density010 = sampleDensityCorner(cellX, cellY + 1, cellZ);
        double density110 = sampleDensityCorner(cellX + 1, cellY + 1, cellZ);
        double density001 = sampleDensityCorner(cellX, cellY, cellZ + 1);
        double density101 = sampleDensityCorner(cellX + 1, cellY, cellZ + 1);
        double density011 = sampleDensityCorner(cellX, cellY + 1, cellZ + 1);
        double density111 = sampleDensityCorner(cellX + 1, cellY + 1, cellZ + 1);

        return lerp3(xFactor, yFactor, zFactor, density000, density100, density010, density110,
                density001, density101, density011, density111);
    }

    private double sampleDensityCorner(int cellX, int cellY, int cellZ) {
        long key = interpolationKey(cellX, cellY, cellZ);
        Double cached = interpolatedDensityCache.get(key);
        if (cached != null) {
            return cached;
        }

        int blockX = cellX * INTERPOLATION_CELL_WIDTH;
        double mojangY = cellY * (double) INTERPOLATION_CELL_HEIGHT;
        int blockZ = cellZ * INTERPOLATION_CELL_WIDTH;
        double slopedCheese = slopedCheese(blockX, mojangY, blockZ);
        double surfaceWithEntrances = Math.min(slopedCheese, 5.0D * entrances(blockX, mojangY, blockZ));
        double caves = slopedCheese < 1.5625D
                ? surfaceWithEntrances
                : underground(blockX, mojangY, blockZ, slopedCheese);
        double density = slideOverworld(mojangY, caves) * 0.64D;

        interpolatedDensityCache.put(key, density);
        return density;
    }

    public double applySurfaceAdjustment(double density, int blockX, int blockY, int blockZ, int surfaceY,
                                         int bottomY, int surfaceCutoff, boolean allowSurfaceEntrance,
                                         double densityThreshold) {
        int transitionBoundary = Math.max(bottomY, surfaceY - surfaceCutoff);
        int transitionHeight = Math.max(1, surfaceY - transitionBoundary);
        double entranceAperture = allowSurfaceEntrance
                ? surfaceEntranceAperture(density, blockX, blockY, blockZ, surfaceY, densityThreshold)
                : 0.0D;

        if (blockY >= transitionBoundary) {
            double surfaceFactor = (double) (blockY - transitionBoundary) / transitionHeight;
            density += surfaceFactor * 0.52D * (1.0D - entranceAperture);
        }

        if (entranceAperture <= 0.0D || blockY > surfaceY) {
            return density;
        }

        int depthBelowSurface = surfaceY - blockY;
        double mouthFade = clampedMap(depthBelowSurface, 0.0D, 8.0D, 1.0D, 0.0D);
        double throatFade = clampedMap(depthBelowSurface, 3.0D, 20.0D, 0.32D, 0.0D);

        return density - entranceAperture * (mouthFade * 0.13D + throatFade * 0.06D);
    }

    public boolean isSurfaceEntrance(int blockX, int blockY, int blockZ, int surfaceY, double densityThreshold) {
        if (blockY > surfaceY || surfaceY - blockY > SURFACE_ENTRANCE_MAX_DEPTH) {
            return false;
        }

        return surfaceEntranceStrength(blockX, blockY, blockZ, surfaceY, densityThreshold)
                > SURFACE_ENTRANCE_VISIBLE_STRENGTH;
    }

    public boolean shouldCarveSurfaceEntrance(double rawDensity, double adjustedDensity, int blockX, int blockY,
                                              int blockZ, int surfaceY, double densityThreshold) {
        if (blockY > surfaceY || surfaceY - blockY > SURFACE_ENTRANCE_MAX_DEPTH) {
            return false;
        }

        int depthBelowSurface = surfaceY - blockY;
        double entranceStrength = surfaceEntranceStrength(blockX, blockY, blockZ, surfaceY, densityThreshold);
        if (entranceStrength <= 0.0D) {
            return false;
        }

        double graphAlreadyOpen = graphOpenStrength(rawDensity, densityThreshold);
        double depthFactor = clampedMap(depthBelowSurface, 0.0D, SURFACE_ENTRANCE_MAX_DEPTH, 1.0D, 0.12D);
        double openStrength = Math.min(entranceStrength, Math.max(graphAlreadyOpen, entranceStrength * depthFactor));
        double loosenedThreshold = densityThreshold + openStrength * clampedMap(depthBelowSurface, 0.0D,
                SURFACE_ENTRANCE_MAX_DEPTH, 0.14D, 0.03D);

        return entranceStrength > SURFACE_ENTRANCE_CARVE_STRENGTH && adjustedDensity <= loosenedThreshold;
    }

    public double surfaceEntranceStrength(int blockX, int blockY, int blockZ, int surfaceY,
                                          double densityThreshold) {
        if (blockY > surfaceY || surfaceY - blockY > SURFACE_ENTRANCE_MAX_DEPTH) {
            return 0.0D;
        }

        int depthBelowSurface = Math.max(0, surfaceY - blockY);
        double modernEntranceStrength = modernEntranceStrength(blockX, blockY, blockZ, surfaceY, densityThreshold);
        double verticalStrength = clampedMap(depthBelowSurface, 0.0D, SURFACE_ENTRANCE_MAX_DEPTH, 1.0D, 0.0D);

        return modernEntranceStrength * verticalStrength;
    }

    private double surfaceEntranceAperture(double density, int blockX, int blockY, int blockZ, int surfaceY,
                                           double densityThreshold) {
        int depthBelowSurface = Math.max(0, surfaceY - blockY);
        double modernEntranceStrength = surfaceEntranceStrength(blockX, blockY, blockZ, surfaceY, densityThreshold);
        double graphAlreadyOpen = graphOpenStrength(density, densityThreshold);
        double verticalStrength = clampedMap(depthBelowSurface, SURFACE_ENTRANCE_MAX_DEPTH, 0.0D, 0.0D, 1.0D);

        return clamp(modernEntranceStrength + graphAlreadyOpen * verticalStrength * modernEntranceStrength * 0.35D,
                0.0D, 1.0D);
    }

    private double modernEntranceStrength(int blockX, int blockY, int blockZ, int surfaceY,
                                          double densityThreshold) {
        double currentEntrance = entrances(blockX, toMojangY(blockY), blockZ);
        double surfaceEntrance = entrances(blockX, toMojangY(Math.max(0, surfaceY - 2)), blockZ);
        double entranceDensity = Math.min(currentEntrance, surfaceEntrance);
        double entranceStrength = clampedMap(5.0D * entranceDensity, densityThreshold + 0.10D,
                densityThreshold - 0.14D, 0.0D, 1.0D);
        double coreStrength = surfaceEntranceCoreStrength(blockX, blockY, blockZ, surfaceY, densityThreshold);

        return Math.min(entranceStrength, coreStrength);
    }

    private double graphOpenStrength(double density, double densityThreshold) {
        return clampedMap(density, densityThreshold + 0.20D, densityThreshold - 0.04D, 0.0D, 1.0D);
    }

    private double surfaceEntranceCoreStrength(int blockX, int blockY, int blockZ, int surfaceY,
                                               double densityThreshold) {
        double currentCore = bigEntrances(blockX, toMojangY(blockY), blockZ);
        double surfaceCore = bigEntrances(blockX, toMojangY(Math.max(0, surfaceY - 2)), blockZ);
        double coreDensity = Math.min(currentCore, surfaceCore);

        return clampedMap(5.0D * coreDensity, densityThreshold + 0.04D,
                densityThreshold - 0.18D, 0.0D, 1.0D);
    }

    private double slopedCheese(int blockX, double mojangY, int blockZ) {
        double heightGradient = yClampedGradient(mojangY, -64, 320, 1.5D, -1.5D);
        double baseNoise = sample(caveCheese, blockX, mojangY, blockZ, 1.0D, 0.6666666666666666D);
        return heightGradient + baseNoise * 0.35D;
    }

    private double underground(int blockX, double mojangY, int blockZ, double slopedCheese) {
        double layerNoise = sample(caveLayer, blockX, mojangY, blockZ, 1.0D, 8.0D);
        double layerizedCaverns = 4.0D * layerNoise * layerNoise;
        double cheese = sample(caveCheese, blockX, mojangY, blockZ, 1.0D, 0.6666666666666666D);
        double solidifiedCheese = clamp(0.27D + cheese, -1.0D, 1.0D)
                + clamp(1.5D - 0.64D * slopedCheese, 0.0D, 0.5D);
        double baseCaveDensity = layerizedCaverns + solidifiedCheese;
        double subtractions = Math.min(Math.min(baseCaveDensity, entrances(blockX, mojangY, blockZ)),
                spaghetti2D(blockX, mojangY, blockZ) + spaghettiRoughness(blockX, mojangY, blockZ));
        double pillars = pillars(blockX, mojangY, blockZ);

        return Math.max(subtractions, pillars);
    }

    private double entrances(int blockX, double mojangY, int blockZ) {
        double rarity = sample(spaghetti3DRarity, blockX, mojangY, blockZ, 2.0D, 1.0D);
        double cave1 = quantizedSpaghetti3D(rarity, spaghetti3D1, blockX, mojangY, blockZ);
        double cave2 = quantizedSpaghetti3D(rarity, spaghetti3D2, blockX, mojangY, blockZ);
        double thickness = mappedNoise(spaghetti3DThickness, blockX, mojangY, blockZ, 1.0D, 1.0D, -0.065D, -0.088D);
        double spaghetti3D = clamp(Math.max(cave1, cave2) + thickness, -1.0D, 1.0D);
        double bigEntrances = bigEntrances(blockX, mojangY, blockZ);

        return Math.min(bigEntrances, spaghettiRoughness(blockX, mojangY, blockZ) + spaghetti3D);
    }

    private double bigEntrances(int blockX, double mojangY, int blockZ) {
        return sample(caveEntrance, blockX, mojangY, blockZ, 0.75D, 0.5D)
                + 0.37D + yClampedGradient(mojangY, -10, 30, 0.3D, 0.0D);
    }

    private double noodle(int blockX, double mojangY, int blockZ) {
        if (mojangY < -60.0D || mojangY > 320.0D) {
            return 64.0D;
        }

        int cellX = floorDiv(blockX, INTERPOLATION_CELL_WIDTH);
        int cellY = floorDiv((int) Math.floor(mojangY), INTERPOLATION_CELL_HEIGHT);
        int cellZ = floorDiv(blockZ, INTERPOLATION_CELL_WIDTH);
        double xFactor = (blockX - cellX * INTERPOLATION_CELL_WIDTH) / (double) INTERPOLATION_CELL_WIDTH;
        double yFactor = (mojangY - cellY * INTERPOLATION_CELL_HEIGHT) / INTERPOLATION_CELL_HEIGHT;
        double zFactor = (blockZ - cellZ * INTERPOLATION_CELL_WIDTH) / (double) INTERPOLATION_CELL_WIDTH;

        NoodleNoiseSample sample000 = sampleNoodleCorner(cellX, cellY, cellZ);
        NoodleNoiseSample sample100 = sampleNoodleCorner(cellX + 1, cellY, cellZ);
        NoodleNoiseSample sample010 = sampleNoodleCorner(cellX, cellY + 1, cellZ);
        NoodleNoiseSample sample110 = sampleNoodleCorner(cellX + 1, cellY + 1, cellZ);
        NoodleNoiseSample sample001 = sampleNoodleCorner(cellX, cellY, cellZ + 1);
        NoodleNoiseSample sample101 = sampleNoodleCorner(cellX + 1, cellY, cellZ + 1);
        NoodleNoiseSample sample011 = sampleNoodleCorner(cellX, cellY + 1, cellZ + 1);
        NoodleNoiseSample sample111 = sampleNoodleCorner(cellX + 1, cellY + 1, cellZ + 1);

        double toggle = interpolateNoodleField(xFactor, yFactor, zFactor, sample000.toggle, sample100.toggle,
                sample010.toggle, sample110.toggle, sample001.toggle, sample101.toggle, sample011.toggle,
                sample111.toggle);
        if (toggle + NOODLE_TOGGLE_BIAS < 0.0D) {
            return 64.0D;
        }

        double thickness = interpolateNoodleField(xFactor, yFactor, zFactor, sample000.thickness,
                sample100.thickness, sample010.thickness, sample110.thickness, sample001.thickness,
                sample101.thickness, sample011.thickness, sample111.thickness);
        double ridgeA = interpolateNoodleField(xFactor, yFactor, zFactor, sample000.ridgeA, sample100.ridgeA,
                sample010.ridgeA, sample110.ridgeA, sample001.ridgeA, sample101.ridgeA, sample011.ridgeA,
                sample111.ridgeA);
        double ridgeB = interpolateNoodleField(xFactor, yFactor, zFactor, sample000.ridgeB, sample100.ridgeB,
                sample010.ridgeB, sample110.ridgeB, sample001.ridgeB, sample101.ridgeB, sample011.ridgeB,
                sample111.ridgeB);

        return thickness + NOODLE_THICKNESS_BIAS
                + NOODLE_RIDGE_MULTIPLIER * Math.max(Math.abs(ridgeA), Math.abs(ridgeB));
    }

    private NoodleNoiseSample sampleNoodleCorner(int cellX, int cellY, int cellZ) {
        long key = interpolationKey(cellX, cellY, cellZ);
        NoodleNoiseSample cached = interpolatedNoodleCache.get(key);
        if (cached != null) {
            return cached;
        }

        int blockX = cellX * INTERPOLATION_CELL_WIDTH;
        double mojangY = cellY * (double) INTERPOLATION_CELL_HEIGHT;
        int blockZ = cellZ * INTERPOLATION_CELL_WIDTH;
        NoodleNoiseSample sample;
        if (mojangY < -60.0D || mojangY > 320.0D) {
            sample = new NoodleNoiseSample(-1.0D, 0.0D, 0.0D, 0.0D);
        }
        else {
            sample = new NoodleNoiseSample(
                    this.sample(noodle, blockX, mojangY, blockZ, 1.0D, 1.0D),
                    mappedNoise(noodleThickness, blockX, mojangY, blockZ, 1.0D, 1.0D, -0.05D, -0.1D),
                    this.sample(noodleRidgeA, blockX, mojangY, blockZ, 2.6666666666666665D, 2.6666666666666665D),
                    this.sample(noodleRidgeB, blockX, mojangY, blockZ, 2.6666666666666665D, 2.6666666666666665D));
        }
        interpolatedNoodleCache.put(key, sample);
        return sample;
    }

    private static double interpolateNoodleField(double xFactor, double yFactor, double zFactor,
                                                  double sample000, double sample100,
                                                  double sample010, double sample110,
                                                  double sample001, double sample101,
                                                  double sample011, double sample111) {
        return lerp3(xFactor, yFactor, zFactor, sample000, sample100, sample010, sample110,
                sample001, sample101, sample011, sample111);
    }

    private double pillars(int blockX, double mojangY, int blockZ) {
        double pillarNoise = sample(pillar, blockX, mojangY, blockZ, 25.0D, 0.3D);
        double rareness = mappedNoise(pillarRareness, blockX, mojangY, blockZ, 1.0D, 1.0D, 0.0D, -2.0D);
        double thickness = mappedNoise(pillarThickness, blockX, mojangY, blockZ, 1.0D, 1.0D, 0.0D, 1.1D);
        double result = (2.0D * pillarNoise + rareness) * cube(thickness);

        return result < 0.03D ? -1000000.0D : result;
    }

    private double spaghetti2D(int blockX, double mojangY, int blockZ) {
        double rarity = sample(spaghetti2DModulator, blockX, mojangY, blockZ, 2.0D, 1.0D);
        double cave = quantizedSpaghetti2D(rarity, blockX, mojangY, blockZ);
        double elevation = mappedNoise(spaghetti2DElevation, blockX, mojangY, blockZ, 1.0D, 0.0D, -8.0D, 8.0D);
        double thickness = mappedNoise(spaghetti2DThickness, blockX, mojangY, blockZ, 2.0D, 1.0D, -0.6D, -1.3D);
        double slopedSpaghetti = Math.abs(elevation + yClampedGradient(mojangY, -64, 320, 8.0D, -40.0D));
        double layerRidged = cube(slopedSpaghetti + thickness);
        double caveNoise = cave + 0.083D * thickness;

        return clamp(Math.max(caveNoise, layerRidged), -1.0D, 1.0D);
    }

    private double spaghettiRoughness(int blockX, double mojangY, int blockZ) {
        double roughness = sample(spaghettiRoughness, blockX, mojangY, blockZ, 1.0D, 1.0D);
        double modulator = mappedNoise(spaghettiRoughnessModulator, blockX, mojangY, blockZ, 1.0D, 1.0D, 0.0D, -0.1D);

        return modulator * (Math.abs(roughness) - 0.4D);
    }

    private double quantizedSpaghetti2D(double rarity, int blockX, double mojangY, int blockZ) {
        if (rarity < -0.75D) {
            return scaledSpaghetti(spaghetti2D, blockX, mojangY, blockZ, 0.5D);
        }
        if (rarity < -0.5D) {
            return scaledSpaghetti(spaghetti2D, blockX, mojangY, blockZ, 0.75D);
        }
        if (rarity < 0.5D) {
            return scaledSpaghetti(spaghetti2D, blockX, mojangY, blockZ, 1.0D);
        }
        if (rarity < 0.75D) {
            return scaledSpaghetti(spaghetti2D, blockX, mojangY, blockZ, 2.0D);
        }

        return scaledSpaghetti(spaghetti2D, blockX, mojangY, blockZ, 3.0D);
    }

    private double quantizedSpaghetti3D(double rarity, MojangNormalNoise noise, int blockX, double mojangY, int blockZ) {
        if (rarity < -0.5D) {
            return scaledSpaghetti(noise, blockX, mojangY, blockZ, 0.75D);
        }
        if (rarity < 0.0D) {
            return scaledSpaghetti(noise, blockX, mojangY, blockZ, 1.0D);
        }
        if (rarity < 0.5D) {
            return scaledSpaghetti(noise, blockX, mojangY, blockZ, 1.5D);
        }

        return scaledSpaghetti(noise, blockX, mojangY, blockZ, 2.0D);
    }

    private double scaledSpaghetti(MojangNormalNoise noise, int blockX, double mojangY, int blockZ, double rarity) {
        return Math.abs(rarity * sample(noise, blockX, mojangY, blockZ, 1.0D / rarity, 1.0D / rarity));
    }

    private double slideOverworld(double mojangY, double caves) {
        return slide(mojangY, caves, -64, 384, 80, 64, -0.078125D, 0, 24, 0.1171875D);
    }

    private double slide(double mojangY, double caves, int minY, int height, int topStartY, int topEndY,
                         double topTarget, int bottomStartY, int bottomEndY, double bottomTarget) {
        double topFactor = yClampedGradient(mojangY, minY + height - topStartY, minY + height - topEndY, 1.0D, 0.0D);
        double value = lerp(topFactor, topTarget, caves);
        double bottomFactor = yClampedGradient(mojangY, minY + bottomStartY, minY + bottomEndY, 0.0D, 1.0D);

        return lerp(bottomFactor, bottomTarget, value);
    }

    private double mappedNoise(MojangNormalNoise noise, int blockX, double mojangY, int blockZ, double xzScale,
                               double yScale, double min, double max) {
        double value = sample(noise, blockX, mojangY, blockZ, xzScale, yScale);

        return (min + max) * 0.5D + (max - min) * 0.5D * value;
    }

    private double sample(MojangNormalNoise noise, int blockX, double mojangY, int blockZ, double xzScale, double yScale) {
        double x = blockX * xzScale * horizontalScale;
        double y = mojangY * yScale * verticalScale;
        double z = blockZ * xzScale * horizontalScale;

        return noise.getValue(x, y, z);
    }

    private static MojangNormalNoise noise(long seed, String name, int firstOctave, double... amplitudes) {
        return MojangNormalNoise.create(seed, name, firstOctave, amplitudes);
    }

    private static double toMojangY(int blockY) {
        return MOJANG_MIN_Y + blockY / OLD_WORLD_MAX_Y * MOJANG_HEIGHT;
    }

    private static double yClampedGradient(double y, double fromY, double toY, double fromValue, double toValue) {
        if (y <= fromY) {
            return fromValue;
        }
        if (y >= toY) {
            return toValue;
        }

        return lerp((y - fromY) / (toY - fromY), fromValue, toValue);
    }

    private static double lerp(double factor, double from, double to) {
        return from + factor * (to - from);
    }

    static double lerp3(double xFactor, double yFactor, double zFactor,
                        double density000, double density100, double density010, double density110,
                        double density001, double density101, double density011, double density111) {
        double lowerZ = lerp(xFactor, density000, density100);
        double upperZ = lerp(xFactor, density001, density101);
        double lower = lerp(zFactor, lowerZ, upperZ);
        double lowerZAtTop = lerp(xFactor, density010, density110);
        double upperZAtTop = lerp(xFactor, density011, density111);
        double upper = lerp(zFactor, lowerZAtTop, upperZAtTop);
        return lerp(yFactor, lower, upper);
    }

    private static double cube(double value) {
        return value * value * value;
    }

    private static double squeeze(double value) {
        double clamped = clamp(value, -1.0D, 1.0D);

        return clamped / 2.0D - clamped * clamped * clamped / 24.0D;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long interpolationKey(int cellX, int cellY, int cellZ) {
        return (((long) cellX & 0xFFFFFFL) << 32)
                | (((long) cellY & 0xFFL) << 24)
                | ((long) cellZ & 0xFFFFFFL);
    }

    private static int floorDiv(int value, int divisor) {
        int result = value / divisor;
        if ((value ^ divisor) < 0 && result * divisor != value) {
            result--;
        }
        return result;
    }

    private static class NoodleNoiseSample {
        private final double toggle;
        private final double thickness;
        private final double ridgeA;
        private final double ridgeB;

        private NoodleNoiseSample(double toggle, double thickness, double ridgeA, double ridgeB) {
            this.toggle = toggle;
            this.thickness = thickness;
            this.ridgeA = ridgeA;
            this.ridgeB = ridgeB;
        }
    }

    private static double clampedMap(double value, double fromMin, double fromMax, double toMin, double toMax) {
        if (fromMin < fromMax) {
            if (value <= fromMin) {
                return toMin;
            }
            if (value >= fromMax) {
                return toMax;
            }
        }
        else {
            if (value >= fromMin) {
                return toMin;
            }
            if (value <= fromMax) {
                return toMax;
            }
        }

        return lerp((value - fromMin) / (fromMax - fromMin), toMin, toMax);
    }

}
