package dev.testkit.harness;

import java.util.concurrent.atomic.AtomicInteger;

/** NativeImages made and not yet closed, counted by MixinNativeImageCount. */
public final class OpenImages {
    public static final AtomicInteger COUNT = new AtomicInteger();

    private OpenImages() {}
}
