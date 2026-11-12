import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Draws the installer's screens in Kiku's black and white, Apple-style: the app's icon in the middle, its name large
 * beneath, one quiet line under that. The words are drawn into the pictures, so they look the same on every PC
 * whatever its fonts; only Windows' own buttons sit on top. Run from this folder: java MakeArt.java
 */
public class MakeArt {
    static final int W = 740, H = 500; // the dialogs are 370 x 250 dialog units, at two pixels each
    static final Color BG = new Color(13, 13, 15);
    // The mark's bars on the 1024 grid of docs/logo.svg: centre lines, 52 wide.
    static final int[][] BARS = {{512, 202, 512, 822}, {392, 307, 392, 468}, {392, 556, 392, 717}, {632, 307, 632, 468},
        {632, 556, 632, 717}, {316, 512, 468, 512}, {556, 512, 708, 512}, {272, 387, 272, 637}, {752, 387, 752, 637}};

    public static void main(String[] args) throws Exception {
        screen("welcome", "A music player for the music you own.");
        screen("folder", "Choose where Kiku goes.");
        screen("installing", "Installing…");
        screen("removing", "Removing…");
        screen("ready", "Ready when you are.");
        screen("removed", "Kiku has been removed. Your music and playlists stay.");
        screen("already", "Kiku is already on this PC.");
    }

    static Font font(String file, float size, int fallbackStyle) {
        try {
            return Font.createFont(Font.TRUETYPE_FONT, new File("C:/Windows/Fonts/" + file)).deriveFont(size);
        } catch (Exception e) {
            return new Font(Font.SANS_SERIF, fallbackStyle, Math.round(size));
        }
    }

    static void screen(String name, String line) throws Exception {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        // Black, with soft light falling from above the icon.
        g.setColor(BG);
        g.fillRect(0, 0, W, H);
        g.setPaint(new RadialGradientPaint(W / 2f, 40, 420, new float[] {0f, 1f}, new Color[] {new Color(255, 255, 255, 30), new Color(255, 255, 255, 0)}));
        g.fillRect(0, 0, W, H);

        // The icon: a dark tile with a fine rim and a shadow beneath, the mark in white.
        int side = 120, x = (W - side) / 2, y = 54;
        for (int i = 14; i > 0; i--) { // a shadow, softened in steps
            g.setColor(new Color(0, 0, 0, 10));
            g.fill(new RoundRectangle2D.Float(x - i, y + 10 - i + 6, side + 2 * i, side + 2 * i, 30 + i, 30 + i));
        }
        RoundRectangle2D tile = new RoundRectangle2D.Float(x, y, side, side, 30, 30);
        g.setPaint(new GradientPaint(0, y, new Color(36, 36, 41), 0, y + side, new Color(18, 18, 21)));
        g.fill(tile);
        g.setColor(new Color(255, 255, 255, 40));
        g.draw(tile);
        g.setColor(Color.WHITE);
        float scale = side * 1.3f / 1024f, ox = x + side / 2f - 512 * scale, oy = y + side / 2f - 512 * scale; // the mark fills about two thirds of the tile
        for (int[] bar : BARS) {
            float half = 26 * scale;
            Rectangle2D.Float r = bar[0] == bar[2]
                ? new Rectangle2D.Float(ox + bar[0] * scale - half, oy + bar[1] * scale, 2 * half, (bar[3] - bar[1]) * scale)
                : new Rectangle2D.Float(ox + bar[0] * scale, oy + bar[1] * scale - half, (bar[2] - bar[0]) * scale, 2 * half);
            g.fill(r);
        }

        centred(g, "Kiku", font("segoeuib.ttf", 58f, Font.BOLD), Color.WHITE, 262);
        centred(g, line, font("segoeui.ttf", 22f, Font.PLAIN), new Color(167, 167, 173), 302);
        g.dispose();
        ImageIO.write(image, "bmp", new File(name + ".bmp"));
        System.out.println(name + ".bmp");
    }

    static void centred(Graphics2D g, String text, Font font, Color color, int baseline) {
        g.setFont(font);
        g.setColor(color);
        FontMetrics metrics = g.getFontMetrics();
        g.drawString(text, (W - metrics.stringWidth(text)) / 2f, baseline);
    }
}
