package io.github.stekhub.wardroom.windows.internal;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.basic.BasicCheckBoxMenuItemUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;

/**
 * The menu of the icon in the notification area (spec 026), drawn by Wardroom in the look of the menus of Windows 11:
 * its colors for a dark or a light taskbar, its font, rounded corners. The menu of AWT looks like an old program and
 * cannot show every character.
 *
 * <p>It is a Swing menu, so the arrow keys, Enter and Escape work. Swing needs a window that owns the menu and has the
 * focus; an invisible one is opened for as long as the menu is shown.
 */
final class TrayPopup {

    /**
     * What the menu does.
     *
     * @param startWithWindowsAvailable whether "Start with Windows" can be chosen
     * @param startWithWindowsEnabled   reads the current state of "Start with Windows"
     * @param setStartWithWindows       changes it
     */
    record Actions(Runnable open, boolean startWithWindowsAvailable, BooleanSupplier startWithWindowsEnabled,
            Consumer<Boolean> setStartWithWindows, Runnable resetAccount, Runnable quit) {
    }

    private record Colors(Color background, Color text, Color disabledText, Color highlight, Color separator) {

        static final Colors ON_DARK = new Colors(new Color(0x2C2C2C), new Color(0xFFFFFF), new Color(0x8A8A8A),
                new Color(0x3F3F3F), new Color(0x4A4A4A));
        static final Colors ON_LIGHT = new Colors(new Color(0xF9F9F9), new Color(0x1A1A1A), new Color(0x8F8F8F),
                new Color(0xE8E8E8), new Color(0xD6D6D6));
    }

    private static final Font FONT = new Font("Segoe UI", Font.PLAIN, 14);
    private static final int ROUNDING = 8;
    private static final int CHECK_SIZE = 16;

    private final Colors colors;
    private final Actions actions;
    private final JPopupMenu menu;
    private final JCheckBoxMenuItem startWithWindows;
    private JDialog owner;

    TrayPopup(boolean lightTaskbar, Actions actions) {
        this.colors = lightTaskbar ? Colors.ON_LIGHT : Colors.ON_DARK;
        this.actions = actions;
        this.startWithWindows = new JCheckBoxMenuItem("Start with Windows");
        this.menu = build();
    }

    /** For a look at the menu without showing it. */
    JPopupMenu menu() {
        return menu;
    }

    /** Shows the menu at the mouse pointer, above it when there is room, as the taskbar is usually at the bottom. */
    void showAtPointer() {
        EventQueue.invokeLater(() -> {
            startWithWindows.setSelected(actions.startWithWindowsEnabled().getAsBoolean());
            Point pointer = MouseInfo.getPointerInfo().getLocation();
            Rectangle screen = usableAreaAt(pointer);
            Dimension size = menu.getPreferredSize();
            int left = Math.max(screen.x, Math.min(pointer.x, screen.x + screen.width - size.width));
            int top = pointer.y - size.height >= screen.y ? pointer.y - size.height : pointer.y;
            top = Math.max(screen.y, Math.min(top, screen.y + screen.height - size.height));

            JDialog ownerWindow = owner();
            ownerWindow.setLocation(left, top);
            ownerWindow.setVisible(true);
            ownerWindow.toFront();
            ownerWindow.requestFocus();
            menu.show(ownerWindow.getContentPane(), 0, 0);
            EventQueue.invokeLater(this::roundTheCorners);
        });
    }

    private JPopupMenu build() {
        JPopupMenu popup = new JPopupMenu();
        popup.setUI(new BasicPopupMenuUI());
        popup.setBackground(colors.background());
        popup.setOpaque(true);
        popup.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                // Nothing to prepare.
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
                hideOwner();
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent event) {
                hideOwner();
            }
        });

        popup.add(item(new JMenuItem("Open"), actions.open()));
        startWithWindows.setEnabled(actions.startWithWindowsAvailable());
        popup.add(item(startWithWindows,
                () -> actions.setStartWithWindows().accept(startWithWindows.isSelected())));
        popup.add(item(new JMenuItem("Reset account…"), actions.resetAccount()));
        popup.add(new Separator());
        popup.add(item(new JMenuItem("Quit"), actions.quit()));
        return popup;
    }

    private JMenuItem item(JMenuItem item, Runnable action) {
        item.setUI(item instanceof JCheckBoxMenuItem ? new CheckItemLook() : new ItemLook());
        item.setFont(FONT);
        item.setOpaque(false);
        item.setBackground(colors.background());
        item.setForeground(colors.text());
        item.setBorder(BorderFactory.createEmptyBorder(7, 6, 7, 28));
        item.setIconTextGap(8);
        item.addActionListener(event -> action.run());
        return item;
    }

    private void paintHighlight(Graphics graphics, JMenuItem item) {
        if (item.isEnabled() && (item.getModel().isArmed() || item.isSelected() && !(item instanceof JCheckBoxMenuItem))) {
            Graphics2D pen = (Graphics2D) graphics.create();
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.setColor(colors.highlight());
            pen.fillRoundRect(0, 0, item.getWidth(), item.getHeight(), ROUNDING, ROUNDING);
            pen.dispose();
        }
    }

    /** The colors of the menu instead of the ones of the look and feel. */
    private final class ItemLook extends BasicMenuItemUI {

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = colors.highlight();
            selectionForeground = colors.text();
            disabledForeground = colors.disabledText();
            // Every entry keeps room for a check mark, so the texts stand in one line.
            checkIcon = new CheckMark(false);
            arrowIcon = null;
        }

        @Override
        protected void paintBackground(Graphics graphics, JMenuItem item, Color background) {
            paintHighlight(graphics, item);
        }
    }

    private final class CheckItemLook extends BasicCheckBoxMenuItemUI {

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = colors.highlight();
            selectionForeground = colors.text();
            disabledForeground = colors.disabledText();
            checkIcon = new CheckMark(true);
            arrowIcon = null;
        }

        @Override
        protected void paintBackground(Graphics graphics, JMenuItem item, Color background) {
            paintHighlight(graphics, item);
        }
    }

    /** The check mark of "Start with Windows"; an empty place of the same size for the other entries. */
    private final class CheckMark implements Icon {

        private final boolean drawn;

        CheckMark(boolean drawn) {
            this.drawn = drawn;
        }

        @Override
        public void paintIcon(Component component, Graphics graphics, int left, int top) {
            if (!drawn || !(component instanceof JMenuItem item) || !item.isSelected()) {
                return;
            }
            Graphics2D pen = (Graphics2D) graphics.create();
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            pen.setColor(item.isEnabled() ? colors.text() : colors.disabledText());
            pen.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D mark = new Path2D.Double();
            mark.moveTo(left + 3.0, top + 8.5);
            mark.lineTo(left + 6.5, top + 12.0);
            mark.lineTo(left + 13.0, top + 4.5);
            pen.draw(mark);
            pen.dispose();
        }

        @Override
        public int getIconWidth() {
            return CHECK_SIZE;
        }

        @Override
        public int getIconHeight() {
            return CHECK_SIZE;
        }
    }

    private final class Separator extends JComponent {

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(1, 9);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            graphics.setColor(colors.separator());
            graphics.fillRect(0, getHeight() / 2, getWidth(), 1);
        }
    }

    /** The invisible window that owns the menu and has the focus while the menu is shown. */
    private JDialog owner() {
        if (owner == null) {
            JDialog dialog = new JDialog();
            dialog.setUndecorated(true);
            dialog.setType(Window.Type.UTILITY);
            dialog.setAlwaysOnTop(true);
            dialog.setSize(1, 1);
            dialog.setOpacity(0f);
            dialog.addWindowFocusListener(new WindowAdapter() {
                @Override
                public void windowLostFocus(WindowEvent event) {
                    // A click anywhere else closes the menu, as every menu of Windows does.
                    menu.setVisible(false);
                }
            });
            owner = dialog;
        }
        return owner;
    }

    private void hideOwner() {
        if (owner != null) {
            EventQueue.invokeLater(() -> owner.setVisible(false));
        }
    }

    private void roundTheCorners() {
        Window window = SwingUtilities.getWindowAncestor(menu);
        if (window != owner) {
            WindowsLook.roundTheCorners(window);
        }
    }

    private static Rectangle usableAreaAt(Point pointer) {
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration configuration = device.getDefaultConfiguration();
            Rectangle bounds = configuration.getBounds();
            if (bounds.contains(pointer)) {
                Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
                return new Rectangle(bounds.x + insets.left, bounds.y + insets.top,
                        bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
            }
        }
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    }
}
