package com.wf.wfntm.plant.client;

import com.mojang.logging.LogUtils;
import com.wf.combinedassault.render.gem.AircraftAssembly;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * When {@link AircraftAssembly} does what, for the screen's lamps.
 * shortcut: its plan is package-private, so it is read by reflection and the lamps stay unlit should it change; drop once
 * CombinedAssault offers the stages.
 */
final class AircraftStages {

    /** Per lamp, {@code AircraftPlan.Stage}s; paint, the last, has none. */
    private static final List<List<String>> LAMPS = List.of(List.of("KEEL", "SHELL"), List.of("GEAR"), List.of("INTERIOR"), List.of("WINGS", "SURFACES"),
            List.of("POWER"), List.of("OPENING"), List.of("STORES"));

    private AircraftStages() {
    }

    /** As {@link PlantRenderer#stages}. */
    static List<float[]> of(AircraftAssembly assembly) {
        try {
            Object plan = field(AircraftAssembly.class, "plan").get(assembly);
            Class<?> type = plan.getClass();
            Map<String, float[]> windows = new HashMap<>();
            for (Object part : (List<?>) field(type, "parts").get(plan)) {
                float[] window = {when(type, "start", part, plan), when(type, "end", part, plan)};
                windows.merge(field(part.getClass(), "stage").get(part).toString(), window, PlantRenderer::whole);
            }
            float[] paint = {field(type, "PAINT").getFloat(null), 1};
            return Stream.concat(LAMPS.stream().map(stages -> PlantRenderer.whole(stages.stream().map(windows::get).toArray(float[][]::new))),
                    Stream.of(paint)).toList();
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().warn("Aircraft hall: no build stages for its screen", e);
            return List.of();
        }
    }

    /** How many loads one after another; 0 = not known. */
    static int rounds(AircraftAssembly assembly) {
        try {
            Object plan = field(AircraftAssembly.class, "plan").get(assembly);
            return ((List<?>) field(plan.getClass(), "stations").get(plan)).size();
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().warn("Aircraft hall: its arms hurry back to their carts", e);
            return 0;
        }
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static float when(Class<?> plan, String name, Object part, Object of) throws ReflectiveOperationException {
        Method method = Arrays.stream(plan.getDeclaredMethods()).filter(m -> m.getName().equals(name) && m.getParameterCount() == 1)
                .findFirst().orElseThrow(() -> new NoSuchMethodException(name));
        method.setAccessible(true);
        return (float) method.invoke(of, part);
    }
}
