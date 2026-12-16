package com.dominiontrademarketing.kingdomcore.rules;

/**
 * Rotation and footprint math for kingdom modules. Rotations are quarter turns clockwise seen from above
 * (0 = as written, front facing south; 1 = front facing west; 2 = north; 3 = east), matching Minecraft's
 * Rotation order NONE, CLOCKWISE_90, CLOCKWISE_180, COUNTERCLOCKWISE_90. Plain Java so it can be unit tested.
 */
public final class ModuleShape {
    private ModuleShape() {}

    /** Footprint width (x) after rotating a sizeX by sizeZ module. */
    public static int width(int sizeX, int sizeZ, int rot) {
        return (rot & 1) == 0 ? sizeX : sizeZ;
    }

    /** Footprint depth (z) after rotating. */
    public static int depth(int sizeX, int sizeZ, int rot) {
        return (rot & 1) == 0 ? sizeZ : sizeX;
    }

    /** Where local x z ends up, as an offset from the rotated footprint's min corner. */
    public static int[] rotate(int x, int z, int sizeX, int sizeZ, int rot) {
        return switch (rot & 3) {
            case 1 -> new int[] {sizeZ - 1 - z, x};
            case 2 -> new int[] {sizeX - 1 - x, sizeZ - 1 - z};
            case 3 -> new int[] {z, sizeX - 1 - x};
            default -> new int[] {x, z};
        };
    }

    /** The reverse of {@link #rotate}: footprint offset back to local x z. */
    public static int[] unrotate(int ox, int oz, int sizeX, int sizeZ, int rot) {
        return switch (rot & 3) {
            case 1 -> new int[] {oz, sizeZ - 1 - ox};
            case 2 -> new int[] {sizeX - 1 - ox, sizeZ - 1 - oz};
            case 3 -> new int[] {sizeX - 1 - oz, ox};
            default -> new int[] {ox, oz};
        };
    }

    /**
     * Where a module goes for a target block, by snap type. Returns {minX, minZ, rot} for the rotated footprint.
     * CELL: the target's cell is the module's corner cell. EDGE: along the nearest side of the target's cell,
     * inside the cell, front facing into it (the player's rotation can flip it to face out). CORNER: in the
     * nearest corner of the target's cell. FREE: centered on the target block.
     */
    public static int[] snap(ModuleDefinition.Snap snap, int sizeX, int sizeZ, int targetX, int targetZ, int rot, int cell) {
        int cx = Math.floorDiv(targetX, cell) * cell;
        int cz = Math.floorDiv(targetZ, cell) * cell;
        switch (snap) {
            case CELL:
                return new int[] {cx, cz, rot & 3};
            case EDGE: {
                int west = targetX - cx;
                int east = cx + cell - 1 - targetX;
                int north = targetZ - cz;
                int south = cz + cell - 1 - targetZ;
                int min = Math.min(Math.min(west, east), Math.min(north, south));
                boolean flip = (rot & 2) != 0;
                if (min == north) return new int[] {cx, cz, flip ? 2 : 0};
                if (min == south) return new int[] {cx, cz + cell - sizeZ, flip ? 0 : 2};
                if (min == west) return new int[] {cx, cz, flip ? 1 : 3};
                return new int[] {cx + cell - sizeZ, cz, flip ? 3 : 1};
            }
            case CORNER: {
                int w = width(sizeX, sizeZ, rot);
                int d = depth(sizeX, sizeZ, rot);
                int x = targetX - cx < cell / 2 ? cx : cx + cell - w;
                int z = targetZ - cz < cell / 2 ? cz : cz + cell - d;
                return new int[] {x, z, rot & 3};
            }
            default: {
                int w = width(sizeX, sizeZ, rot);
                int d = depth(sizeX, sizeZ, rot);
                return new int[] {targetX - w / 2, targetZ - d / 2, rot & 3};
            }
        }
    }
}
