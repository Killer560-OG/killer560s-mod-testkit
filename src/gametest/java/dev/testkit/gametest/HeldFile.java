package dev.testkit.gametest;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Keeps one file from answering, the way a busy disk does: whoever opens, replaces or deletes it stands inside Windows until it is let
 * go, in this program or another. Its times and size still answer. Windows only ({@link #works}): it is a batch oplock.
 */
public final class HeldFile implements AutoCloseable {

    private static final int GRANTED = 997;   // ERROR_IO_PENDING: the lock lasts until somebody else wants the file

    private final MemorySegment state = Arena.global().allocate(Linker.Option.captureStateLayout());
    private final MemorySegment file;
    private final AtomicBoolean held = new AtomicBoolean(true);

    /** Holds {@code file} until {@link #close}, at most {@code ms} milliseconds. */
    public static HeldFile hold(Path file, long ms) throws Exception {
        for (int i = 0; ; i++) {
            try {
                HeldFile h = new HeldFile(file);
                Thread end = new Thread(() -> {
                    try {
                        Thread.sleep(ms);
                    } catch (InterruptedException ignored) {
                        // let go now
                    }
                    h.close();
                }, "testkit-held-file");
                end.setDaemon(true);
                end.start();
                return h;
            } catch (IllegalStateException inUse) {   // a scanner has it open for a moment
                if (i == 100) {
                    throw inUse;
                }
                Thread.sleep(50);
            }
        }
    }

    public static boolean works() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    private HeldFile(Path path) {
        MemorySegment name = Arena.global().allocateFrom(path.toAbsolutePath().toString(), StandardCharsets.UTF_16LE);
        MemorySegment none = MemorySegment.NULL;
        try {
            // read access, shared with everybody, an existing file, overlapped
            file = (MemorySegment) Kernel.CREATE_FILE.invoke(state, name, 0x80000000, 7, none, 3, 0x40000000, none);
            if (file.address() == -1) {
                throw new IllegalStateException("cannot open " + path + ": error " + error());
            }
            MemorySegment overlapped = Arena.global().allocate(32, 8);
            overlapped.set(ADDRESS, 24, (MemorySegment) Kernel.CREATE_EVENT.invoke(state, none, 1, 0, none));
            int now = (int) Kernel.DEVICE_IO_CONTROL.invoke(state, file, 0x00090008 /* FSCTL_REQUEST_BATCH_OPLOCK */, none, 0, none, 0,
                    Arena.global().allocate(4, 4), overlapped);
            if (now != 0 || error() != GRANTED) {
                int why = error();
                close();
                throw new IllegalStateException("cannot hold " + path + ": error " + why);
            }
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private int error() {
        return state.get(JAVA_INT, 0);
    }

    public boolean held() {
        return held.get();
    }

    @Override
    public void close() {
        if (held.compareAndSet(true, false)) {
            try {
                int closed = (int) Kernel.CLOSE_HANDLE.invoke(state, file);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }
    }

    private static final class Kernel {
        private static final SymbolLookup DLL = SymbolLookup.libraryLookup("kernel32.dll", Arena.global());
        static final MethodHandle CREATE_FILE = call("CreateFileW",
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
        static final MethodHandle CREATE_EVENT = call("CreateEventW", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
        static final MethodHandle DEVICE_IO_CONTROL = call("DeviceIoControl",
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
        static final MethodHandle CLOSE_HANDLE = call("CloseHandle", FunctionDescriptor.of(JAVA_INT, ADDRESS));

        /** Each takes the place for GetLastError first. */
        private static MethodHandle call(String name, FunctionDescriptor signature) {
            return Linker.nativeLinker().downcallHandle(DLL.find(name).orElseThrow(), signature,
                    Linker.Option.captureCallState("GetLastError"));
        }
    }
}
