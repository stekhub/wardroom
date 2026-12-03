package io.github.stekhub.wardroom.windows.internal;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.plaf.basic.BasicButtonUI;

/**
 * A question or a message of the Windows app outside its window (spec 026), drawn by Wardroom in the look of the
 * dialogs of Windows 11: light or dark as the windows of Windows are, with the logo in the title bar. The dialogs of
 * Java look like another program.
 *
 * <p>Tab moves between the buttons, Enter and Space press the one with the focus, and Escape answers no.
 */
final class MessageDialog {

    private record Colors(Color content, Color buttonBar, Color line, Color text, Color mutedText, Color button,
            Color buttonHover, Color buttonBorder, Color primary, Color primaryHover, Color primaryText,
            Color focus) {

        static final Colors LIGHT = new Colors(new Color(0xFFFFFF), new Color(0xF3F3F3), new Color(0xE5E5E5),
                new Color(0x1A1A1A), new Color(0x5E5E5E), new Color(0xFBFBFB), new Color(0xF0F0F0),
                new Color(0xD1D1D1), new Color(0x0374CF), new Color(0x0367B8), new Color(0xFFFFFF),
                new Color(0x1A1A1A));
        static final Colors DARK = new Colors(new Color(0x2B2B2B), new Color(0x202020), new Color(0x1D1D1D),
                new Color(0xFFFFFF), new Color(0xC5C5C5), new Color(0x373737), new Color(0x414141),
                new Color(0x4A4A4A), new Color(0x4DB5FB), new Color(0x47A6E6), new Color(0x000000),
                new Color(0xFFFFFF));
    }

    private static final String FONT_NAME = "Segoe UI";
    private static final int TEXT_WIDTH = 400;

    private final Colors colors;
    private final JDialog dialog;
    private boolean confirmed;

    private MessageDialog(boolean light, String title, String heading, String message, String confirmLabel,
            String closeLabel) {
        this.colors = light ? Colors.LIGHT : Colors.DARK;
        this.dialog = new JDialog();
        dialog.setTitle(title);
        dialog.setModal(true);
        dialog.setResizable(false);
        dialog.setAlwaysOnTop(true);
        dialog.setIconImages(WindowsLook.logo(light));
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        JButton closeButton = button(closeLabel, false);
        closeButton.addActionListener(event -> dialog.dispose());
        JPanel buttons = new JPanel(new GridLayout(1, 0, 8, 0));
        buttons.setBackground(colors.buttonBar());
        buttons.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, colors.line()),
                BorderFactory.createEmptyBorder(20, 24, 20, 24)));
        if (confirmLabel != null) {
            JButton confirmButton = button(confirmLabel, true);
            confirmButton.addActionListener(event -> {
                confirmed = true;
                dialog.dispose();
            });
            buttons.add(confirmButton);
        } else {
            buttons.add(Box.createGlue());
        }
        buttons.add(closeButton);

        JPanel content = new JPanel(new BorderLayout());
        content.setBackground(colors.content());
        content.add(text(heading, message), BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        content.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
        content.getActionMap().put("close", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                dialog.dispose();
            }
        });
        dialog.setContentPane(content);
        dialog.pack();
        dialog.setLocationRelativeTo(null);
        if (!light) {
            WindowsLook.darkTitleBar(dialog);
        }
        // The careful answer has the focus, so a quick Enter changes nothing.
        closeButton.requestFocusInWindow();
    }

    /**
     * Asks a question and waits for the answer. Call it on the event thread of AWT.
     *
     * @return whether the owner chose the confirming button; closing the dialog and Escape answer no
     */
    static boolean confirm(String title, String heading, String message, String confirmLabel, String cancelLabel) {
        MessageDialog question = new MessageDialog(WindowsLook.windowsAreLight(), title, heading, message,
                confirmLabel, cancelLabel);
        question.dialog.setVisible(true);
        return question.confirmed;
    }

    /** Shows a message and waits until it is closed. */
    static void show(String title, String heading, String message, String closeLabel) {
        new MessageDialog(WindowsLook.windowsAreLight(), title, heading, message, null, closeLabel)
                .dialog.setVisible(true);
    }

    /** For a look at a dialog without showing it. */
    static JDialog build(boolean light, String title, String heading, String message, String confirmLabel,
            String closeLabel) {
        return new MessageDialog(light, title, heading, message, confirmLabel, closeLabel).dialog;
    }

    private JComponent text(String heading, String message) {
        JLabel headingLabel = new JLabel(heading);
        headingLabel.setFont(new Font(FONT_NAME + " Semibold", Font.PLAIN, 20));
        headingLabel.setForeground(colors.text());
        headingLabel.setAlignmentX(JComponent.LEFT_ALIGNMENT);

        JTextArea messageArea = new JTextArea(message);
        messageArea.setFont(new Font(FONT_NAME, Font.PLAIN, 14));
        messageArea.setForeground(colors.mutedText());
        messageArea.setOpaque(false);
        messageArea.setEditable(false);
        messageArea.setFocusable(false);
        messageArea.setLineWrap(true);
        messageArea.setWrapStyleWord(true);
        messageArea.setBorder(null);
        messageArea.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        // The width decides where the lines break; the height then follows from the text.
        messageArea.setSize(TEXT_WIDTH, Short.MAX_VALUE);
        messageArea.setPreferredSize(new Dimension(TEXT_WIDTH, messageArea.getPreferredSize().height));
        // A screen reader reads the heading and the text as the description of the dialog.
        headingLabel.getAccessibleContext().setAccessibleDescription(message);

        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        panel.add(headingLabel);
        panel.add(Box.createVerticalStrut(12));
        panel.add(messageArea);
        return panel;
    }

    private JButton button(String label, boolean primary) {
        JButton button = new JButton(label) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean hover = getModel().isRollover() || getModel().isPressed();
                Color fill = primary ? (hover ? colors.primaryHover() : colors.primary())
                        : (hover ? colors.buttonHover() : colors.button());
                pen.setColor(fill);
                pen.fillRoundRect(2, 2, getWidth() - 4, getHeight() - 4, 8, 8);
                if (!primary) {
                    pen.setColor(colors.buttonBorder());
                    pen.drawRoundRect(2, 2, getWidth() - 5, getHeight() - 5, 8, 8);
                }
                if (isFocusOwner()) {
                    pen.setColor(colors.focus());
                    pen.setStroke(new java.awt.BasicStroke(2f));
                    pen.drawRoundRect(1, 1, getWidth() - 2, getHeight() - 2, 10, 10);
                }
                pen.dispose();
                super.paintComponent(graphics);
            }
        };
        button.setUI(new BasicButtonUI());
        button.setFont(new Font(FONT_NAME, Font.PLAIN, 14));
        button.setForeground(primary ? colors.primaryText() : colors.text());
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setRolloverEnabled(true);
        button.setBorder(BorderFactory.createEmptyBorder(8, 16, 9, 16));
        button.setPreferredSize(new Dimension(Math.max(140, button.getPreferredSize().width), 36));
        button.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent event) {
                button.repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent event) {
                button.repaint();
            }
        });
        // Enter presses the button that has the focus, as in the dialogs of Windows.
        button.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "press");
        button.getActionMap().put("press", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                button.doClick();
            }
        });
        return button;
    }
}
