package com.aiinterview.platform.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LevelRankTest {

    @Test
    void rankTreatsCatalogAndProfileSpellingsAsSameLevel() {
        // Catalog seed ghi MID, hồ sơ người dùng ghi MIDDLE — phải cùng hạng để không báo lệch giả
        assertThat(LevelRank.rank("MID")).isEqualTo(LevelRank.rank("middle"));
        assertThat(LevelRank.rank(" Senior ")).isEqualTo(LevelRank.rank("SENIOR"));
        assertThat(LevelRank.rank("Fresher")).isEqualTo(LevelRank.rank("JUNIOR"));
    }

    @Test
    void rankOrdersLevelsFromInternToPrincipal() {
        assertThat(LevelRank.rank("INTERN")).isLessThan(LevelRank.rank("JUNIOR"));
        assertThat(LevelRank.rank("JUNIOR")).isLessThan(LevelRank.rank("MID"));
        assertThat(LevelRank.rank("MID")).isLessThan(LevelRank.rank("SENIOR"));
        assertThat(LevelRank.rank("SENIOR")).isLessThan(LevelRank.rank("LEAD"));
    }

    @Test
    void rankReturnsNullForUnknownOrBlankLevel() {
        assertThat(LevelRank.rank(null)).isNull();
        assertThat(LevelRank.rank("   ")).isNull();
        assertThat(LevelRank.rank("EXPERT")).isNull();
    }

    @Test
    void gapIsPositiveWhenPositionIsAboveTargetLevel() {
        // Vị trí SENIOR so với mục tiêu MIDDLE: cần lên một bậc
        assertThat(LevelRank.gap("SENIOR", "MIDDLE")).isEqualTo(1);
        assertThat(LevelRank.gap("SENIOR", "INTERN")).isEqualTo(3);
    }

    @Test
    void gapIsZeroOrNegativeWhenPositionIsAtOrBelowTarget() {
        assertThat(LevelRank.gap("MID", "MIDDLE")).isZero();
        assertThat(LevelRank.gap("JUNIOR", "SENIOR")).isEqualTo(-2);
    }

    @Test
    void gapIsNullWhenEitherLabelIsUnreadable() {
        assertThat(LevelRank.gap(null, "MIDDLE")).isNull();
        assertThat(LevelRank.gap("SENIOR", null)).isNull();
        assertThat(LevelRank.gap("SENIOR", "EXPERT")).isNull();
    }
}
