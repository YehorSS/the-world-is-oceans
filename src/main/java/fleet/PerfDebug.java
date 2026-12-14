package fleet;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Pure-Java runtime profiler (safe on both client and dedicated server). Toggle with F8 on client. */
public final class PerfDebug {
    public static volatile boolean enabled = false;

    static final AtomicLong deckMixinNs = new AtomicLong();
    static final AtomicLong deckMixinCalls = new AtomicLong();
    static final AtomicLong shipTickNs = new AtomicLong();
    static final AtomicLong shipTickCount = new AtomicLong();
    static final AtomicLong hullExtractNs = new AtomicLong();
    static final AtomicLong hullSubmitNs = new AtomicLong();
    static final AtomicLong seaVisualsNs = new AtomicLong();
    static final AtomicLong quadsDrawn = new AtomicLong();
    static final AtomicLong shipsDrawn = new AtomicLong();
    static final AtomicLong frames = new AtomicLong();

    public static long start() { return enabled ? System.nanoTime() : 0L; }

    public static void deckMixin(long t0) {
        if (t0 == 0) return;
        deckMixinNs.addAndGet(System.nanoTime() - t0);
        deckMixinCalls.incrementAndGet();
    }

    public static void shipTick(long t0) {
        if (t0 == 0) return;
        shipTickNs.addAndGet(System.nanoTime() - t0);
        shipTickCount.incrementAndGet();
    }

    public static void hullExtract(long t0) {
        if (t0 == 0) return;
        hullExtractNs.addAndGet(System.nanoTime() - t0);
        shipsDrawn.incrementAndGet();
    }

    public static void hullSubmit(long t0, int quads) {
        if (t0 == 0) return;
        hullSubmitNs.addAndGet(System.nanoTime() - t0);
        quadsDrawn.addAndGet(quads);
    }

    public static void seaVisuals(long t0, int quads) {
        if (t0 == 0) return;
        seaVisualsNs.addAndGet(System.nanoTime() - t0);
        quadsDrawn.addAndGet(quads);
    }
}
