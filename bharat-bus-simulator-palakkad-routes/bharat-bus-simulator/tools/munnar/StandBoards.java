import java.awt.*;
import java.awt.font.TextLayout;
import java.io.File;
import javax.imageio.ImageIO;

/** Shape Malayalam using the bundled/system font. Populate unused ground atlas rows for Ghat & Palakkad stands. */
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
        String[] mlNames = {
            "അങ്കമാലി ബസ് സ്റ്റാൻഡ്",
            "മൂന്നാർ ബസ് സ്റ്റാൻഡ്",
            "ഒറ്റപ്പാലം ബസ് സ്റ്റാൻഡ്",
            "തിരുവില്വാമല ബസ് സ്റ്റാൻഡ്",
            "പാലക്കാട് ബസ് സ്റ്റാൻഡ്"
        };
        String[] enNames = {
            "ANGAMALY BUS STAND",
            "MUNNAR BUS STAND",
            "OTTAPALAM BUS STAND",
            "THIRUVILWAMALA BUS STAND",
            "PALAKKAD BUS STAND"
        };
        int[] ys = {768, 880, 512, 596, 680};
        int[] bgColors = {0x512a24, 0x123c32, 0x5c2c1d, 0x4b381f, 0x18384c};
        String[][] bayDests = {
            {"MUNNAR","MUNNAR","MUNNAR","MUNNAR","MUNNAR","MUNNAR","MUNNAR","MUNNAR","MUNNAR","MUNNAR"},
            {"ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY","ANGAMALY"},
            {"PALAKKAD","PALAKKAD","PALAKKAD","PALAKKAD","SHORANUR","SHORANUR","SHORANUR","THIRUVILWAMALA","CHELAKKARA","THRISSUR"},
            {"PALAKKAD","PALAKKAD","PALAKKAD","OTTAPALAM","OTTAPALAM","KUTHAMPULLY","CHELAKKARA","CHELAKKARA","WADAKKANCHERY","KOTTAYI"},
            {"OTTAPALAM","OTTAPALAM","SHORANUR","SHORANUR","THIRUVILWAMALA","THIRUVILWAMALA","KOTTAYI","KUTHANUR","CHELAKKARA","WADAKKANCHERY"}
        };

        String required = String.join(" ", mlNames);
        if (ml.canDisplayUpTo(required) >= 0) {
            File sysFont = new File("/usr/share/fonts/truetype/noto/NotoSansMalayalam-Bold.ttf");
            if (sysFont.exists()) {
                Font cand = Font.createFont(Font.TRUETYPE_FONT, sysFont);
                if (cand.canDisplayUpTo(required) < 0) ml = cand;
            }
        }
        if (ml.canDisplayUpTo(required) >= 0) {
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

        for (int i = 0; i < mlNames.length; i++) {
            int y = ys[i];
            g.setColor(new Color(bgColors[i]));
            g.fillRect(0, y, 1024, 84);
            g.setColor(Color.WHITE);
            line(g, ml.deriveFont(26f), mlNames[i], 0, y + 34, 448);
            line(g, en.deriveFont(26f), enNames[i], 0, y + 72, 448);
            g.setColor(new Color(0xffd693));
            for (int n = 0; n < 10; n++)
                line(g, en.deriveFont(16f), (n + 1) + "  " + bayDests[i][n],
                     448 + (n % 5) * 115, y + 27 + (n / 5) * 40, 115);
        }
        g.dispose();
        ImageIO.write(image, "png", new File(root, "term_ground_with_ghat_boards.png"));
    }
}
