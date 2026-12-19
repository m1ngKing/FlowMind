package dev.flowmind;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import static dev.flowmind.Domain.bad;

final class Avatar {
    private static final String PREFIX = "data:image/jpeg;base64,";

    static String normalize(String value) {
        if (value.isEmpty()) return "";
        if (value.length() > 96000 || !value.startsWith(PREFIX)) throw bad("请重新选择头像");
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(
                Base64.getDecoder().decode(value.substring(PREFIX.length()))))) {
            reader.setInput(input, true, true);
            if (reader.getWidth(0) != 192 || reader.getHeight(0) != 192)
                throw bad("头像缩略图尺寸不正确");
            var output = new ByteArrayOutputStream();
            ImageIO.write(reader.read(0), "jpeg", output);
            return PREFIX + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (IOException | IllegalArgumentException ex) {
            throw bad("无法读取头像，请重新选择图片");
        } finally {
            reader.dispose();
        }
    }
}
