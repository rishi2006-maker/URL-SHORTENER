package com.rishi.url_shortener.service;

import org.springframework.stereotype.Component;

/**
 * Generates short codes using Base62 encoding of numeric IDs.
 * <p>
 * This is the same algorithm used by the frontend (lib/base62.js).
 * IDs start at 100,000,000 so the first code is already 5+ characters.
 */
@Component
public class ShortCodeGenerator {

    private static final String BASE62_CHARS =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    /**
     * Base62-encode a numeric ID into a short alphanumeric string.
     *
     * @param id positive long value (typically the database auto-increment ID + offset)
     * @return 5-7 character Base62 string
     */
    public String encode(long id) {
        if (id == 0) {
            return String.valueOf(BASE62_CHARS.charAt(0));
        }

        StringBuilder result = new StringBuilder();
        long num = id;

        while (num > 0) {
            result.insert(0, BASE62_CHARS.charAt((int) (num % 62)));
            num /= 62;
        }

        return result.toString();
    }
}
