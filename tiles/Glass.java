import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;
import javax.imageio.ImageIO;

// Glass tiles with the app's own icon on a plate at the left.
// Usage: java Glass.java <icondir> <outdir>
public class Glass {
  record App(String file, String name, String tag, Color accent, Color accent2) {}

  static final App[] APPS = {
    new App("stbemu", "StbEmu", "LIVE TV", new Color(0x1E88E5), new Color(0x64B5F6)),
    new App("youtube", "YouTube", "VIDEOS", new Color(0xFF1E1E), new Color(0xFF6B6B)),
    new App("smarttube", "SmartTube", "NO ADS · NO SHORTS", new Color(0xFF3D00), new Color(0xFFB300)),
    new App("primevideo", "Prime Video", "MOVIES & SERIES", new Color(0x00A8E1), new Color(0x7FDBFF)),
    new App("netflix", "Netflix", "MOVIES & SERIES", new Color(0xE50914), new Color(0xB20710)),
    new App("spotify", "Spotify", "MUSIC \u00B7 PODCASTS", new Color(0x1DB954), new Color(0x1ED760)),
    new App("pitpocket", "Matcha Cloud", "AIRPLAY SPEAKER", new Color(0x93AC5F), new Color(0xD4E49B)),
    new App("disneyplus", "Disney+", "MOVIES & SERIES", new Color(0x1AC7D3), new Color(0x2A5BD7)),
    new App("luna", "Luna", "CLOUD GAMING", new Color(0x8A3FFC), new Color(0xC08BFF)),
    new App("amazonmusic", "Music", "AMAZON MUSIC", new Color(0x25D1DA), new Color(0x4F46E5)),
    new App("troubleshooting", "Help", "TROUBLESHOOTING", new Color(0xFF9900), new Color(0xFFC766)),
    new App("musicandmore", "Audio", "MUSIC & MORE", new Color(0x2BB5E0), new Color(0x1565C0)),
  };
  static final int W = 640, H = 360;

  static Font font(String path, String ps) throws Exception {
    for (Font f : Font.createFonts(new File(path))) if (f.getPSName().equalsIgnoreCase(ps)) return f;
    throw new RuntimeException("font not found: " + ps);
  }
  static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }

  public static void main(String[] a) throws Exception {
    File icons = new File(a[0]), out = new File(a[1]);
    out.mkdirs();
    Font demi = font("/System/Library/Fonts/Avenir Next.ttc", "AvenirNext-DemiBold");
    Font bold = font("/System/Library/Fonts/Avenir Next.ttc", "AvenirNext-Bold");
    for (App app : APPS) {
      BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

      // Background glows
      g.setColor(new Color(0x0A0A0F));
      g.fillRect(0, 0, W, H);
      g.setPaint(new RadialGradientPaint(new Point2D.Float(W * 0.18f, H * 0.25f), W * 0.7f,
          new float[] {0f, 1f}, new Color[] {alpha(app.accent, 200), alpha(app.accent, 0)}));
      g.fillRect(0, 0, W, H);
      g.setPaint(new RadialGradientPaint(new Point2D.Float(W * 0.9f, H * 0.95f), W * 0.6f,
          new float[] {0f, 1f}, new Color[] {alpha(app.accent2, 170), alpha(app.accent2, 0)}));
      g.fillRect(0, 0, W, H);

      // Frosted card
      RoundRectangle2D card = new RoundRectangle2D.Float(28, 28, W - 56, H - 56, 36, 36);
      g.setColor(new Color(255, 255, 255, 26));
      g.fill(card);
      g.setStroke(new BasicStroke(2f));
      g.setColor(new Color(255, 255, 255, 60));
      g.draw(card);
      g.setClip(card);
      g.setPaint(new GradientPaint(0, 28, new Color(255, 255, 255, 40), 0, H * 0.5f, new Color(255, 255, 255, 0)));
      g.fillRect(0, 0, W, H / 2);
      g.setClip(null);

      // Icon plate on the left
      int ps = 164, px = 62, py = (H - ps) / 2;
      RoundRectangle2D plate = new RoundRectangle2D.Float(px, py, ps, ps, 40, 40);
      // soft shadow
      for (int i = 8; i > 0; i--) {
        g.setColor(new Color(0, 0, 0, 10));
        g.fill(new RoundRectangle2D.Float(px - i + 2, py - i + 8, ps + 2 * i - 4, ps + 2 * i - 4, 40 + i, 40 + i));
      }
      File f = new File(icons, app.file + ".png");
      BufferedImage icon = f.exists() ? ImageIO.read(f) : null;
      File lunaBanner = new File(icons, "luna_banner.png");
      if (app.file.equals("luna") && lunaBanner.exists()) icon = ImageIO.read(lunaBanner);
      Shape oldClip = g.getClip();
      g.setClip(plate);
      if (icon == null) {
        // Help: draw our own question mark plate
        g.setPaint(new GradientPaint(px, py, app.accent2, px + ps, py + ps, app.accent));
        g.fill(plate);
        g.setColor(Color.WHITE);
        g.setFont(bold.deriveFont(120f));
        FontMetrics m = g.getFontMetrics();
        g.drawString("?", px + (ps - m.stringWidth("?")) / 2, py + ps / 2 + (m.getAscent() - m.getDescent()) / 2);
      } else {
        boolean wide = icon.getWidth() > icon.getHeight() * 1.2;
        if (wide) {
          // Banner-shaped icon: fill the plate with its edge colour, fit it across.
          g.setColor(new Color(icon.getRGB(2, icon.getHeight() / 2)));
          g.fill(plate);
          double s = (double) ps / icon.getWidth() * 1.15;
          int iw = (int) (icon.getWidth() * s), ih = (int) (icon.getHeight() * s);
          g.drawImage(icon, px + (ps - iw) / 2, py + (ps - ih) / 2, iw, ih, null);
        } else {
          g.setColor(Color.WHITE);
          g.fill(plate);
          g.drawImage(icon, px, py, ps, ps, null);
        }
      }
      g.setClip(oldClip);
      g.setStroke(new BasicStroke(2f));
      g.setColor(new Color(255, 255, 255, 70));
      g.draw(plate);

      // Text to the right of the plate
      int tx = px + ps + 34, maxW = W - tx - 54;
      Font nf = demi.deriveFont(68f);
      while (g.getFontMetrics(nf).stringWidth(app.name) > maxW) nf = nf.deriveFont(nf.getSize2D() - 1f);
      g.setFont(nf);
      g.setColor(Color.WHITE);
      g.drawString(app.name, tx, H / 2 + 6);
      Font tf = demi.deriveFont(Map.of(TextAttribute.SIZE, 20f, TextAttribute.TRACKING, 0.16f));
      while (g.getFontMetrics(tf).stringWidth(app.tag) > maxW) tf = tf.deriveFont(tf.getSize2D() - 1f);
      g.setFont(tf);
      g.setColor(new Color(255, 255, 255, 175));
      g.drawString(app.tag, tx + 2, H / 2 + 46);
      g.dispose();
      ImageIO.write(img, "png", new File(out, app.file + ".png"));
    }

    // Preview sheet, 2 columns
    int cols = 2, gap = 24;
    int rows = (APPS.length + cols - 1) / cols;
    BufferedImage sheet = new BufferedImage(cols * W + (cols + 1) * gap, rows * H + (rows + 1) * gap, BufferedImage.TYPE_INT_RGB);
    Graphics2D s = sheet.createGraphics();
    s.setColor(new Color(0x111114));
    s.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
    for (int i = 0; i < APPS.length; i++)
      s.drawImage(ImageIO.read(new File(out, APPS[i].file + ".png")), gap + (i % cols) * (W + gap), gap + (i / cols) * (H + gap), null);
    s.dispose();
    ImageIO.write(sheet, "png", new File(out.getParentFile(), "glass-preview.png"));
  }
}
