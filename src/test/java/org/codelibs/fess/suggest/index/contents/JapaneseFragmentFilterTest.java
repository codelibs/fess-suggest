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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.codelibs.fess.suggest.index.contents.DefaultContentsParser.FragmentExclusion;
import org.junit.Test;

public class JapaneseFragmentFilterTest {

    private final JapaneseFragmentFilter filter = new JapaneseFragmentFilter(false, false);

    private final JapaneseFragmentFilter filterWithOptionalRules = new JapaneseFragmentFilter(true, true);

    @Test
    public void test_languageIndependentRules_takePrecedence() {
        // Also a single kana and a head with a long vowel mark.
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, filter.findExclusion("っ", "ja"));
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, filter.findExclusion("ーー", "en"));
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, filter.findExclusion("", "ja"));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, filter.findExclusion("・", "ja"));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, filter.findExclusion("😀", "en"));
    }

    @Test
    public void test_lengthAndHeadRules_areForJapaneseOrUnspecified() {
        for (final String lang : new String[] { "ja", null, "" }) {
            assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, filter.findExclusion("a", lang));
            assertEquals(FragmentExclusion.SINGLE_KANA, filter.findExclusion("あ", lang));
            assertEquals(FragmentExclusion.SINGLE_KANA, filter.findExclusion("ゃ", lang));
            assertEquals(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD, filter.findExclusion("ゃんぴおんず", lang));
        }
        assertNull(filter.findExclusion("a", "en"));
        assertNull(filter.findExclusion("あ", "en"));
        assertNull(filter.findExclusion("ゃんぴおんず", "en"));
        assertNull(filter.findExclusion("んじゃめな", "ja"));
    }

    @Test
    public void test_optionalRules() {
        assertNull(filter.findExclusion("月", "ja"));
        assertNull(filter.findExclusion("jp", "ja"));
        assertEquals(FragmentExclusion.SINGLE_HAN, filterWithOptionalRules.findExclusion("月", "ja"));
        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, filterWithOptionalRules.findExclusion("jp", "ja"));
        assertNull(filterWithOptionalRules.findExclusion("月", "en"));
        assertNull(filterWithOptionalRules.findExclusion("jp", "en"));
    }

    @Test
    public void test_latinShortRule_doesNotEnableSingleHanRule() {
        final JapaneseFragmentFilter latinShortFilter = new JapaneseFragmentFilter(true, false);

        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, latinShortFilter.findExclusion("jp", "ja"));
        assertNull(latinShortFilter.findExclusion("月", "ja"));
    }

    @Test
    public void test_surrogatePair_isOneCharacter() {
        assertEquals(FragmentExclusion.SINGLE_HAN, filterWithOptionalRules.findExclusion("𠮷", "ja"));
        assertNull(filterWithOptionalRules.findExclusion("𠮷野", "ja"));
    }

    @Test
    public void test_searchWords_areNotExcludedByLengthOrHead() {
        assertNull(JapaneseFragmentFilter.findLanguageIndependentExclusion("a"));
        assertNull(JapaneseFragmentFilter.findLanguageIndependentExclusion("月"));
        assertNull(JapaneseFragmentFilter.findLanguageIndependentExclusion("ゃんぴおんず"));
        assertEquals(FragmentExclusion.SOKUON_CHOUON_ONLY, JapaneseFragmentFilter.findLanguageIndependentExclusion("ッ"));
        assertEquals(FragmentExclusion.SYMBOL_ONLY, JapaneseFragmentFilter.findLanguageIndependentExclusion("!?"));
    }
}
