package com.clipbridge.agent.desktop;

import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.pairing.PairingResult;
import lombok.extern.slf4j.Slf4j;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.AWTException;
import java.awt.CheckboxMenuItem;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/**
 * Manages the OS SystemTray icon, menu controls, pairing window lifecycle, and non-blocking notifications.
 */
@Slf4j
public class TrayController {

    public interface Actions {
        void onTogglePause(boolean paused);
        void onPauseForMinutes(int minutes);
        void onToggleAutoCopy(boolean autoCopy);
        void onToggleAutoOpen(boolean autoOpen);
        void onOpenWebVault();
        void onPairWithCode(String serverUrl, String code, Consumer<PairingResult> resultCallback);
        void onUnpair();
        void onExit();
    }

    private final AgentConfig config;
    private final Actions actions;

    private TrayIcon trayIcon;
    private MenuItem statusItem;
    private CheckboxMenuItem pauseItem;
    private MenuItem pauseFiveMinItem;
    private CheckboxMenuItem autoCopyItem;
    private CheckboxMenuItem autoOpenItem;
    private MenuItem unpairItem;
    private PairingWindow pairingWindow;
    private volatile String currentServerUrl;

    public TrayController(AgentConfig config, Actions actions) {
        this.config = config;
        this.actions = actions;
        this.currentServerUrl = config.serverUrl();
    }

    public boolean initialize() {
        if (config.headless() || GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) {
            log.info("SystemTray disabled or unavailable; running ClipBridge agent in headless mode");
            return false;
        }

        try {
            PopupMenu menu = buildPopupMenu();
            trayIcon = new TrayIcon(createTrayBadgeIcon(), "ClipBridge Desktop Agent", menu);
            trayIcon.setImageAutoSize(true);
            SystemTray.getSystemTray().add(trayIcon);
            return true;
        } catch (AWTException | UnsupportedOperationException | SecurityException ex) {
            log.warn("Could not install SystemTray icon ({}); continuing headless", ex.getMessage());
            trayIcon = null;
            return false;
        }
    }

    public void showPairingWindow(String serverUrl) {
        if (config.headless() || GraphicsEnvironment.isHeadless()) {
            return;
        }
        if (serverUrl != null && !serverUrl.isBlank()) {
            this.currentServerUrl = serverUrl;
        }
        getOrCreatePairingWindow().show(this.currentServerUrl);
    }

    public void closePairingWindow() {
        if (pairingWindow != null) {
            pairingWindow.close();
        }
    }

    public static void showAlreadyRunningNotice(boolean headless) {
        if (headless || GraphicsEnvironment.isHeadless()) {
            return;
        }
        Runnable dialogTask = () -> JOptionPane.showMessageDialog(
                null,
                "ClipBridge is already running in the system tray.",
                "ClipBridge",
                JOptionPane.INFORMATION_MESSAGE
        );
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                dialogTask.run();
            } else {
                SwingUtilities.invokeAndWait(dialogTask);
            }
        } catch (Exception ex) {
            log.debug("Could not show already-running dialog: {}", ex.getMessage());
        }
    }

    public void updateState(
            boolean paired,
            boolean connected,
            boolean paused,
            boolean timedPaused,
            boolean autoCopy,
            boolean autoOpen
    ) {
        if (trayIcon == null) {
            return;
        }
        String statusText;
        if (!paired) {
            statusText = "ClipBridge — Not Paired";
        } else if (timedPaused) {
            statusText = "ClipBridge — Paused (5m)";
        } else if (paused) {
            statusText = "ClipBridge — Sync Paused";
        } else if (connected) {
            statusText = "ClipBridge — Connected";
        } else {
            statusText = "ClipBridge — Reconnecting...";
        }

        EventQueue.invokeLater(() -> {
            if (statusItem != null) {
                statusItem.setLabel(statusText);
            }
            if (pauseItem != null) {
                pauseItem.setState(paused || timedPaused);
                pauseItem.setEnabled(paired);
            }
            if (pauseFiveMinItem != null) {
                pauseFiveMinItem.setEnabled(paired);
            }
            if (autoCopyItem != null) {
                autoCopyItem.setState(autoCopy);
                autoCopyItem.setEnabled(paired);
            }
            if (autoOpenItem != null) {
                autoOpenItem.setState(autoOpen);
                autoOpenItem.setEnabled(paired);
            }
            if (unpairItem != null) {
                unpairItem.setEnabled(paired);
            }
            trayIcon.setToolTip(statusText);
        });
    }

    public void notifyInfo(String title, String message) {
        if (trayIcon == null) {
            return;
        }
        EventQueue.invokeLater(() -> trayIcon.displayMessage(title, message, TrayIcon.MessageType.INFO));
    }

    public void notifyWarning(String message) {
        if (trayIcon == null) {
            log.warn("Tray warning: {}", message);
            return;
        }
        EventQueue.invokeLater(() -> trayIcon.displayMessage("ClipBridge Warning", message, TrayIcon.MessageType.WARNING));
    }

    public void dispose() {
        closePairingWindow();
        TrayIcon icon = trayIcon;
        trayIcon = null;
        if (icon != null && !GraphicsEnvironment.isHeadless() && SystemTray.isSupported()) {
            EventQueue.invokeLater(() -> SystemTray.getSystemTray().remove(icon));
        }
    }

    private synchronized PairingWindow getOrCreatePairingWindow() {
        if (pairingWindow == null) {
            pairingWindow = new PairingWindow(
                    actions::onOpenWebVault,
                    actions::onPairWithCode
            );
        }
        return pairingWindow;
    }

    private PopupMenu buildPopupMenu() {
        PopupMenu menu = new PopupMenu();

        statusItem = new MenuItem("ClipBridge — Starting...");
        statusItem.setEnabled(false);

        pauseItem = new CheckboxMenuItem("Pause Sync", false);
        pauseItem.addItemListener(e -> actions.onTogglePause(pauseItem.getState()));

        pauseFiveMinItem = new MenuItem("Pause Sync for 5 min");
        pauseFiveMinItem.addActionListener(e -> actions.onPauseForMinutes(5));

        autoCopyItem = new CheckboxMenuItem("Auto-Copy Incoming", true);
        autoCopyItem.addItemListener(e -> actions.onToggleAutoCopy(autoCopyItem.getState()));

        autoOpenItem = new CheckboxMenuItem("Auto-Open URLs", false);
        autoOpenItem.addItemListener(e -> actions.onToggleAutoOpen(autoOpenItem.getState()));

        MenuItem openWebItem = new MenuItem("Open ClipBridge in browser");
        openWebItem.addActionListener(e -> actions.onOpenWebVault());

        MenuItem pairItem = new MenuItem("Pair Device...");
        pairItem.addActionListener(e -> showPairingWindow(currentServerUrl));

        unpairItem = new MenuItem("Sign out / unpair this PC");
        unpairItem.addActionListener(e -> actions.onUnpair());

        MenuItem exitItem = new MenuItem("Quit");
        exitItem.addActionListener(e -> actions.onExit());

        menu.add(statusItem);
        menu.addSeparator();
        menu.add(pauseItem);
        menu.add(pauseFiveMinItem);
        menu.add(autoCopyItem);
        menu.add(autoOpenItem);
        menu.addSeparator();
        menu.add(openWebItem);
        menu.add(pairItem);
        menu.add(unpairItem);
        menu.addSeparator();
        menu.add(exitItem);

        return menu;
    }

    public static BufferedImage createTrayBadgeIcon() {
        int size = 32;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(14, 165, 233));
            g.fillRoundRect(2, 2, size - 4, size - 4, 8, 8);
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.drawString("CB", 6, 21);
        } finally {
            g.dispose();
        }
        return img;
    }
}
