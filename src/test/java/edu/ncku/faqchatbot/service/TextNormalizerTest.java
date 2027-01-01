package edu.ncku.faqchatbot.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextNormalizerTest {

    @Test
    void convertsSimplifiedCharactersAndCommonPhrasesToTraditional() {
        assertThat(TextNormalizer.normalize("校学士如何申请")).isEqualTo("校學士如何申請");
        assertThat(TextNormalizer.normalize("成绩单遗失怎么办")).isEqualTo("成績單遺失怎麼辦");
        assertThat(TextNormalizer.normalize("数位学生证挂失")).isEqualTo("數位學生證掛失");
        assertThat(TextNormalizer.normalize("准备学习计划书")).isEqualTo("準備學習計畫書");
        assertThat(TextNormalizer.normalize("复杂的关系")).isEqualTo("複雜的關係");
    }

    @Test
    void appliesNfkcAndDropsFormatCharacters() {
        assertThat(TextNormalizer.normalize("校\u200B學\u202E士\uFEFF")).isEqualTo("校學士");
        assertThat(TextNormalizer.normalize("ＡＢＣ　１２３")).isEqualTo("ABC 123");
    }

    @Test
    void compactRemovesSpacesPunctuationAndFormatCharacters() {
        assertThat(TextNormalizer.compact("雙 主修／輔系，可以\u200B一起申請嗎？"))
                .isEqualTo("雙主修輔系可以一起申請嗎");
        assertThat(TextNormalizer.compact("双主修")).isEqualTo("雙主修");
        assertThat(TextNormalizer.compact(null)).isEmpty();
    }
}
