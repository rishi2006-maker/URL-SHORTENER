package com.rishi.url_shortener.service;

import com.rishi.url_shortener.dto.CachedLink;
import com.rishi.url_shortener.dto.CreateLinkRequest;
import com.rishi.url_shortener.dto.LinkResponse;
import com.rishi.url_shortener.dto.PagedResponse;
import com.rishi.url_shortener.dto.UpdateLinkRequest;
import com.rishi.url_shortener.entity.Link;
import com.rishi.url_shortener.entity.User;
import com.rishi.url_shortener.exception.*;
import com.rishi.url_shortener.repository.ClickEventRepository;
import com.rishi.url_shortener.repository.LinkAnalyticsDailyRepository;
import com.rishi.url_shortener.repository.LinkRepository;
import com.rishi.url_shortener.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.time.temporal.ChronoUnit;

/**
 * Core business logic for the URL shortener.
 * Handles link creation, retrieval, updates, deletion, and redirect resolution.
 * Integrates with Redis cache-aside for the redirect hot path.
 * Supports multi-tenancy: authenticated users own their links.
 */
@Service
@RequiredArgsConstructor
public class LinkService {

    private final LinkRepository linkRepository;
    private final LinkAnalyticsDailyRepository analyticsRepository;
    private final ClickEventRepository clickEventRepository;
    private final ShortCodeGenerator shortCodeGenerator;
    private final BCryptPasswordEncoder passwordEncoder;
    private final AnalyticsService analyticsService;
    private final LinkCacheService linkCacheService;
    private final UserRepository userRepository;

    @Value("${app.base-url}")
    private String baseUrl;

    @Value("${app.short-code.base-counter-start}")
    private long baseCounterStart;

    private static final int MAX_PAGE_SIZE = 100;

    // ────────────────────────────────────────────────────────────────
    //  Auth helper — resolves the currently authenticated User entity
    // ────────────────────────────────────────────────────────────────

    /**
     * Returns the currently authenticated User entity, or null if unauthenticated.
     */
    private User getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            return null;
        }
        String username = auth.getName();
        return userRepository.findByUsername(username).orElse(null);
    }

    /**
     * Enforces that the current user owns the given link.
     * Anonymous links (user == null) can be managed by anyone.
     * Owned links can only be managed by their owner.
     */
    private void enforceOwnership(Link link) {
        if (link.getUser() == null) {
            return; // Anonymous link — anyone can manage
        }
        User currentUser = getCurrentUser();
        if (currentUser == null || !currentUser.getId().equals(link.getUser().getId())) {
            throw new UnauthorizedAccessException("You do not have permission to modify this link");
        }
    }

    // ────────────────────────────────────────────────────────────────
    //  Create
    // ────────────────────────────────────────────────────────────────

    /**
     * Creates a new short link.
     * If an alias is provided, uses it as the short code (after checking uniqueness).
     * Otherwise, generates a Base62 code from the database ID + offset.
     * If isPrivate is true and a password is provided, the password is hashed with BCrypt.
     * If a user is authenticated, the link is owned by that user.
     */
    @Transactional
    public LinkResponse createLink(CreateLinkRequest request) {
        String alias = request.getAlias();

        // If user provided a custom alias, check uniqueness
        if (alias != null && !alias.isBlank()) {
            alias = alias.trim();
            if (linkRepository.existsByShortCode(alias)) {
                throw new AliasAlreadyExistsException(alias);
            }
        }

        // Calculate expiry
        Instant expiresAt = null;
        if (request.getExpiryDays() != null) {
            expiresAt = Instant.now().plus(request.getExpiryDays(), ChronoUnit.DAYS);
        }

        // Determine privacy and hash password if needed
        boolean isPrivate = Boolean.TRUE.equals(request.getIsPrivate());
        String passwordHash = null;

        if (isPrivate) {
            if (request.getPassword() == null || request.getPassword().isBlank()) {
                throw new IllegalArgumentException("Password is required for private links");
            }
            passwordHash = passwordEncoder.encode(request.getPassword());
        }

        // Resolve the currently authenticated user (may be null for anonymous)
        User currentUser = getCurrentUser();

        // Build and save entity
        Link link = Link.builder()
                .longUrl(request.getLongUrl().trim())
                .isActive(true)
                .clickCount(0L)
                .expiresAt(expiresAt)
                .isPrivate(isPrivate)
                .passwordHash(passwordHash)
                .user(currentUser)
                .build();

        if (alias != null && !alias.isBlank()) {
            // Custom alias — set it before saving
            link.setShortCode(alias);
            link = linkRepository.save(link);
        } else {
            // Auto-generate — save first to get the DB ID, then encode it
            link.setShortCode("_temp_"); // placeholder to satisfy NOT NULL
            link = linkRepository.save(link);

            String generatedCode = shortCodeGenerator.encode(link.getId() + baseCounterStart);
            link.setShortCode(generatedCode);
            link = linkRepository.save(link);
        }

        // Warm the cache with the newly created link
        linkCacheService.cacheLink(link.getShortCode(), CachedLink.fromEntity(link));

        return LinkResponse.fromEntity(link, baseUrl);
    }

    // ────────────────────────────────────────────────────────────────
    //  Redirect (hot path) — cache-aside pattern
    // ────────────────────────────────────────────────────────────────

    /**
     * Resolves a short code to the destination URL and increments the click count.
     * Uses Redis cache-aside: check cache first → DB on miss → populate cache.
     * Throws appropriate exceptions for not-found, expired, inactive, or password-protected links.
     *
     * @param shortCode the short code to resolve
     * @param password  optional password for private links (null for public links)
     * @param userAgent User-Agent header from the request
     * @param referer   Referer header from the request
     * @param clientIp  real client IP address (may be from X-Forwarded-For)
     * @param utmParams map of UTM marketing parameters from the query string
     * @return the destination long URL
     */
    @Transactional
    public String resolveAndTrack(String shortCode, String password,
                                   String userAgent, String referer,
                                   String clientIp, Map<String, String> utmParams) {

        // ── Cache-aside: try cache first ────────────────────────────
        CachedLink cached = linkCacheService.getCachedLink(shortCode);

        if (cached != null) {
            // Validate from cache
            if (!Boolean.TRUE.equals(cached.getIsActive())) {
                throw new LinkInactiveException(shortCode);
            }
            if (cached.isExpired()) {
                throw new LinkExpiredException(shortCode);
            }

            // Password check for private links
            if (Boolean.TRUE.equals(cached.getIsPrivate()) && cached.getPasswordHash() != null) {
                if (password == null || password.isBlank()) {
                    throw new PasswordRequiredException(shortCode);
                }
                if (!passwordEncoder.matches(password, cached.getPasswordHash())) {
                    throw new InvalidPasswordException(shortCode);
                }
            }

            // Atomic click increment (still goes to DB)
            linkRepository.incrementClickCount(shortCode);

            // Record async analytics
            analyticsService.recordClickAsync(cached.getLinkId(), userAgent, referer, clientIp, utmParams);

            return cached.getLongUrl();
        }

        // ── Cache miss: fall through to DB ──────────────────────────
        Link link = linkRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new LinkNotFoundException(shortCode));

        if (!link.getIsActive()) {
            throw new LinkInactiveException(shortCode);
        }

        if (link.isExpired()) {
            throw new LinkExpiredException(shortCode);
        }

        // Password check for private links
        if (Boolean.TRUE.equals(link.getIsPrivate()) && link.getPasswordHash() != null) {
            if (password == null || password.isBlank()) {
                throw new PasswordRequiredException(shortCode);
            }
            if (!passwordEncoder.matches(password, link.getPasswordHash())) {
                throw new InvalidPasswordException(shortCode);
            }
        }

        // Populate cache for next time
        linkCacheService.cacheLink(shortCode, CachedLink.fromEntity(link));

        // Atomic click increment (single UPDATE query, no read-modify-write race)
        linkRepository.incrementClickCount(shortCode);

        // Record async analytics to MongoDB (raw event) and PostgreSQL (daily aggregate)
        analyticsService.recordClickAsync(link.getId(), userAgent, referer, clientIp, utmParams);

        return link.getLongUrl();
    }

    // ────────────────────────────────────────────────────────────────
    //  Read — single link
    // ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public LinkResponse getLink(String shortCode) {
        Link link = linkRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new LinkNotFoundException(shortCode));
        return LinkResponse.fromEntity(link, baseUrl);
    }

    // ────────────────────────────────────────────────────────────────
    //  Read — all links (dashboard) — PAGINATED
    // ────────────────────────────────────────────────────────────────

    /**
     * Returns a paginated list of links for the authenticated user.
     * If the user is authenticated, only their links are returned.
     * If the user is unauthenticated, all anonymous links are returned.
     *
     * @param search optional search query (matches short code, URL, or title)
     * @param status optional status filter: "Active", "Expired", "Inactive", or null for all
     * @param sort   sort order: "newest" (default), "oldest", or "clicks"
     * @param page   zero-based page number
     * @param size   page size (max 100)
     */
    @Transactional(readOnly = true)
    public PagedResponse<LinkResponse> getAllLinks(String search, String status, String sort,
                                                    int page, int size) {
        // Clamp page size to prevent abuse
        size = Math.min(size, MAX_PAGE_SIZE);
        size = Math.max(size, 1);
        page = Math.max(page, 0);

        // Determine sort order
        Sort sortOrder = switch (sort != null ? sort.toLowerCase() : "newest") {
            case "oldest" -> Sort.by(Sort.Direction.ASC, "createdAt");
            case "clicks" -> Sort.by(Sort.Direction.DESC, "clickCount");
            default -> Sort.by(Sort.Direction.DESC, "createdAt");
        };

        Pageable pageable = PageRequest.of(page, size, sortOrder);
        Page<Link> linkPage;

        User currentUser = getCurrentUser();

        // Owner-scoped queries
        if (currentUser != null) {
            // Authenticated: show only this user's links
            if (search != null && !search.isBlank()) {
                linkPage = linkRepository.searchLinksByUser(currentUser, search.trim(), pageable);
            } else {
                linkPage = linkRepository.findAllByUser(currentUser, pageable);
            }
        } else {
            // Unauthenticated: show all links (backward compatibility)
            if (search != null && !search.isBlank()) {
                linkPage = linkRepository.searchLinks(search.trim(), pageable);
            } else {
                linkPage = linkRepository.findAll(pageable);
            }
        }

        // Status filter (applied in-memory on the current page — acceptable since page size ≤ 100)
        var content = linkPage.getContent().stream()
                .filter(l -> status == null || status.isBlank()
                        || "All".equalsIgnoreCase(status)
                        || matchesStatus(l, status))
                .map(l -> LinkResponse.fromEntity(l, baseUrl))
                .toList();

        return PagedResponse.<LinkResponse>builder()
                .content(content)
                .page(linkPage.getNumber())
                .size(linkPage.getSize())
                .totalElements(linkPage.getTotalElements())
                .totalPages(linkPage.getTotalPages())
                .build();
    }

    // ────────────────────────────────────────────────────────────────
    //  Update
    // ────────────────────────────────────────────────────────────────

    /**
     * Partially updates a link. Only non-null fields in the request are applied.
     * Supports toggling privacy and changing passwords.
     * Evicts the link from cache after update to maintain coherence.
     * Enforces ownership: only the link owner can update.
     */
    @Transactional
    public LinkResponse updateLink(String shortCode, UpdateLinkRequest request) {
        Link link = linkRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new LinkNotFoundException(shortCode));

        // Enforce ownership
        enforceOwnership(link);

        if (request.getTitle() != null) {
            link.setTitle(request.getTitle().trim());
        }

        if (request.getIsActive() != null) {
            link.setIsActive(request.getIsActive());
        }

        if (request.getIsPrivate() != null) {
            link.setIsPrivate(request.getIsPrivate());

            if (Boolean.TRUE.equals(request.getIsPrivate())) {
                // Switching to private — password required if not already set
                if (request.getPassword() != null && !request.getPassword().isBlank()) {
                    link.setPasswordHash(passwordEncoder.encode(request.getPassword()));
                } else if (link.getPasswordHash() == null) {
                    throw new IllegalArgumentException("Password is required when making a link private");
                }
                // else: keeping existing password
            } else {
                // Switching to public — clear password hash
                link.setPasswordHash(null);
            }
        } else if (request.getPassword() != null && !request.getPassword().isBlank()) {
            // Changing password on an already-private link
            if (Boolean.TRUE.equals(link.getIsPrivate())) {
                link.setPasswordHash(passwordEncoder.encode(request.getPassword()));
            }
        }

        link = linkRepository.save(link);

        // Evict stale cache entry
        linkCacheService.evictLink(shortCode);

        return LinkResponse.fromEntity(link, baseUrl);
    }

    // ────────────────────────────────────────────────────────────────
    //  Delete
    // ────────────────────────────────────────────────────────────────

    @Transactional
    @SuppressWarnings("null")
    public void deleteLink(String shortCode) {
        Link link = linkRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new LinkNotFoundException(shortCode));

        // Enforce ownership
        enforceOwnership(link);

        // Cascade delete: remove from PostgreSQL analytics
        analyticsRepository.deleteByLinkId(link.getId());
        // Cascade delete: remove raw click events from MongoDB
        clickEventRepository.deleteByLinkId(link.getId());
        // Finally, remove the link itself
        linkRepository.delete(link);

        // Evict from cache
        linkCacheService.evictLink(shortCode);
    }

    /**
     * Deletes multiple links by their short codes.
     * Continues even if some links fail to delete.
     */
    @Transactional
    public Map<String, Object> bulkDeleteLinks(List<String> shortCodes) {
        int deletedCount = 0;
        List<String> failedCodes = new ArrayList<>();

        for (String code : shortCodes) {
            try {
                deleteLink(code);
                deletedCount++;
            } catch (Exception e) {
                failedCodes.add(code);
            }
        }

        Map<String, Object> result = new HashMap<>();
        result.put("deleted", deletedCount);
        result.put("failed", failedCodes);
        return result;
    }

    // ────────────────────────────────────────────────────────────────
    //  Helpers
    // ────────────────────────────────────────────────────────────────

    private boolean matchesStatus(Link link, String status) {
        return switch (status.toLowerCase()) {
            case "active" -> link.getIsActive() && !link.isExpired();
            case "expired" -> link.getIsActive() && link.isExpired();
            case "inactive" -> !link.getIsActive();
            default -> true;
        };
    }
}
