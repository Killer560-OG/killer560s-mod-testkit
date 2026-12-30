package net.irisshaders.iris.api.v0;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stand-in for the shader mod's API: records which program the mod under test names for each of its render pipelines
 * (1223-logic-shader-pipelines). Like the real one it refuses a pipeline named twice. Left out of a run with -PextraMods.
 */
public final class IrisApi {
    public static final Map<String, String> ASSIGNED = new ConcurrentHashMap<>();
    private static final IrisApi INSTANCE = new IrisApi();

    private IrisApi() {
    }

    public static IrisApi getInstance() {
        return INSTANCE;
    }

    public boolean isShaderPackInUse() {
        return false;
    }

    public void assignPipeline(RenderPipeline pipeline, IrisProgram program) {
        if (ASSIGNED.putIfAbsent(pipeline.getLocation().toString(), program.name()) != null) {
            throw new IllegalStateException("already assigned: " + pipeline.getLocation());
        }
    }
}
