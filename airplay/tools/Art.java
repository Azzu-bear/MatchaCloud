import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

// Draws the Matcha Cloud app icon (a small matcha-green handheld with clouds and a ridged dial) and its TV banner.
// Usage: java Art.java <resdir> <iconsdir>
public class Art {
  public static void main(String[] a) throws Exception {
    File res = new File(a[0]);
    res.mkdirs();
    BufferedImage icon = device(512);
    ImageIO.write(icon, "png", new File(res, "icon.png"));
    ImageIO.write(icon, "png", new File(a[1], "pitpocket.png"));
    // banner: 640x360, device on the left, name on the right
    BufferedImage b = new BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = gfx(b);
    g.setPaint(new GradientPaint(0, 0, new Color(0x16345A), 640, 360, new Color(0x060D1A)));
    g.fillRect(0, 0, 640, 360);
    g.drawImage(device(300), 20, 30, null);
    g.setColor(Color.WHITE);
    // shrink the name until it fits beside the device
    int size = 64;
    do g.setFont(new Font("Avenir Next", Font.BOLD, size--)); while (g.getFontMetrics().stringWidth("Matcha Cloud") > 316);
    g.drawString("Matcha Cloud", 300, 190);
    g.setColor(new Color(0xC5DA8E));
    g.setFont(new Font("Avenir Next", Font.BOLD, 22));
    g.drawString("AIRPLAY SPEAKER", 304, 230);
    g.dispose();
    ImageIO.write(b, "png", new File(res, "banner.png"));
  }

  static Graphics2D gfx(BufferedImage i) {
    Graphics2D g = i.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    return g;
  }

  /** A square image with the handheld centred in it. */
  static BufferedImage device(int s) {
    BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = gfx(img);
    float u = s / 512f;
    float bw = 280 * u, bh = 450 * u, bx = (s - bw) / 2, by = (s - bh) / 2;
    g.setColor(new Color(0x93AC5F));
    g.fill(new RoundRectangle2D.Float(bx, by, bw, bh, 44 * u, 44 * u));
    // small white clouds on the body
    g.setColor(new Color(255, 255, 255, 240));
    for (float[] k : new float[][] {{bx + 40 * u, by + 245 * u, 0.9f}, {bx + bw - 36 * u, by + 300 * u, 0.8f},
        {bx + 42 * u, by + 420 * u, 0.7f}, {bx + bw - 44 * u, by + 425 * u, 0.85f}}) {
      float x = k[0], y = k[1], sc = k[2] * u;
      g.fill(new RoundRectangle2D.Float(x - 30 * sc, y - 5 * sc, 60 * sc, 16 * sc, 16 * sc, 16 * sc));
      g.fill(new Ellipse2D.Float(x - 24 * sc, y - 16 * sc, 20 * sc, 20 * sc));
      g.fill(new Ellipse2D.Float(x - 9 * sc, y - 25 * sc, 28 * sc, 28 * sc));
      g.fill(new Ellipse2D.Float(x + 9 * sc, y - 13 * sc, 18 * sc, 18 * sc));
    }
    g.setColor(new Color(0x141A0C));
    g.fill(new RoundRectangle2D.Float(bx + 22 * u, by + 26 * u, bw - 44 * u, 190 * u, 18 * u, 18 * u));
    g.setPaint(new GradientPaint(0, by + 34 * u, new Color(0x2B2F3A), 0, by + 206 * u, new Color(0x0B0C10)));
    g.fill(new RoundRectangle2D.Float(bx + 30 * u, by + 34 * u, bw - 60 * u, 174 * u, 12 * u, 12 * u));
    // tiny art + lines on the screen
    g.setPaint(new GradientPaint(bx + 46 * u, 0, new Color(0xD4E49B), bx + 120 * u, 0, new Color(0x8FB04F)));
    g.fill(new RoundRectangle2D.Float(bx + 46 * u, by + 60 * u, 74 * u, 74 * u, 8 * u, 8 * u));
    g.setColor(new Color(0xE8E8EE));
    g.fill(new RoundRectangle2D.Float(bx + 134 * u, by + 72 * u, 90 * u, 12 * u, 6 * u, 6 * u));
    g.setColor(new Color(0x8C91A0));
    g.fill(new RoundRectangle2D.Float(bx + 134 * u, by + 98 * u, 64 * u, 10 * u, 5 * u, 5 * u));
    g.setColor(new Color(0x2E323D));
    g.fill(new RoundRectangle2D.Float(bx + 46 * u, by + 160 * u, bw - 92 * u, 10 * u, 5 * u, 5 * u));
    g.setColor(new Color(0x8FB04F));
    g.fill(new RoundRectangle2D.Float(bx + 46 * u, by + 160 * u, (bw - 92 * u) * 0.55f, 10 * u, 5 * u, 5 * u));
    // dial
    float cx = s / 2f, cy = by + 330 * u, ro = 92 * u, ri = 36 * u;
    g.setPaint(new RadialGradientPaint(cx - 20 * u, cy - 30 * u, ro * 1.4f, new float[] {0, 1},
        new Color[] {new Color(0x4A4D55), new Color(0x1C1D21)}));
    g.fill(new Ellipse2D.Float(cx - ro, cy - ro, ro * 2, ro * 2));
    g.setStroke(new BasicStroke(2f * u));
    for (int i = 0; i < 48; i++) {
      double t = Math.toRadians(i * 7.5);
      g.setColor(i % 2 == 0 ? new Color(255, 255, 255, 90) : new Color(0, 0, 0, 60));
      g.draw(new Line2D.Double(cx + Math.cos(t) * (ro - 3 * u), cy + Math.sin(t) * (ro - 3 * u),
          cx + Math.cos(t) * (ro - 12 * u), cy + Math.sin(t) * (ro - 12 * u)));
    }
    g.setColor(new Color(0x2A2C32));
    g.fill(new Ellipse2D.Float(cx - ro + 14 * u, cy - ro + 14 * u, (ro - 14 * u) * 2, (ro - 14 * u) * 2));
    g.setPaint(new GradientPaint(cx - ri, cy - ri, new Color(0xD2E3A0), cx + ri, cy + ri, new Color(0x4E6330)));
    g.fill(new Ellipse2D.Float(cx - ri, cy - ri, ri * 2, ri * 2));
    g.setColor(new Color(0xF3EBD3));
    g.fill(new RoundRectangle2D.Float(bx + 22 * u, by + 12 * u, 50 * u, 5 * u, 3 * u, 3 * u));
    g.dispose();
    return img;
  }
}
