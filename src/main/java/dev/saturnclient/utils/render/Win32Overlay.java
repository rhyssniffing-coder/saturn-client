package dev.saturnclient.utils.render;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;

/**
 * A native Windows overlay window for stream-proof rendering.
 *
 * <p>The window is a borderless, topmost, click-through layered window positioned
 * exactly over the game's client area, flagged with
 * {@code SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE)}: Windows shows it
 * on the monitor, but the Desktop Window Manager skips it when composing frames
 * for captures (Game Capture, Window Capture and Display Capture on Windows 10
 * 2004+). Content is drawn with GDI in a paint pass driven by the game's own
 * message pump; a magic color key keeps the unpainted area fully transparent.
 *
 * <p>All Win32 calls go through the Foreign Function &amp; Memory API, so no extra
 * dependencies or native libraries are needed. Everything runs on the client
 * thread, which already pumps window messages through GLFW.
 */
public final class Win32Overlay {
    private static final int WM_PAINT = 0x000F;
    private static final int WM_LBUTTONDOWN = 0x0201;
    private static final int WM_DESTROY = 0x0002;
    private static final int GWL_EXSTYLE = -20;
    private static final int WS_POPUP = (int) 0x80000000L;
    private static final int WS_EX_TOPMOST = 0x00000008;
    private static final int WS_EX_TOOLWINDOW = 0x00000080;
    private static final int WS_EX_TRANSPARENT = 0x00000020;
    private static final int WS_EX_LAYERED = 0x00080000;
    private static final int WS_EX_NOACTIVATE = 0x08000000;
    private static final int LWA_COLORKEY = 0x00000001;
    private static final int WDA_EXCLUDEFROMCAPTURE = 0x00000011;
    private static final int SWP_NOACTIVATE = 0x0010;
    private static final int SW_SHOWNOACTIVATE = 4;
    private static final int PS_SOLID = 0;
    private static final int TRANSPARENT_BK = 1;
    /** Pure blue key color: the transparent parts of the overlay. */
    private static final int COLOR_KEY = 0x000001;

    private static final Linker LINKER = Linker.nativeLinker();
    private static final Arena GLOBAL = Arena.global();
    private static final SymbolLookup USER32 = SymbolLookup.libraryLookup("user32.dll", GLOBAL);
    private static final SymbolLookup GDI32 = SymbolLookup.libraryLookup("gdi32.dll", GLOBAL);

    private static final MethodHandle REGISTER_CLASS = down("user32", "RegisterClassW",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle CREATE_WINDOW_EX = down("user32", "CreateWindowExW",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle DEF_WINDOW_PROC = down("user32", "DefWindowProcW",
            FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
    private static final MethodHandle SHOW_WINDOW = down("user32", "ShowWindow",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle SET_LAYERED = down("user32", "SetLayeredWindowAttributes",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    private static final MethodHandle GET_WINDOW_LONG = down("user32", "GetWindowLongW",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle SET_WINDOW_LONG = down("user32", "SetWindowLongW",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT));
    private static final MethodHandle SET_DISPLAY_AFFINITY = down("user32", "SetWindowDisplayAffinity",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle SET_WINDOW_POS = down("user32", "SetWindowPos",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT));
    private static final MethodHandle DESTROY_WINDOW = down("user32", "DestroyWindow",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle BEGIN_PAINT = down("user32", "BeginPaint",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle END_PAINT = down("user32", "EndPaint",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle GET_DC = down("user32", "GetDC",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle RELEASE_DC = down("user32", "ReleaseDC",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle FILL_RECT = down("user32", "FillRect",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS));
    private static final MethodHandle GET_CLIENT_RECT = down("user32", "GetClientRect",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle CLIENT_TO_SCREEN = down("user32", "ClientToScreen",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle ENUM_WINDOWS = down("user32", "EnumWindows",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle GET_WINDOW_THREAD_PROCESS_ID = down("user32", "GetWindowThreadProcessId",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle IS_WINDOW_VISIBLE = down("user32", "IsWindowVisible",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle GET_WINDOW_TEXT = down("user32", "GetWindowTextW",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT));
    private static final MethodHandle CREATE_SOLID_BRUSH = down("gdi32", "CreateSolidBrush",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle DELETE_OBJECT = down("gdi32", "DeleteObject",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle CREATE_PEN = down("gdi32", "CreatePen",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT));
    private static final MethodHandle SELECT_OBJECT = down("gdi32", "SelectObject",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle RECTANGLE = down("gdi32", "Rectangle",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    private static final MethodHandle SET_TEXT_COLOR = down("gdi32", "SetTextColor",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle SET_BK_MODE = down("gdi32", "SetBkMode",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle TEXT_OUT = down("gdi32", "TextOutW",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));

    private static Win32Overlay active;
    private static MemorySegment classNamePointer;
    private static MemorySegment paintUpcall;

    /** Receives the client DC on every paint pass. */
    public interface Painter {
        void paint(MemorySegment hdc, Gdi gdi, int width, int height);
    }

    private final long handle;
    private final Painter painter;
    private volatile boolean destroyed;

    private Win32Overlay(long handle, Painter painter) {
        this.handle = handle;
        this.painter = painter;
    }

    public static boolean available() {
        return true;
    }

    /**
     * Creates the overlay covering {@code ownerHwnd}'s client area.
     * {@code painter} is invoked with the client DC on every paint pass.
     * Returns null when the platform refuses the window.
     */
    public static Win32Overlay create(long ownerHwnd, Painter painter) {
        if (active != null) return active;
        try (Arena arena = Arena.ofConfined()) {
            if (paintUpcall == null) {
                paintUpcall = LINKER.upcallStub(
                        MethodHandles.lookup().findStatic(Win32Overlay.class, "windowProc",
                                MethodType.methodType(long.class, MemorySegment.class, int.class,
                                        long.class, long.class)),
                        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                                ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG),
                        GLOBAL);
            }
            if (classNamePointer == null) {
                classNamePointer = wide(GLOBAL, "SaturnOverlayClass");
            }
            var windowClass = arena.allocate(80);
            windowClass.set(ValueLayout.JAVA_INT, 0, 0);           // style
            windowClass.set(ValueLayout.ADDRESS, 8, paintUpcall); // lpfnWndProc
            windowClass.set(ValueLayout.ADDRESS, 72, classNamePointer); // lpszClassName
            int atom = (int) REGISTER_CLASS.invoke(windowClass);
            if (atom == 0 && active == null) {
                // Class already registered from a previous session of this process.
            }

            var windowName = wide(arena, "Saturn");
            MemorySegment handleSegment = (MemorySegment) CREATE_WINDOW_EX.invoke(
                    WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_TRANSPARENT | WS_EX_LAYERED | WS_EX_NOACTIVATE,
                    classNamePointer, windowName,
                    WS_POPUP, -2000, -2000, 10, 10,
                    MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL);
            long handle = handleSegment.address();
            if (handle == 0) return null;

            // Color-key transparency + never steal focus + take the window out of captures.
            SET_LAYERED.invoke(handleSegment, COLOR_KEY, 0, LWA_COLORKEY);
            SET_DISPLAY_AFFINITY.invoke(handleSegment, WDA_EXCLUDEFROMCAPTURE);
            SHOW_WINDOW.invoke(handleSegment, SW_SHOWNOACTIVATE);

            active = new Win32Overlay(handle, painter);
            return active;
        } catch (Throwable error) {
            return null;
        }
    }

    /** Moves and sizes the overlay to the owner window's client area. */
    public void position(long ownerHwnd) {
        if (destroyed) return;
        try (Arena arena = Arena.ofConfined()) {
            var rect = arena.allocate(16);
            GET_CLIENT_RECT.invoke(MemorySegment.ofAddress(ownerHwnd), rect);
            int width = rect.get(ValueLayout.JAVA_INT, 8);
            int height = rect.get(ValueLayout.JAVA_INT, 12);
            var point = arena.allocate(8);
            point.set(ValueLayout.JAVA_INT, 0, 0);
            point.set(ValueLayout.JAVA_INT, 4, 0);
            CLIENT_TO_SCREEN.invoke(MemorySegment.ofAddress(ownerHwnd), point);
            int x = point.get(ValueLayout.JAVA_INT, 0);
            int y = point.get(ValueLayout.JAVA_INT, 4);
            SET_WINDOW_POS.invoke(MemorySegment.ofAddress(handle), MemorySegment.ofAddress(-1),
                    x, y, width, height, SWP_NOACTIVATE);
        } catch (Throwable ignored) {
        }
    }

    /** Repaints outside WM_PAINT (direct DC draw, used when the snapshot changes). */
    public void repaint() {
        if (destroyed) return;
        try (Arena arena = Arena.ofConfined()) {
            var ps = arena.allocate(96);
            var hdc = (MemorySegment) BEGIN_PAINT.invoke(MemorySegment.ofAddress(handle), ps);
            paint(hdc);
            END_PAINT.invoke(MemorySegment.ofAddress(handle), ps);
        } catch (Throwable ignored) {
        }
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        if (active == this) active = null;
        try {
            DESTROY_WINDOW.invoke(MemorySegment.ofAddress(handle));
        } catch (Throwable ignored) {
        }
    }

    /** The shared window procedure: paint on demand, everything else to Windows. */
    private static long windowProc(MemorySegment hwnd, int message, long wParam, long lParam) {
        if (message == WM_PAINT && active != null && active.handle == hwnd.address()) {
            try (Arena arena = Arena.ofConfined()) {
                var ps = arena.allocate(96);
                var hdc = (MemorySegment) BEGIN_PAINT.invoke(hwnd, ps);
                active.paint(hdc);
                END_PAINT.invoke(hwnd, ps);
            } catch (Throwable ignored) {
            }
            return 0;
        }
        if (message == WM_DESTROY) return 0;
        if (message == WM_LBUTTONDOWN) return 0; // click-through safety net
        try {
            return (long) DEF_WINDOW_PROC.invoke(hwnd, message, wParam, lParam);
        } catch (Throwable error) {
            return 0;
        }
    }

    private void paint(MemorySegment hdc) {
        if (destroyed) return;
        try (Arena arena = Arena.ofConfined()) {
            var rect = arena.allocate(16);
            GET_CLIENT_RECT.invoke(MemorySegment.ofAddress(handle), rect);
            int width = rect.get(ValueLayout.JAVA_INT, 8);
            int height = rect.get(ValueLayout.JAVA_INT, 12);

            // Transparent key-color wash, then the painter's content on top.
            var keyBrush = (MemorySegment) CREATE_SOLID_BRUSH.invoke(COLOR_KEY);
            var keyRect = arena.allocate(16);
            keyRect.set(ValueLayout.JAVA_INT, 0, 0);
            keyRect.set(ValueLayout.JAVA_INT, 4, 0);
            keyRect.set(ValueLayout.JAVA_INT, 8, width);
            keyRect.set(ValueLayout.JAVA_INT, 12, height);
            FILL_RECT.invoke(hdc, keyRect, keyBrush);
            DELETE_OBJECT.invoke(keyBrush);

            SET_BK_MODE.invoke(hdc, TRANSPARENT_BK);
            painter.paint(hdc, new Gdi(), width, height);
        } catch (Throwable ignored) {
        }
    }

    /** GDI helpers handed to the painter callback. */    public static final class Gdi {
        private final Arena arena = Arena.ofConfined();

        public void box(MemorySegment hdc, int x1, int y1, int x2, int y2, int rgb, int thickness) {
            try {
                int rgbBgr = toBgr(rgb);
                var pen = (MemorySegment) CREATE_PEN.invoke(PS_SOLID, thickness, rgbBgr);
                SELECT_OBJECT.invoke(hdc, pen);
                RECTANGLE.invoke(hdc, x1, y1, x2, y2);
                DELETE_OBJECT.invoke(pen);
            } catch (Throwable ignored) {
            }
        }

        public void text(MemorySegment hdc, String value, int x, int y, int rgb) {
            try {
                var wide = arena.allocateFrom(value + "\0", StandardCharsets.UTF_16LE);
                SET_TEXT_COLOR.invoke(hdc, toBgr(rgb));
                TEXT_OUT.invoke(hdc, x, y, wide, value.length());
            } catch (Throwable ignored) {
            }
        }

        private static int toBgr(int rgb) {
            // COLORREF is 0x00BBGGRR; our colors arrive as 0xRRGGBB.
            int r = rgb >> 16 & 0xFF;
            int g = rgb >> 8 & 0xFF;
            int b = rgb & 0xFF;
            return b << 16 | g << 8 | r;
        }
    }

    private static MemorySegment wide(Arena arena, String value) {
        return arena.allocateFrom(value + "\0", StandardCharsets.UTF_16LE);
    }

    private static long enumPid;
    private static long enumResult;
    private static MemorySegment scratch = GLOBAL.allocate(1024);

    /**
     * Finds the game's top-level window: the first visible window of this process
     * whose title does not belong to one of our own overlay windows.
     */
    public static long findGameWindow() {
        if (!available()) return 0;
        try {
            enumPid = ProcessHandle.current().pid();
            enumResult = 0;
            var callback = LINKER.upcallStub(
                    MethodHandles.lookup().findStatic(Win32Overlay.class, "enumProc",
                            MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class)),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
                    GLOBAL);
            ENUM_WINDOWS.invoke(callback, MemorySegment.NULL);
            return enumResult;
        } catch (Throwable error) {
            return 0;
        }
    }

    private static int enumProc(MemorySegment hwnd, MemorySegment lparam) {
        try {
            GET_WINDOW_THREAD_PROCESS_ID.invoke(hwnd, scratch);
            if (scratch.get(ValueLayout.JAVA_INT, 0) != enumPid) return 1;
            if ((int) IS_WINDOW_VISIBLE.invoke(hwnd) == 0) return 1;
            int length = (int) GET_WINDOW_TEXT.invoke(hwnd, scratch, 512);
            if (length <= 0) return 1;
            byte[] titleBytes = new byte[length * 2];
            MemorySegment.copy(scratch, ValueLayout.JAVA_BYTE, 0, titleBytes, 0, titleBytes.length);
            var title = new String(titleBytes, StandardCharsets.UTF_16LE);
            if (title.equals("Saturn")) return 1; // our own overlay window
            enumResult = hwnd.address();
            return 0;
        } catch (Throwable error) {
            return 1;
        }
    }

    private static MethodHandle down(String library, String function, FunctionDescriptor descriptor) {
        var lookup = "user32".equals(library) ? USER32 : GDI32;
        return LINKER.downcallHandle(lookup.find(function).orElseThrow(), descriptor);
    }
}
