/*
 * Copyright 2012-2025 CodeLibs Project and the Others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied. See the License for the specific language
 * governing permissions and limitations under the License.
 */
package org.codelibs.fess.suggest.index.contents;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;

/**
 * The rules that exclude a meaningless word, some of which depend on the language. Characters are checked by code points, so that a
 * surrogate pair is one character.
 */
class JapaneseFragmentFilter {

    /** The small tsu and the long vowel marks. The long vowel mark is a letter, so it is not excluded by the symbol rule. */
    private static final Set<Integer> SOKUON_CHOUON_CODE_POINTS = Set.of((int) 'ッ', (int) 'っ', (int) 'ー', (int) 'ｰ', (int) 'ｯ');

    /** The small kana and the long vowel marks. A Japanese word does not start with them. */
    private static final Set<Integer> SMALL_KANA_AND_CHOUON_CODE_POINTS =
            "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮーｧｨｩｪｫｯｬｭｮｰ".codePoints().boxed().collect(Collectors.toUnmodifiableSet());

    private final boolean latinShortEnabled;

    private final boolean singleHanEnabled;

    JapaneseFragmentFilter(final boolean latinShortEnabled, final boolean singleHanEnabled) {
        this.latinShortEnabled = latinShortEnabled;
        this.singleHanEnabled = singleHanEnabled;
    }

    /**
     * Finds the reason why the word of a document is excluded.
     * @param word The word, not blank
     * @param lang The language of the document, or null
     * @return The reason, or null if the word is kept
     */
    FragmentExclusion findExclusion(final String word, final String lang) {
        final FragmentExclusion languageIndependentReason = findLanguageIndependentExclusion(word);
        if (languageIndependentReason != null) {
            return languageIndependentReason;
        }
        // The length and head rules are for the Japanese analysis. For another language, whether such a string is a word is unknown.
        final boolean japaneseOrUnspecified = lang == null || lang.isEmpty() || "ja".equals(lang);
        if (!japaneseOrUnspecified) {
            return null;
        }
        final int[] codePoints = word.codePoints().toArray();
        if (codePoints.length == 1) {
            final int codePoint = codePoints[0];
            if (isAsciiLetterOrDigit(codePoint)) {
                return FragmentExclusion.ALPHANUMERIC_SHORT;
            }
            final Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
            if (script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA) {
                return FragmentExclusion.SINGLE_KANA;
            }
            if (singleHanEnabled && script == Character.UnicodeScript.HAN) {
                return FragmentExclusion.SINGLE_HAN;
            }
        }
        if (startsWithSmallKanaOrChouon(word)) {
            return FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD;
        }
        if (latinShortEnabled && codePoints.length == 2
                && Arrays.stream(codePoints).allMatch(JapaneseFragmentFilter::isAsciiLetterOrDigit)) {
            return FragmentExclusion.ALPHANUMERIC_SHORT;
        }
        return null;
    }

    /**
     * Finds the reason that is applied whatever the language is: only the small tsu and the long vowel marks, or no letter or digit.
     * An empty word consists only of them (vacuous truth), so it is excluded.
     * @param word The word
     * @return The reason, or null if the word is kept
     */
    static FragmentExclusion findLanguageIndependentExclusion(final String word) {
        if (isSokuonChouonOnly(word)) {
            return FragmentExclusion.SOKUON_CHOUON_ONLY;
        }
        if (AnalyzeTokens.hasNoLetterOrDigit(word)) {
            return FragmentExclusion.SYMBOL_ONLY;
        }
        return null;
    }

    /**
     * Returns true if the word consists only of the small tsu and the long vowel marks.
     * @param word The word
     * @return True for such a word, and for an empty word
     */
    static boolean isSokuonChouonOnly(final String word) {
        return word.codePoints().allMatch(SOKUON_CHOUON_CODE_POINTS::contains);
    }

    // Such a word lacks its head (for example ゃんぴおんず of ちゃんぴおんず). ん is not included, because some proper nouns start with it.
    private static boolean startsWithSmallKanaOrChouon(final String word) {
        return SMALL_KANA_AND_CHOUON_CODE_POINTS.contains(word.codePointAt(0));
    }

    // Full-width letters and digits are already converted to ASCII by the char filter, so only ASCII is checked.
    private static boolean isAsciiLetterOrDigit(final int codePoint) {
        return codePoint < 0x80 && Character.isLetterOrDigit(codePoint);
    }
}
