package io.github.stekhub.wardroom.windows.internal;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.DWORDByReference;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.win32.StdCallLibrary;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import lombok.extern.slf4j.Slf4j;

/**
 * The logo as the icon of the window, in the sizes Windows asks for. The browser of the window makes its icon from
 * the small icon of the page, and Windows stretches that for the taskbar, which looks blurred. So Wardroom gives the
 * window its icon itself.
 *
 * <p>The icons belong to this process and are gone when it ends.
 */
@Slf4j
final class WindowIcon {

    private static final int LARGEST_SIZE = 256;

    /** {@code SM_CXICON} and {@code SM_CXSMICON}: the sizes of a large and a small icon on this screen. */
    private static final int LARGE_ICON_SIZE = 11;
    private static final int SMALL_ICON_SIZE = 49;

    private static final int WM_GETICON = 0x007F;
    private static final int WM_SETICON = 0x0080;
    private static final int ICON_SMALL = 0;
    private static final int ICON_BIG = 1;

    /** The version of the icon format since Windows 2000. */
    private static final int ICON_FORMAT_VERSION = 0x00030000;

    private static final int SMTO_ABORTIFHUNG = 0x0002;
    private static final int TIME_FOR_AN_ANSWER_MILLIS = 500;

    private final Pointer large;
    private final Pointer small;

    private WindowIcon(Pointer large, Pointer small) {
        this.large = large;
        this.small = small;
    }

    /** @return the icon for the taskbar as it is now, or {@code null} when it could not be made */
    static WindowIcon create() {
        try {
            BufferedImage logo = read(WindowsLook.taskbarIsLight());
            Pointer large = icon(logo, User32.INSTANCE.GetSystemMetrics(LARGE_ICON_SIZE));
            Pointer small = icon(logo, User32.INSTANCE.GetSystemMetrics(SMALL_ICON_SIZE));
            if (large == null || small == null) {
                log.warn("Windows did not accept the icon of the window; the window keeps the icon of its browser");
                return null;
            }
            return new WindowIcon(large, small);
        } catch (IOException | RuntimeException | UnsatisfiedLinkError e) {
            log.warn("The icon of the window could not be made ({}); the window keeps the icon of its browser",
                    e.toString());
            return null;
        }
    }

    /** Gives the window the icon, unless it already has it. */
    void applyTo(HWND window) {
        if (!has(window, ICON_BIG, large)) {
            send(window, WM_SETICON, ICON_BIG, Pointer.nativeValue(large));
        }
        if (!has(window, ICON_SMALL, small)) {
            send(window, WM_SETICON, ICON_SMALL, Pointer.nativeValue(small));
        }
    }

    private static boolean has(HWND window, int kind, Pointer icon) {
        Long current = send(window, WM_GETICON, kind, 0);
        // Windows answers with the lower 32 bits of the handle, which are the ones that count.
        return current != null && current == (Pointer.nativeValue(icon) & 0xFFFFFFFFL);
    }

    /** @return the answer of the window, or {@code null} when it did not answer in time */
    private static Long send(HWND window, int message, int kind, long value) {
        DWORDByReference answer = new DWORDByReference();
        boolean answered = User32.INSTANCE.SendMessageTimeout(window, message, new WPARAM(kind), new LPARAM(value),
                SMTO_ABORTIFHUNG, TIME_FOR_AN_ANSWER_MILLIS, answer).longValue() != 0;
        return answered ? answer.getValue().longValue() & 0xFFFFFFFFL : null;
    }

    private static BufferedImage read(boolean onLight) throws IOException {
        String name = (onLight ? "tray-on-light-" : "tray-on-dark-") + LARGEST_SIZE + ".png";
        try (InputStream resource = WindowIcon.class.getResourceAsStream(name)) {
            if (resource == null) {
                throw new IOException("The icon " + name + " is missing from the application");
            }
            return ImageIO.read(resource);
        }
    }

    private static Pointer icon(BufferedImage logo, int size) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(scaled(logo, Math.clamp(size, 16, LARGEST_SIZE)), "png", png);
        byte[] bytes = png.toByteArray();
        return IconLibrary.INSTANCE.CreateIconFromResourceEx(bytes, bytes.length, true, ICON_FORMAT_VERSION, 0, 0, 0);
    }

    /** Scales down in steps of at most a half, which keeps thin lines. */
    static BufferedImage scaled(BufferedImage image, int size) {
        BufferedImage current = image;
        while (current.getWidth() > size) {
            int next = Math.max(size, current.getWidth() / 2);
            BufferedImage smaller = new BufferedImage(next, next, BufferedImage.TYPE_INT_ARGB);
            Graphics2D pen = smaller.createGraphics();
            pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            pen.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            pen.drawImage(current, 0, 0, next, next, null);
            pen.dispose();
            current = smaller;
        }
        return current;
    }

    /** The one function of Windows for icons that the library does not have. */
    private interface IconLibrary extends StdCallLibrary {

        IconLibrary INSTANCE = Native.load("user32", IconLibrary.class);

        Pointer CreateIconFromResourceEx(byte[] iconBytes, int length, boolean isIcon, int version, int width,
                int height, int flags);
    }
}
