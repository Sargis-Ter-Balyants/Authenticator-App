import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** Renders the same shield and keyhole silhouette as the adaptive launcher vector. */
class StoreArt {
    static final Color NAVY = new Color(0x12283D), MINT = new Color(0x8CF4D7);
    static Graphics2D canvas(BufferedImage image) {
        var g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }
    static void mark(Graphics2D target, double centerX, double centerY, double scale) {
        Graphics2D g = (Graphics2D) target.create();
        g.translate(centerX, centerY); g.scale(scale,scale); g.translate(-54,-54);
        var shield = new Path2D.Double();
        shield.moveTo(54,26); shield.lineTo(76,34); shield.lineTo(76,50);
        shield.quadTo(76,69,54,82); shield.quadTo(32,69,32,50); shield.lineTo(32,34); shield.closePath();
        var shape = new Area(shield);
        var hole = new Area(new Ellipse2D.Double(44,38,20,20));
        var stem = new Polygon(new int[]{51,57,60,48},new int[]{54,54,66,66},4);
        hole.add(new Area(stem)); shape.subtract(hole); g.setColor(MINT); g.fill(shape); g.dispose();
    }
    public static void main(String[] args) throws Exception {
        Path out = Path.of("store-listing");
        var icon = new BufferedImage(512,512,BufferedImage.TYPE_INT_RGB); var g=canvas(icon);
        g.setColor(NAVY); g.fillRect(0,0,512,512); mark(g,256,254,5.8); g.dispose();
        ImageIO.write(icon,"png",out.resolve("icon-512.png").toFile());
        var cover = new BufferedImage(1024,500,BufferedImage.TYPE_INT_RGB); g=canvas(cover);
        g.setPaint(new GradientPaint(0,0,new Color(0x101D31),1024,500,new Color(0x173C48))); g.fillRect(0,0,1024,500);
        g.setStroke(new BasicStroke(1.5f));
        for(int r: new int[]{128,180,235,302}) {
            g.setColor(new Color(78,153,154,57)); g.drawOval(770-r,251-r,2*r,2*r);
        }
        mark(g,770,251,4.1);
        g.setColor(Color.WHITE); g.setFont(new Font("SansSerif",Font.BOLD,74)); g.drawString("AuthVault",76,247);
        g.setColor(MINT); g.setFont(new Font("SansSerif",Font.PLAIN,30)); g.drawString("Offline authentication codes",80,307); g.dispose();
        ImageIO.write(cover,"png",out.resolve("feature-1024x500.png").toFile());
    }
}
