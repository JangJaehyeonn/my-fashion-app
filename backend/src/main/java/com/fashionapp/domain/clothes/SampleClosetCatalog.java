package com.fashionapp.domain.clothes;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * FR-32: the fixed sample closet (8 pieces) and its illustrations, read once from
 * {@code resources/sample-closet/sample-closet.json} and {@code <key>.png}. The PNGs are flat illustrations drawn by
 * {@code tools/sample_closet/draw_images.py} (no photos). See docs/adr/0025-sample-closet.md.
 */
@Component
public class SampleClosetCatalog {

    static final String DIR = "sample-closet/";
    static final String CONTENT_TYPE = "image/png";

    /** One sample piece with the attributes it is created with and its illustration bytes. */
    public record Item(String key, ClothesCategory category, String color, String name, String fit, String material,
                       String pattern, ClothesSeason season, byte[] image) {

        ClothesClassification classification() {
            return new ClothesClassification(category, color, name, fit, material, pattern, season);
        }
    }

    record File(int version, List<Entry> items) {
    }

    record Entry(String key, String category, String color, String name, String fit, String material,
                 String pattern, String season) {
    }

    private final List<Item> items;

    public SampleClosetCatalog(ObjectMapper objectMapper) {
        this.items = load(objectMapper);
    }

    public List<Item> items() {
        return items;
    }

    static List<Item> load(ObjectMapper objectMapper) {
        try (InputStream in = new ClassPathResource(DIR + "sample-closet.json").getInputStream()) {
            File file = objectMapper.readValue(in, File.class);
            return file.items().stream().map(SampleClosetCatalog::toItem).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("sample closet catalog cannot be read", e);
        }
    }

    private static Item toItem(Entry entry) {
        ClothesCategory category = ClothesCategory.parseAssignable(entry.category())
                .orElseThrow(() -> new IllegalStateException("bad sample category: " + entry.category()));
        ClothesSeason season = ClothesSeason.parse(entry.season()).orElse(null);
        return new Item(entry.key(), category, entry.color(), entry.name(), entry.fit(), entry.material(),
                entry.pattern(), season, image(entry.key()));
    }

    private static byte[] image(String key) {
        try (InputStream in = new ClassPathResource(DIR + key + ".png").getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("sample closet image missing: " + key, e);
        }
    }
}
