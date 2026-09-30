package com.rishi.url_shortener.controller;

import com.rishi.url_shortener.service.LinkService;
import com.rishi.url_shortener.service.QrCodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

/**
 * Serves locally-generated QR code images for short links.
 * <p>
 * QR codes are generated on-the-fly using ZXing (~1ms per request).
 * Response includes a 24-hour cache-control header since QR codes
 * for a given short URL never change — the browser and CDN can cache them.
 */
@RestController
@RequestMapping("/api/links")
@RequiredArgsConstructor
@Tag(name = "QR Code", description = "QR code generation for short links")
public class QrCodeController {

    private final QrCodeService qrCodeService;
    private final LinkService linkService;

    @Value("${app.base-url}")
    private String baseUrl;

    /**
     * GET /api/links/{code}/qr?size=200 → PNG image of the QR code.
     * <p>
     * Validates the link exists before generating the QR code.
     * Returns the image with a 24-hour cache-control header.
     *
     * @param code the short code
     * @param size optional QR image size in pixels (default 200, range 50–1000)
     */
    @GetMapping(value = "/{code}/qr", produces = MediaType.IMAGE_PNG_VALUE)
    @Operation(summary = "Generate QR code for a short link",
               description = "Returns a PNG image of the QR code encoding the full short URL.")
    @ApiResponse(responseCode = "200", description = "QR code image")
    @ApiResponse(responseCode = "404", description = "Link not found")
    @ApiResponse(responseCode = "500", description = "QR generation failed")
    public ResponseEntity<byte[]> getQrCode(
            @Parameter(description = "The short code")
            @PathVariable String code,
            @Parameter(description = "Image size in pixels (50–1000, default 200)")
            @RequestParam(required = false, defaultValue = "200") int size
    ) {
        // Validate link exists — throws LinkNotFoundException (→ 404) if not
        linkService.getLink(code);

        try {
            String fullUrl = baseUrl + "/" + code;
            byte[] imageBytes = qrCodeService.generateQrCode(fullUrl, size);

            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .cacheControl(CacheControl.maxAge(Duration.ofHours(24)).cachePublic())
                    .contentLength(imageBytes.length)
                    .body(imageBytes);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}
