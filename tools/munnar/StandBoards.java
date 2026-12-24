import java.awt.*;
import java.awt.font.TextLayout;
import java.io.File;
import javax.imageio.ImageIO;

/** Shape Malayalam using the bundled game font. Reserve the final two ground atlas rows. */
class StandBoards {
    static void line(Graphics2D g, Font font, String text, int x, int y, int width) {
        TextLayout layout = new TextLayout(text, font, g.getFontRenderContext());
        if (layout.getAdvance() > width - 6)
            layout = new TextLayout(text, font.deriveFont(font.getSize2D() * (width-6) / layout.getAdvance()),
                                    g.getFontRenderContext());
        layout.draw(g, x + (width - layout.getAdvance()) / 2, y);
    }
    public static void main(String[] args) throws Exception {
        File root = new File("app/src/main/assets/terminal_pbr");
        var image = ImageIO.read(new File(root, "term_ground_atlas.png"));
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font ml = Font.createFont(Font.TRUETYPE_FONT, new File("app/src/main/res/font/noto_sans_malayalam.ttf"));
        String[] names = {"അങ്കമാലി ബസ് സ്റ്റാൻഡ്", "മൂന്നാർ ബസ് സ്റ്റാൻഡ്"};
        String required = String.join(" ", names);
        if (ml.canDisplayUpTo(required) >= 0) {
            // The bundled Latin subset cannot shape Malayalam. Use a complete local font.
            for (String family : new String[]{"Noto Sans Malayalam", "Nirmala UI", "Kartika"}) {
                Font candidate = new Font(family, Font.BOLD, 28);
                if (candidate.canDisplayUpTo(required) < 0) {
                    ml = candidate;
                    break;
                }
            }
        }
        if (ml.canDisplayUpTo(required) >= 0)
            throw new IllegalStateException("Install Noto Sans Malayalam to bake the destination boards");
        Font en = Font.createFont(Font.TRUETYPE_FONT, new File("app/src/main/res/font/oswald.ttf"));
        for (int i=0; i<2; i++) {
            int y = 768 + i*112;
            g.setColor(new Color(i==0 ? 0x512a24 : 0x123c32));
            g.fillRect(0,y,1024,84);
            g.setColor(Color.WHITE);
            line(g, ml.deriveFont(28f), names[i],0,y+34,448);
            line(g, en.deriveFont(28f), i==0 ? "ANGAMALY BUS STAND" : "MUNNAR BUS STAND",0,y+72,448);
            g.setColor(new Color(0xffd693));
            for (int n=0;n<10;n++)
                line(g,en.deriveFont(17f),(n+1)+"  "+(i==0?"MUNNAR":"ANGAMALY"),
                     448+(n%5)*115,y+27+(n/5)*40,115);
        }
        g.dispose();
        ImageIO.write(image,"png",new File(root,"term_ground_with_ghat_boards.png"));
    }
}
