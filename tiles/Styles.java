import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;
import javax.imageio.ImageIO;

// Draws the app tiles in several alternative styles, plus a comparison sheet.
// Usage: java Styles.java <outdir>
public class Styles {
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
  static final String[] STYLES = {"timing", "scuderia", "glass", "bold", "neon"};
  static final String[] STYLE_TITLES = {
    "1  TIMING TOWER", "2  SCUDERIA", "3  GLASS", "4  BOLD COLOR", "5  NEON"};
  static final int W = 640, H = 360;
  static Font heavyItalic, heavy, din, avenirDemi;

  static Font font(String path, String ps) throws Exception {
    for (Font f : Font.createFonts(new File(path))) if (f.getPSName().equalsIgnoreCase(ps)) return f;
    throw new RuntimeException("font not found: " + ps);
  }

  public static void main(String[] a) throws Exception {
    File out = new File(a[0]);
    String anc = "/System/Library/Fonts/Avenir Next Condensed.ttc";
    heavyItalic = font(anc, "AvenirNextCondensed-HeavyItalic");
    heavy = font(anc, "AvenirNextCondensed-Heavy");
    avenirDemi = font("/System/Library/Fonts/Avenir Next.ttc", "AvenirNext-DemiBold");
    din = font("/System/Library/Fonts/Supplemental/DIN Condensed Bold.ttf", "DINCondensed-Bold");
    for (String s : STYLES) {
      File d = new File(out, s); d.mkdirs();
      for (int i = 0; i < APPS.length; i++) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = gfx(img);
        switch (s) {
          case "timing" -> timing(g, APPS[i], i + 1);
          case "scuderia" -> scuderia(g, APPS[i]);
          case "glass" -> glass(g, APPS[i]);
          case "bold" -> bold(g, APPS[i]);
          case "neon" -> neon(g, APPS[i]);
        }
        g.dispose();
        ImageIO.write(img, "png", new File(d, APPS[i].file + ".png"));
      }
    }
    sheet(out);
  }

  static Graphics2D gfx(BufferedImage img) {
    Graphics2D g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    return g;
  }

  // Fits text to a width by shrinking the font.
  static Font fit(Graphics2D g, Font f, float size, String text, double maxW) {
    Font x = f.deriveFont(size);
    while (g.getFontMetrics(x).stringWidth(text) > maxW) x = x.deriveFont(x.getSize2D() - 1f);
    return x;
  }
  static Font tracked(Font f, float size, float tracking) {
    return f.deriveFont(Map.of(TextAttribute.SIZE, size, TextAttribute.TRACKING, tracking));
  }
  static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
  static void centered(Graphics2D g, String t, int cy) {
    FontMetrics m = g.getFontMetrics();
    g.drawString(t, (W - m.stringWidth(t)) / 2, cy + (m.getAscent() - m.getDescent()) / 2);
  }

  // 1. F1 broadcast timing tower: position box, team-colour bar, driver-style name.
  static void timing(Graphics2D g, App app, int pos) {
    g.setPaint(new GradientPaint(0, 0, new Color(0x15151E), 0, H, new Color(0x0B0B12)));
    g.fillRect(0, 0, W, H);
    // faint grid
    g.setColor(new Color(255, 255, 255, 10));
    for (int y = 0; y < H; y += 30) g.fillRect(0, y, W, 1);
    // position box
    g.setColor(Color.WHITE);
    g.fill(new RoundRectangle2D.Float(36, 118, 104, 124, 14, 14));
    g.setColor(new Color(0x15151E));
    g.setFont(heavy.deriveFont(96f));
    FontMetrics m = g.getFontMetrics();
    String p = String.valueOf(pos);
    g.drawString(p, 36 + (104 - m.stringWidth(p)) / 2, 118 + 124 / 2 + (m.getAscent() - m.getDescent()) / 2);
    // team bar
    g.setColor(app.accent);
    g.fillRect(162, 118, 10, 124);
    // name + tag
    g.setColor(Color.WHITE);
    g.setFont(fit(g, heavy, 92f, app.name, W - 200 - 30));
    g.drawString(app.name, 192, 200);
    g.setColor(new Color(0xB8B8C8));
    g.setFont(tracked(din, 32f, 0.1f));
    g.drawString(app.tag, 194, 238);
    // red F1-style top rule
    g.setColor(new Color(0xE10600));
    g.fillRect(0, 0, W, 8);
  }

  // 2. Scuderia: every tile in Ferrari red and black with a gold pinstripe.
  static void scuderia(Graphics2D g, App app) {
    Color red = new Color(0xD40000), dark = new Color(0x7A0000), gold = new Color(0xFFD100);
    g.setPaint(new GradientPaint(0, 0, red, W, H, dark));
    g.fillRect(0, 0, W, H);
    // black lower sweep
    Path2D sweep = new Path2D.Float();
    sweep.moveTo(0, H * 0.72); sweep.curveTo(W * 0.35, H * 0.60, W * 0.65, H * 0.95, W, H * 0.66);
    sweep.lineTo(W, H); sweep.lineTo(0, H); sweep.closePath();
    g.setColor(new Color(0x0C0C0C));
    g.fill(sweep);
    g.setStroke(new BasicStroke(5f));
    g.setColor(gold);
    Path2D pinstripe = new Path2D.Float();
    pinstripe.moveTo(0, H * 0.72 - 10); pinstripe.curveTo(W * 0.35, H * 0.60 - 10, W * 0.65, H * 0.95 - 10, W, H * 0.66 - 10);
    g.draw(pinstripe);
    // italian flag tab
    int fx = W - 92, fy = 28;
    g.setColor(new Color(0x009246)); g.fillRect(fx, fy, 18, 10);
    g.setColor(Color.WHITE); g.fillRect(fx + 18, fy, 18, 10);
    g.setColor(new Color(0xCE2B37)); g.fillRect(fx + 36, fy, 18, 10);
    g.setColor(Color.WHITE);
    g.setFont(fit(g, heavyItalic, 104f, app.name, W - 80));
    FontMetrics m = g.getFontMetrics();
    g.setColor(new Color(0, 0, 0, 90));
    g.drawString(app.name, 44, 182);
    g.setColor(Color.WHITE);
    g.drawString(app.name, 40, 178);
    g.setColor(gold);
    g.setFont(tracked(din, 32f, 0.12f));
    g.drawString(app.tag, 44, H - 30);
  }

  // 3. Glass: Apple TV-like frosted card over a soft brand-colour glow, centred name.
  static void glass(Graphics2D g, App app) {
    g.setColor(new Color(0x0A0A0F));
    g.fillRect(0, 0, W, H);
    g.setPaint(new RadialGradientPaint(new Point2D.Float(W * 0.25f, H * 0.2f), W * 0.7f,
        new float[] {0f, 1f}, new Color[] {alpha(app.accent, 200), alpha(app.accent, 0)}));
    g.fillRect(0, 0, W, H);
    g.setPaint(new RadialGradientPaint(new Point2D.Float(W * 0.85f, H * 0.95f), W * 0.6f,
        new float[] {0f, 1f}, new Color[] {alpha(app.accent2, 170), alpha(app.accent2, 0)}));
    g.fillRect(0, 0, W, H);
    // frosted panel
    RoundRectangle2D card = new RoundRectangle2D.Float(28, 28, W - 56, H - 56, 36, 36);
    g.setColor(new Color(255, 255, 255, 26));
    g.fill(card);
    g.setStroke(new BasicStroke(2f));
    g.setColor(new Color(255, 255, 255, 60));
    g.draw(card);
    // highlight sheen
    g.setClip(card);
    g.setPaint(new GradientPaint(0, 28, new Color(255, 255, 255, 40), 0, H * 0.5f, new Color(255, 255, 255, 0)));
    g.fillRect(0, 0, W, H / 2);
    g.setClip(null);
    g.setColor(Color.WHITE);
    g.setFont(fit(g, avenirDemi, 78f, app.name.charAt(0) + app.name.substring(1).toLowerCase(), W - 120));
    String nice = titleCase(app.name);
    g.setFont(fit(g, avenirDemi, 78f, nice, W - 120));
    centered(g, nice, H / 2 - 14);
    g.setColor(new Color(255, 255, 255, 170));
    g.setFont(tracked(avenirDemi, 22f, 0.18f));
    centered(g, app.tag, H / 2 + 52);
  }

  // 4. Bold colour: full brand gradient, big centred name, like an official banner.
  static void bold(Graphics2D g, App app) {
    g.setPaint(new GradientPaint(0, 0, app.accent2, W, H, app.accent));
    g.fillRect(0, 0, W, H);
    // big faint initial
    g.setColor(new Color(255, 255, 255, 30));
    g.setFont(heavyItalic.deriveFont(520f));
    g.drawString(app.name.substring(0, 1), W - 330, H + 90);
    g.setColor(Color.WHITE);
    g.setFont(fit(g, heavy, 110f, app.name, W - 80));
    centered(g, app.name, H / 2 - 6);
    g.setFont(tracked(din, 28f, 0.15f));
    g.setColor(new Color(255, 255, 255, 215));
    centered(g, app.tag, H / 2 + 64);
  }

  // 5. Neon: black tile, outlined name glowing in the brand colour.
  static void neon(Graphics2D g, App app) {
    g.setColor(new Color(0x050507));
    g.fillRect(0, 0, W, H);
    // floor reflection gradient
    g.setPaint(new GradientPaint(0, H * 0.6f, alpha(app.accent, 0), 0, H, alpha(app.accent, 60)));
    g.fillRect(0, (int) (H * 0.6), W, H);
    Font f = fit(g, heavyItalic, 108f, app.name, W - 90);
    var gv = f.createGlyphVector(g.getFontRenderContext(), app.name);
    Rectangle2D b = gv.getVisualBounds();
    Shape text = gv.getOutline((float) ((W - b.getWidth()) / 2 - b.getX()), (float) (H / 2 + b.getHeight() / 2 - 18));
    for (int r = 26; r >= 4; r -= 2) {
      g.setStroke(new BasicStroke(r, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(alpha(app.accent, 10));
      g.draw(text);
    }
    g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.setColor(app.accent2.brighter());
    g.draw(text);
    g.setStroke(new BasicStroke(1.5f));
    g.setColor(new Color(255, 255, 255, 230));
    g.draw(text);
    g.setFont(tracked(din, 26f, 0.25f));
    g.setColor(alpha(app.accent2, 220));
    centered(g, app.tag, H - 52);
  }

  static String titleCase(String s) {
    StringBuilder b = new StringBuilder();
    for (String w : s.split(" ")) {
      if (b.length() > 0) b.append(' ');
      if (w.equals("STBEMU")) b.append("StbEmu");
      else if (w.equals("SMARTTUBE")) b.append("SmartTube");
      else if (w.equals("YOUTUBE")) b.append("YouTube");
      else b.append(w.charAt(0)).append(w.substring(1).toLowerCase());
    }
    return b.toString();
  }

  // Rows = styles, columns = first four apps.
  static void sheet(File out) throws Exception {
    int cols = 4, tw = 400, th = 225, gap = 18, label = 52;
    BufferedImage s = new BufferedImage(cols * tw + (cols + 1) * gap,
        STYLES.length * (th + label) + gap * (STYLES.length + 1), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = gfx(s);
    g.setColor(new Color(0x111114));
    g.fillRect(0, 0, s.getWidth(), s.getHeight());
    for (int r = 0; r < STYLES.length; r++) {
      int y = gap + r * (th + label + gap);
      g.setColor(Color.WHITE);
      g.setFont(tracked(din, 34f, 0.08f));
      g.drawString(STYLE_TITLES[r], gap, y + 38);
      for (int c = 0; c < cols; c++) {
        BufferedImage t = ImageIO.read(new File(out, STYLES[r] + "/" + APPS[c].file + ".png"));
        g.drawImage(t, gap + c * (tw + gap), y + label, tw, th, null);
      }
    }
    g.dispose();
    ImageIO.write(s, "png", new File(out, "styles.png"));
  }
}
