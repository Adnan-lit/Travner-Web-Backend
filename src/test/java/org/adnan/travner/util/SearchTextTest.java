package org.adnan.travner.util;

import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class SearchTextTest {

    @Test
    void escapesRegexMetacharactersSoInputMatchesLiterally() {
        String pattern = SearchText.literal("(a+)+$ .* Cox's [Bazar]");

        assertThat(Pattern.compile(pattern, Pattern.CASE_INSENSITIVE).matcher("x (A+)+$ .* cox's [bazar] y").find())
                .isTrue();
        assertThat(Pattern.compile(pattern).matcher("aaaa").find()).isFalse();
    }

    @Test
    void plainWordsAreUnchanged() {
        assertThat(SearchText.literal("  Sundarbans ")).isEqualTo("Sundarbans");
    }

    @Test
    void handlesNullAndCapsLength() {
        assertThat(SearchText.literal(null)).isEmpty();
        assertThat(SearchText.literal("a".repeat(500))).hasSize(SearchText.MAX_LENGTH);
    }
}
