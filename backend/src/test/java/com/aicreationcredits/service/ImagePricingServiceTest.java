package com.aicreationcredits.service;

import com.aicreationcredits.vo.ImageEstimateVO;
import com.aicreationcredits.entity.ImageTask;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImagePricingServiceTest {

    private final ObjectMapper json = new ObjectMapper();

    @ParameterizedTest
    @CsvSource({"0,1,50", "1,2,63", "2,3,75", "3,4,100", "4,4,100"})
    void roundsOnlyTheFinalPrice(int score, int level, int price) {
        JsonNode scores = json.valueToTree(new int[]{score, score, score, score, score});
        int actual = ImagePricingService.complexity(scores, "短提示词");
        ImageEstimateVO quote = ImagePricingService.calculate(50, actual, new ImageTask());
        assertEquals(level, actual);
        assertEquals(price, quote.getCostPoints());
    }

    @Test
    void chargesReferencesOnceAndRoundsAfterBothMultipliers() {
        ImageTask task = new ImageTask();
        task.setQuality("2K");
        task.setImageCount(4);
        task.setReferencePoints(10);
        ImageEstimateVO quote = ImagePricingService.calculate(50, 3, task);
        assertEquals(113, quote.getUnitPoints());
        assertEquals(462, quote.getCostPoints());
        assertEquals(94, ImagePricingService.calculate(50, 2, task).getUnitPoints());
    }

    @Test
    void weightsSubjectsAndScenesMoreThanText() throws Exception {
        assertEquals(4, ImagePricingService.complexity(json.readTree("[3,4,3,4,0]"), "雨夜"));
        assertEquals(1, ImagePricingService.complexity(json.readTree("[0,0,0,0,4]"), "海报"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "[1,1,1,1]", "[1,2,0,0,5]", "[0,-1,1,0,0]", "[0,1.2,0,0,0]"})
    void invalidScoresUseOriginalCharacterCount(String raw) throws Exception {
        assertEquals(2, ImagePricingService.complexity(json.readTree(raw), "🌸".repeat(100)));
        assertEquals(3, ImagePricingService.complexity(null, "光".repeat(101)));
        assertEquals(4, ImagePricingService.complexity(null, "光".repeat(201)));
    }

    @Test
    void marksFallbackPricingWhenScoresMissing() {
        ImageTask task = new ImageTask();
        task.setPrompt("🌸".repeat(100));

        ImageEstimateVO quote = ImagePricingService.calculateWithLevel(50, null, task);

        assertTrue(quote.isFallbackPricing());
        assertEquals(2, quote.getComplexityLevel());
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "[1,1,1,1]", "[1,2,0,0,5]", "[0,-1,1,0,0]", "[0,1.2,0,0,0]"})
    void marksFallbackPricingWhenScoresInvalid(String raw) throws Exception {
        ImageTask task = new ImageTask();
        task.setPrompt("光".repeat(101));

        ImageEstimateVO quote = ImagePricingService.calculateWithLevel(50, ImagePricingService.scoredLevel(json.readTree(raw)), task);

        assertTrue(quote.isFallbackPricing());
        assertEquals(3, quote.getComplexityLevel());
    }

    @Test
    void doesNotMarkFallbackPricingWhenScoresValid() throws Exception {
        ImageTask task = new ImageTask();
        task.setPrompt("雨夜");

        ImageEstimateVO quote = ImagePricingService.calculateWithLevel(50, ImagePricingService.scoredLevel(json.readTree("[3,4,3,4,0]")), task);

        assertFalse(quote.isFallbackPricing());
        assertEquals(4, quote.getComplexityLevel());
    }
}
