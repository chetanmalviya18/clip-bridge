package com.clipbridge.agent.desktop;

import com.clipbridge.agent.pairing.PairingResult;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.function.Consumer;

/**
 * First-run and re-pairing Swing window shown only when a graphical display is available.
 */
public class PairingWindow {

    @FunctionalInterface
    public interface PairHandler {
        void pair(String serverUrl, String code, Consumer<PairingResult> callback);
    }

    private final Runnable onOpenBrowser;
    private final PairHandler pairHandler;

    private JFrame frame;
    private JTextField codeField;
    private JTextField serverUrlField;
    private JPanel advancedPanel;
    private JButton advancedToggle;
    private JButton pairButton;
    private JButton openWebButton;
    private JTextArea errorArea;

    public PairingWindow(Runnable onOpenBrowser, PairHandler pairHandler) {
        this.onOpenBrowser = onOpenBrowser;
        this.pairHandler = pairHandler;
    }

    public void show(String initialServerUrl) {
        SwingUtilities.invokeLater(() -> {
            if (frame != null && frame.isDisplayable()) {
                if (initialServerUrl != null && !initialServerUrl.isBlank() && serverUrlField != null) {
                    serverUrlField.setText(initialServerUrl);
                }
                frame.setVisible(true);
                frame.toFront();
                frame.requestFocus();
                if (codeField != null) {
                    codeField.requestFocusInWindow();
                }
                return;
            }
            createAndShow(initialServerUrl);
        });
    }

    public void close() {
        SwingUtilities.invokeLater(() -> {
            if (frame != null) {
                frame.dispose();
                frame = null;
            }
        });
    }

    private void createAndShow(String initialServerUrl) {
        applySystemLookAndFeel();

        frame = new JFrame("Connect ClipBridge");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setResizable(false);
        frame.setIconImage(TrayController.createTrayBadgeIcon());
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                frame = null;
            }
        });

        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        JLabel title = new JLabel("Pair this PC with ClipBridge");
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel step1 = new JLabel("1. Open ClipBridge in your browser, go to Devices, and click Generate code.");
        step1.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        step1.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel step2 = new JLabel("2. Enter the 6-digit pairing code below.");
        step2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        step2.setAlignmentX(Component.LEFT_ALIGNMENT);

        openWebButton = new JButton("Open ClipBridge in browser");
        openWebButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        openWebButton.addActionListener(e -> onOpenBrowser.run());

        JPanel codeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        codeRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel codeLabel = new JLabel("6-digit code:");
        codeField = new JTextField(10);
        codeField.setFont(new Font(Font.MONOSPACED, Font.BOLD, 16));
        codeField.setHorizontalAlignment(JTextField.CENTER);
        ((AbstractDocument) codeField.getDocument()).setDocumentFilter(new SixDigitDocumentFilter());

        pairButton = new JButton("Pair");
        pairButton.setPreferredSize(new Dimension(92, 30));
        pairButton.addActionListener(e -> submitPairing());

        codeRow.add(codeLabel);
        codeRow.add(codeField);
        codeRow.add(pairButton);

        advancedToggle = new JButton("Advanced");
        advancedToggle.setText("\u25B6 Advanced");
        advancedToggle.setBorderPainted(false);
        advancedToggle.setContentAreaFilled(false);
        advancedToggle.setFocusPainted(false);
        advancedToggle.setForeground(new Color(37, 99, 235));
        advancedToggle.setAlignmentX(Component.LEFT_ALIGNMENT);
        advancedToggle.addActionListener(e -> toggleAdvanced());

        advancedPanel = new JPanel(new BorderLayout(8, 4));
        advancedPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        advancedPanel.setBorder(BorderFactory.createEmptyBorder(4, 0, 6, 0));
        JLabel serverLabel = new JLabel("Server URL:");
        serverUrlField = new JTextField(initialServerUrl != null ? initialServerUrl : "", 26);
        advancedPanel.add(serverLabel, BorderLayout.WEST);
        advancedPanel.add(serverUrlField, BorderLayout.CENTER);
        advancedPanel.setVisible(false);

        errorArea = new JTextArea();
        errorArea.setEditable(false);
        errorArea.setOpaque(false);
        errorArea.setLineWrap(true);
        errorArea.setWrapStyleWord(true);
        errorArea.setForeground(new Color(185, 28, 28));
        errorArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        errorArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        errorArea.setVisible(false);

        root.add(title);
        root.add(Box.createVerticalStrut(10));
        root.add(step1);
        root.add(Box.createVerticalStrut(3));
        root.add(step2);
        root.add(Box.createVerticalStrut(10));
        root.add(openWebButton);
        root.add(Box.createVerticalStrut(14));
        root.add(codeRow);
        root.add(Box.createVerticalStrut(10));
        root.add(advancedToggle);
        root.add(advancedPanel);
        root.add(Box.createVerticalStrut(6));
        root.add(errorArea);

        frame.setContentPane(root);
        frame.getRootPane().setDefaultButton(pairButton);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        codeField.requestFocusInWindow();
    }

    private void toggleAdvanced() {
        boolean nextVisible = !advancedPanel.isVisible();
        advancedPanel.setVisible(nextVisible);
        advancedToggle.setText((nextVisible ? "\u25BC " : "\u25B6 ") + "Advanced");
        frame.pack();
    }

    private void submitPairing() {
        String code = codeField.getText() == null ? "" : codeField.getText().trim();
        if (!code.matches("^\\d{6}$")) {
            showError("Please enter the 6-digit numeric pairing code.");
            codeField.requestFocusInWindow();
            return;
        }

        String serverUrl = serverUrlField != null ? serverUrlField.getText().trim() : "";
        setBusy(true);
        showError(null);

        pairHandler.pair(serverUrl, code, result -> SwingUtilities.invokeLater(() -> {
            if (frame == null) {
                return;
            }
            setBusy(false);
            switch (result) {
                case PairingResult.Success ignored -> frame.dispose();
                case PairingResult.Failure failure -> {
                    showError(failure.message());
                    codeField.requestFocusInWindow();
                    codeField.selectAll();
                }
            }
        }));
    }

    private void setBusy(boolean busy) {
        codeField.setEnabled(!busy);
        serverUrlField.setEnabled(!busy);
        pairButton.setEnabled(!busy);
        openWebButton.setEnabled(!busy);
        pairButton.setText(busy ? "Pairing..." : "Pair");
    }

    private void showError(String message) {
        if (message == null || message.isBlank()) {
            errorArea.setText("");
            errorArea.setVisible(false);
        } else {
            errorArea.setText(message);
            errorArea.setVisible(true);
        }
        frame.pack();
    }

    private static void applySystemLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Fall back to default Swing look and feel
        }
    }

    /**
     * Restricts text entry and clipboard paste in the code box to at most 6 digits.
     */
    static final class SixDigitDocumentFilter extends DocumentFilter {

        @Override
        public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr)
                throws BadLocationException {
            replace(fb, offset, 0, string, attr);
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs)
                throws BadLocationException {
            String current = fb.getDocument().getText(0, fb.getDocument().getLength());
            String digitsOnly = extractDigits(text);
            String candidate = current.substring(0, offset) + digitsOnly + current.substring(offset + length);
            if (candidate.length() <= 6) {
                super.replace(fb, offset, length, digitsOnly, attrs);
            } else {
                int remaining = 6 - (current.length() - length);
                if (remaining > 0) {
                    super.replace(fb, offset, length, digitsOnly.substring(0, remaining), attrs);
                }
            }
        }

        private static String extractDigits(String value) {
            if (value == null || value.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder(value.length());
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c >= '0' && c <= '9') {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
    }
}
