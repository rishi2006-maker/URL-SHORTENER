package com.rishi.url_shortener.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

/**
 * Generates QR code images locally using ZXing.
 * <p>
 * <b>Why local generation</b>: The previous implementation depended on
 * {@code api.qrserver.com} — an external API that adds network latency
 * to every response and breaks entirely if the service goes down.
 * Local generation is ~1ms, zero network cost, zero external dependency.
 * <p>
 * <b>Performance</b>:
 * <ul>
 *   <li>QRCodeWriter is stateless and thread-safe — safe for concurrent use</li>
 *   <li>Hints map is a static constant — allocated once, never garbage collected</li>
 *   <li>PNG encoding writes directly to ByteArrayOutputStream — no temp files</li>
 *   <li>Typical generation time: &lt;2ms for 200×200 PNG</li>
 * </ul>
 */
@Service
public class QrCodeService {

    private static final String IMAGE_FORMAT = "PNG";
    private static final int DEFAULT_SIZE = 200;
    private static final int MAX_SIZE = 1000;
    private static final int MIN_SIZE = 50;

    /** ZXing encoding hints — allocated once, reused for every QR generation. */
    private static final Map<EncodeHintType, Object> HINTS = Map.of(
            EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN, 1,
            EncodeHintType.CHARACTER_SET, "UTF-8"
    );

    private final QRCodeWriter qrCodeWriter = new QRCodeWriter();

    /**
     * Generates a QR code PNG image for the given text content.
     *
     * @param content the text to encode (typically a full short URL)
     * @param size    the width and height in pixels (clamped to 50–1000)
     * @return PNG image bytes
     * @throws WriterException if ZXing encoding fails
     * @throws IOException     if PNG stream writing fails
     */
    public byte[] generateQrCode(String content, int size) throws WriterException, IOException {
        int clampedSize = Math.max(MIN_SIZE, Math.min(size, MAX_SIZE));

        BitMatrix bitMatrix = qrCodeWriter.encode(content, BarcodeFormat.QR_CODE,
                clampedSize, clampedSize, HINTS);

        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            MatrixToImageWriter.writeToStream(bitMatrix, IMAGE_FORMAT, outputStream);
            return outputStream.toByteArray();
        }
    }

    /**
     * Generates a QR code PNG image with the default size (200×200).
     *
     * @param content the text to encode
     * @return PNG image bytes
     */
    public byte[] generateQrCode(String content) throws WriterException, IOException {
        return generateQrCode(content, DEFAULT_SIZE);
    }
}
