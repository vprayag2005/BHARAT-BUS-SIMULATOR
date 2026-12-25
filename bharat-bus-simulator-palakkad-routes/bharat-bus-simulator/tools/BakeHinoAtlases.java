import com.bharatbussim.game.scenery.SceneryCompressedTexHelper;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Runs the game's ETC2 encoder off-device and emits its single-layer texture payload. */
class BakeHinoAtlases {
    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Pass the directory with the two baked Hino PNG atlases.");
        }
        Path assets = Path.of(args[0]);
        bake(assets, "hino_rm2_albedo_ao", false);
        bake(assets, "hino_rm2_detail_nrm_rma", true);
    }

    private static void bake(Path assets, String name, boolean withAlpha) throws IOException {
        BufferedImage image = ImageIO.read(assets.resolve(name + ".png").toFile());
        int width = image.getWidth();
        int height = image.getHeight();
        int levels = Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height));
        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        ByteBuffer header = ByteBuffer.allocate(20 + 12 * levels).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(width).putInt(height).putInt(1).putInt(withAlpha ? 1 : 0).putInt(levels);
        var encoder = SceneryCompressedTexHelper.INSTANCE;
        for (int i = 0; i < levels; i++) {
            int w = Math.max(1, width >> i);
            int h = Math.max(1, height >> i);
            header.putInt(w).putInt(h).putInt(encoder.compressedSizeBytes(w, h, withAlpha));
        }
        Path out = assets.resolve(name + ".etc2");
        try (var file = new BufferedOutputStream(Files.newOutputStream(out))) {
            file.write(header.array());
            for (int i = 0; i < levels; i++) {
                byte[] compressed = new byte[encoder.compressedSizeBytes(width, height, withAlpha)];
                encoder.encodeArgbToEtc2Bytes(pixels, width, height, withAlpha, compressed);
                file.write(compressed);
                if (i + 1 == levels) break;
                pixels = downsample(pixels, width, height);
                width = Math.max(1, width / 2);
                height = Math.max(1, height / 2);
            }
        }
        System.out.println(out);
    }

    private static int[] downsample(int[] source, int width, int height) {
        int nextWidth = Math.max(1, width / 2);
        int nextHeight = Math.max(1, height / 2);
        int[] target = new int[nextWidth * nextHeight];
        for (int y = 0; y < nextHeight; y++) {
            int top = 2 * y * width;
            int bottom = Math.min(2 * y + 1, height - 1) * width;
            for (int x = 0; x < nextWidth; x++) {
                int left = 2 * x;
                int right = Math.min(left + 1, width - 1);
                int a = source[top + left];
                int b = source[top + right];
                int c = source[bottom + left];
                int d = source[bottom + right];
                int pixel = 0;
                for (int shift = 0; shift < 32; shift += 8) {
                    int average = ((a >>> shift & 255) + (b >>> shift & 255)
                            + (c >>> shift & 255) + (d >>> shift & 255) + 2) / 4;
                    pixel |= average << shift;
                }
                target[y * nextWidth + x] = pixel;
            }
        }
        return target;
    }
}
