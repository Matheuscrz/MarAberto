package com.maraberto.media;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.maraberto.media.application.ImageNormalizer;
import com.maraberto.media.domain.InvalidImageException;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;

class ImageNormalizerTests {

    private final ImageNormalizer normalizer = new ImageNormalizer();

    @Test
    void rejectsDecompressionBombBeforeDecodingPixels() {
        // Cabeçalho PNG válido declarando 10.000 x 10.000 pixels (100 MP > 40 MP)
        // com menos de 100 bytes no payload.
        byte[] bombHeaderPng = buildMinimalPngHeader(10_000, 10_000);

        assertThatThrownBy(() -> normalizer.normalize(bombHeaderPng))
                .isInstanceOf(InvalidImageException.class)
                .hasMessageContaining("grande demais");
    }

    private static byte[] buildMinimalPngHeader(int width, int height) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Assinatura PNG
        out.writeBytes(new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10});
        // Chunk IHDR (13 bytes)
        ByteBuffer ihdr = ByteBuffer.allocate(13);
        ihdr.putInt(width);
        ihdr.putInt(height);
        ihdr.put((byte) 8); // bit depth
        ihdr.put((byte) 2); // RGB
        ihdr.put((byte) 0); // compression
        ihdr.put((byte) 0); // filter
        ihdr.put((byte) 0); // interlace
        writeChunk(out, "IHDR", ihdr.array());
        writeChunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
        ByteBuffer len = ByteBuffer.allocate(4).putInt(data.length);
        out.writeBytes(len.array());
        byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.writeBytes(typeBytes);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }
}
