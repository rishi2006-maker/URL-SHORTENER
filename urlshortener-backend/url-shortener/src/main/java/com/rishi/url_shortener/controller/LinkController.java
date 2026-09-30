package com.rishi.url_shortener.controller;

import com.rishi.url_shortener.dto.CreateLinkRequest;
import com.rishi.url_shortener.dto.LinkResponse;
import com.rishi.url_shortener.dto.PagedResponse;
import com.rishi.url_shortener.dto.UpdateLinkRequest;
import com.rishi.url_shortener.dto.LinkStatsResponse;
import com.rishi.url_shortener.dto.BulkDeleteRequest;
import com.rishi.url_shortener.service.AnalyticsService;
import com.rishi.url_shortener.service.LinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;

/**
 * REST API controller for managing short links.
 * All endpoints are under /api/links.
 */
@RestController
@RequestMapping("/api/links")
@RequiredArgsConstructor
@Tag(name = "Links", description = "CRUD operations for short links")
public class LinkController {

    private final LinkService linkService;
    private final AnalyticsService analyticsService;

    /**
     * Create a new short link.
     *
     * POST /api/links
     * Body: { "longUrl": "...", "alias": "...", "expiryDays": 7 }
     */
    @PostMapping
    @Operation(summary = "Create a new short link",
               description = "Creates a shortened URL. Optionally specify a custom alias, expiry, and password protection.")
    @ApiResponse(responseCode = "201", description = "Link created successfully")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "409", description = "Alias already exists")
    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
    public ResponseEntity<LinkResponse> createLink(@Valid @RequestBody CreateLinkRequest request) {
        LinkResponse response = linkService.createLink(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * List all links for the dashboard (paginated).
     *
     * GET /api/links?search=...&status=Active&sort=newest&page=0&size=20
     */
    @GetMapping
    @Operation(summary = "List all links (paginated)",
               description = "Returns a paginated list of links with optional search, status filter, and sort order.")
    @ApiResponse(responseCode = "200", description = "Links retrieved successfully")
    public ResponseEntity<PagedResponse<LinkResponse>> getAllLinks(
            @Parameter(description = "Search query matching short code, URL, or title")
            @RequestParam(required = false) String search,
            @Parameter(description = "Status filter: Active, Expired, Inactive, or All")
            @RequestParam(required = false) String status,
            @Parameter(description = "Sort order: newest, oldest, or clicks")
            @RequestParam(required = false, defaultValue = "newest") String sort,
            @Parameter(description = "Page number (zero-based)")
            @RequestParam(required = false, defaultValue = "0") int page,
            @Parameter(description = "Page size (max 100)")
            @RequestParam(required = false, defaultValue = "20") int size
    ) {
        PagedResponse<LinkResponse> links = linkService.getAllLinks(search, status, sort, page, size);
        return ResponseEntity.ok(links);
    }

    /**
     * Get a single link by its short code.
     *
     * GET /api/links/{code}
     */
    @GetMapping("/{code}")
    @Operation(summary = "Get a link by short code")
    @ApiResponse(responseCode = "200", description = "Link found")
    @ApiResponse(responseCode = "404", description = "Link not found")
    public ResponseEntity<LinkResponse> getLink(@PathVariable String code) {
        LinkResponse response = linkService.getLink(code);
        return ResponseEntity.ok(response);
    }

    /**
     * Partially update a link (title and/or active status).
     *
     * PATCH /api/links/{code}
     * Body: { "title": "...", "isActive": false }
     */
    @PatchMapping("/{code}")
    @Operation(summary = "Update a link",
               description = "Partially updates a link's title, active status, or privacy settings.")
    @ApiResponse(responseCode = "200", description = "Link updated successfully")
    @ApiResponse(responseCode = "404", description = "Link not found")
    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
    public ResponseEntity<LinkResponse> updateLink(
            @PathVariable String code,
            @Valid @RequestBody UpdateLinkRequest request
    ) {
        LinkResponse response = linkService.updateLink(code, request);
        return ResponseEntity.ok(response);
    }

    /**
     * Delete a link permanently.
     *
     * DELETE /api/links/{code}
     */
    @DeleteMapping("/{code}")
    @Operation(summary = "Delete a link permanently")
    @ApiResponse(responseCode = "204", description = "Link deleted")
    @ApiResponse(responseCode = "404", description = "Link not found")
    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
    public ResponseEntity<Void> deleteLink(@PathVariable String code) {
        linkService.deleteLink(code);
        return ResponseEntity.noContent().build();
    }

    /**
     * Get aggregated daily analytics stats for a specific link.
     *
     * GET /api/links/{code}/stats
     */
    @GetMapping("/{code}/stats")
    @Operation(summary = "Get link analytics",
               description = "Returns aggregated daily click statistics for a link.")
    @ApiResponse(responseCode = "200", description = "Stats retrieved successfully")
    @ApiResponse(responseCode = "404", description = "Link not found")
    public ResponseEntity<List<LinkStatsResponse>> getLinkStats(@PathVariable String code) {
        List<LinkStatsResponse> stats = analyticsService.getStats(code);
        return ResponseEntity.ok(stats);
    }

    /**
     * Bulk delete multiple links by their short codes.
     *
     * POST /api/links/bulk-delete
     */
    @PostMapping("/bulk-delete")
    @Operation(summary = "Bulk delete links")
    @ApiResponse(responseCode = "200", description = "Links deleted")
    public ResponseEntity<Map<String, Object>> bulkDeleteLinks(@Valid @RequestBody BulkDeleteRequest request) {
        Map<String, Object> result = linkService.bulkDeleteLinks(request.getCodes());
        return ResponseEntity.ok(result);
    }

    /**
     * Export aggregated daily analytics stats for a specific link as CSV.
     *
     * GET /api/links/{code}/stats/export
     */
    @GetMapping(value = "/{code}/stats/export", produces = "text/csv")
    @Operation(summary = "Export link analytics as CSV")
    @ApiResponse(responseCode = "200", description = "CSV file downloaded")
    @ApiResponse(responseCode = "404", description = "Link not found")
    public ResponseEntity<Resource> exportLinkStatsCsv(@PathVariable String code) {
        Resource csvResource = analyticsService.exportStatsToCsv(code);
        
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"stats-" + code + ".csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csvResource);
    }
}
