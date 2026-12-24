package com.wf.wfntm.empyrean;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * A function of x and z worked out once a column, exactly. The game's {@code cache_2d} forgets it at every block when
 * asked block by block, and its {@code flat_cache} rounds to four blocks, which two faces of a planet do not share.
 */
public record ColumnCache(DensityFunction argument, Column[] columns) implements DensityFunction.SimpleFunction {
    public static final KeyDispatchDataCodec<ColumnCache> CODEC = KeyDispatchDataCodec.of(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").xmap(ColumnCache::new, ColumnCache::argument));

    /** Written whole, so that threads which share the cache only ever miss. */
    record Column(int x, int z, double value) {
    }

    ColumnCache(DensityFunction argument) {
        this(argument, new Column[256]);
    }

    @Override
    public double compute(FunctionContext at) {
        int x = at.blockX();
        int z = at.blockZ();
        int slot = (x & 15) << 4 | z & 15;
        Column column = columns[slot];
        if (column == null || column.x != x || column.z != z) {
            column = new Column(x, z, argument.compute(at));
            columns[slot] = column;
        }
        return column.value;
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new ColumnCache(argument.mapAll(visitor)));
    }

    @Override
    public double minValue() {
        return argument.minValue();
    }

    @Override
    public double maxValue() {
        return argument.maxValue();
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
