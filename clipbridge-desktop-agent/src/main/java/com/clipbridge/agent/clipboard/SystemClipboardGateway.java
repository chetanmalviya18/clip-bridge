package com.clipbridge.agent.clipboard;

import lombok.extern.slf4j.Slf4j;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * AWT SystemClipboard gateway checking flavor availability before reading and tolerating OS locks.
 */
@Slf4j
public class SystemClipboardGateway implements ClipboardGateway {

    @Override
    public Optional<ClipboardSnapshot> readCurrent() {
        if (GraphicsEnvironment.isHeadless()) {
            return Optional.empty();
        }
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            Transferable transferable = clipboard.getContents(null);
            if (transferable == null) {
                return Optional.empty();
            }

            if (transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                Object raw = transferable.getTransferData(DataFlavor.stringFlavor);
                if (raw instanceof String text) {
                    return Optional.of(new ClipboardSnapshot.TextSnapshot(
                            text,
                            text.getBytes(StandardCharsets.UTF_8)
                    ));
                }
            }

            if (transferable.isDataFlavorSupported(DataFlavor.imageFlavor)) {
                Object raw = transferable.getTransferData(DataFlavor.imageFlavor);
                if (raw instanceof Image image) {
                    byte[] pngBytes = encodePng(image);
                    if (pngBytes.length > 0) {
                        return Optional.of(new ClipboardSnapshot.ImageSnapshot(pngBytes));
                    }
                }
            }
        } catch (IllegalStateException ex) {
            // Clipboard temporarily locked by another desktop application; retry next tick
            log.debug("System clipboard locked temporarily: {}", ex.getMessage());
        } catch (UnsupportedFlavorException | IOException ex) {
            log.debug("Ignoring unreadable clipboard content: {}", ex.getMessage());
        }
        return Optional.empty();
    }

    @Override
    public boolean writeText(String text) {
        if (GraphicsEnvironment.isHeadless() || text == null) {
            return false;
        }
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            clipboard.setContents(new StringSelection(text), null);
            return true;
        } catch (IllegalStateException ex) {
            log.debug("Could not write to locked system clipboard: {}", ex.getMessage());
            return false;
        }
    }

    private byte[] encodePng(Image image) throws IOException {
        BufferedImage buffered = toBufferedImage(image);
        if (buffered == null) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(buffered, "png", out);
        return out.toByteArray();
    }

    private BufferedImage toBufferedImage(Image image) {
        if (image instanceof BufferedImage buffered) {
            return buffered;
        }
        int width = image.getWidth(null);
        int height = image.getHeight(null);
        if (width <= 0 || height <= 0) {
            return null;
        }
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }
}
