package com.aicreationcredits.service.community;

import com.aicreationcredits.mapper.FeedMapper.Candidate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FeedServiceTest {
    @Test
    void mixesPersonalHotAndNewAndKeepsPagingStable() {
        List<Candidate> rows = new ArrayList<>();
        for (int i = 1; i <= 60; i++) {
            Candidate row = new Candidate();
            row.setId(i);
            row.setAffinity(i <= 20 ? 5 : 0);
            row.setPersonalRank(i);
            row.setHotRank(i > 20 ? i - 20 : i + 40);
            row.setNewRank(i > 40 ? i - 40 : i + 20);
            rows.add(row);
        }
        List<Long> first = Recommendations.mix(rows, 0, 20);
        assertEquals(10, first.stream().filter(i -> i <= 20).count());
        assertEquals(6, first.stream().filter(i -> i > 20 && i <= 40).count());
        assertEquals(4, first.stream().filter(i -> i > 40).count());
        first.addAll(Recommendations.mix(rows, 20, 20));
        assertEquals(Recommendations.mix(rows, 0, 40), first);
        assertEquals(40, new HashSet<>(first).size());
    }

    @Test
    void aGuestCanExhaustOverlappingHotAndNewListsWithoutDuplicates() {
        List<Candidate> rows = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            Candidate row = new Candidate();
            row.setId(i);
            row.setNewRank(i);
            row.setHotRank(i);
            rows.add(row);
        }
        assertEquals(List.of(1L, 2L, 3L, 4L), Recommendations.mix(rows, 0, 20));
        assertTrue(Recommendations.mix(rows, 4, 20).isEmpty());
    }
}
