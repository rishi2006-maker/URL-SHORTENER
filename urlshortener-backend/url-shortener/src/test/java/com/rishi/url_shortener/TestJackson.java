package com.rishi.url_shortener;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rishi.url_shortener.dto.CachedLink;
import java.time.Instant;

public class TestJackson {
    public static void main(String[] args) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        
        CachedLink link = new CachedLink();
        link.setLinkId(1L);
        link.setLongUrl("https://example.com");
        link.setIsActive(true);
        link.setExpiresAt(Instant.now());
        link.setIsPrivate(false);
        link.setPasswordHash("hash");
        
        String json = mapper.writeValueAsString(link);
        System.out.println("JSON: " + json);
        
        CachedLink deserialized = mapper.readValue(json, CachedLink.class);
        System.out.println("Deserialized: " + deserialized.getLongUrl());
    }
}

