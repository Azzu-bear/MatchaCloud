import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

// Draws a matching set of 640x360 TV banners in a racing-livery style.
public class Tiles {
  record App(String file, String name, String tag, Color accent, Color accent2) {}

  static final App[] APPS = {
    new App("stbemu", "STBEMU", "LIVE TV", new Color(0x1E88E5), new Color(0x64B5F6)),
    new App("youtube", "YOUTUBE", "VIDEOS", new Color(0xFF1E1E), new Color(0xFF6B6B)),
    new App("smarttube", "SMARTTUBE", "NO ADS · NO SHORTS", new Color(0xFF3D00), new Color(0xFFB300)),
    new App("primevideo", "PRIME VIDEO", "MOVIES & SERIES", new Color(0x00A8E1), new Color(0x7FDBFF)),
    new App("netflix", "NETFLIX", "MOVIES & SERIES", new Color(0xE50914), new Color(0xB20710)),
    new App("disneyplus", "DISNEY+", "MOVIES & SERIES", new Color(0x1AC7D3), new Color(0x2A5BD7)),
    new App("luna", "LUNA", "CLOUD GAMING", new Color(0x8A3FFC), new Color(0xC08BFF)),
    new App("amazonmusic", "MUSIC", "AMAZON MUSIC", new Color(0x25D1DA), new Color(0x4F46E5)),
    new App("troubleshooting", "HELP", "TROUBLESHOOTING", new Color(0xFF9900), new Color(0xFFC766)),
    new App("musicandmore", "AUDIO", "MUSIC & MORE", new Color(0x2BB5E0), new Color(0x1565C0)),
  };

  static Font font(String path, String psName, float size) throws Exception {
    for (Font f : Font.createFonts(new File(path)))
      if (f.getFontName().replace(" ", "").equalsIgnoreCase(psName.replace("-", "").replace(" ", ""))
          || f.getPSName().equalsIgnoreCase(psName)) return f.deriveFont(size);
    throw new RuntimeException("font not found: " + psName);
  }

  public static void main(String[] a) throws Exception {
    File out = new File(a[0]);
    out.mkdirs();
    String avenir = "/System/Library/Fonts/Avenir Next Condensed.ttc";
    Font nameFont = font(avenir, "AvenirNextCondensed-HeavyItalic", 100f);
    Font tagFont = font("/System/Library/Fonts/Supplemental/DIN Condensed Bold.ttf", "DINCondensed-Bold", 34f);
    int W = 640, H = 360;
    for (App app : APPS) {
      BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

      // Carbon base
      g.setPaint(new GradientPaint(0, 0, new Color(0x1C1C22), 0, H, new Color(0x08080A)));
      g.fillRect(0, 0, W, H);
      g.setColor(new Color(255, 255, 255, 7));
      g.setStroke(new BasicStroke(2f));
      for (int x = -H; x < W; x += 9) g.drawLine(x, H, x + H, 0);

      // Brand glow, top right
      g.setPaint(new RadialGradientPaint(new Point2D.Float(W * 0.82f, H * 0.1f), W * 0.62f,
          new float[] {0f, 1f},
          new Color[] {withAlpha(app.accent2, 120), withAlpha(app.accent2, 0)}));
      g.fillRect(0, 0, W, H);

      // Livery stripes, slanted like the text
      Path2D band = new Path2D.Float();
      band.moveTo(0, H); band.lineTo(W * 0.52, H); band.lineTo(W * 0.66, H * 0.70); band.lineTo(0, H * 0.70);
      band.closePath();
      g.setPaint(new GradientPaint(0, 0, app.accent, (float) (W * 0.5), 0, app.accent2));
      g.fill(band);
      Path2D pin = new Path2D.Float();
      pin.moveTo(W * 0.56, H); pin.lineTo(W * 0.60, H); pin.lineTo(W * 0.74, H * 0.70); pin.lineTo(W * 0.70, H * 0.70);
      pin.closePath();
      g.setColor(withAlpha(Color.WHITE, 200));
      g.fill(pin);
      Path2D pin2 = new Path2D.Float();
      pin2.moveTo(W * 0.62, H); pin2.lineTo(W * 0.64, H); pin2.lineTo(W * 0.78, H * 0.70); pin2.lineTo(W * 0.76, H * 0.70);
      pin2.closePath();
      g.setColor(app.accent);
      g.fill(pin2);

      // Tag inside the band
      Font tf = tagFont.deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING, 0.08f));
      g.setFont(tf);
      while (g.getFontMetrics().stringWidth(app.tag) > W * 0.55 - 40) { tf = tf.deriveFont(tf.getSize2D() - 1f); g.setFont(tf); }
      FontMetrics tm = g.getFontMetrics();
      g.setColor(textOn(app.accent));
      g.drawString(app.tag, 34, (int) (H * 0.70 + (H * 0.30 + tm.getAscent()) / 2) - 4);

      // Name, scaled to fit
      Font nf = nameFont;
      g.setFont(nf);
      int maxW = W - 68;
      while (g.getFontMetrics().stringWidth(app.name) > maxW) { nf = nf.deriveFont(nf.getSize2D() - 2f); g.setFont(nf); }
      FontMetrics nm = g.getFontMetrics();
      int ny = (int) (H * 0.62);
      g.setColor(new Color(0, 0, 0, 140));
      g.drawString(app.name, 36, ny + 4);
      g.setColor(Color.WHITE);
      g.drawString(app.name, 32, ny);
      // accent underline
      g.setColor(app.accent);
      g.fill(new Rectangle2D.Float(34, ny + 12, Math.min(nm.stringWidth(app.name), 140), 6));

      g.dispose();
      ImageIO.write(img, "png", new File(out, app.file + ".png"));
    }

    // Preview sheet: 2 columns
    int cols = 2, pw = 640, ph = 360, gap = 24;
    int rows = (APPS.length + cols - 1) / cols;
    BufferedImage sheet = new BufferedImage(cols * pw + (cols + 1) * gap, rows * ph + (rows + 1) * gap, BufferedImage.TYPE_INT_RGB);
    Graphics2D s = sheet.createGraphics();
    s.setColor(new Color(0x2A0A0A)); s.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
    for (int i = 0; i < APPS.length; i++) {
      BufferedImage t = ImageIO.read(new File(out, APPS[i].file + ".png"));
      s.drawImage(t, gap + (i % cols) * (pw + gap), gap + (i / cols) * (ph + gap), null);
    }
    s.dispose();
    ImageIO.write(sheet, "png", new File(out.getParentFile(), "preview.png"));
  }

  static Color withAlpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
  static Color textOn(Color c) {
    double l = 0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue();
    return l > 150 ? new Color(0x111111) : Color.WHITE;
  }
  static String spaced(String s) { return String.join(" ", s.split("")); }
}
