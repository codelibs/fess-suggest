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
    public void test_lengthAndHeadRules() {
        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, filter.findExclusion("a"));
        assertEquals(FragmentExclusion.SINGLE_KANA, filter.findExclusion("あ"));
        assertEquals(FragmentExclusion.SINGLE_KANA, filter.findExclusion("ゃ"));
        assertEquals(FragmentExclusion.SMALL_KANA_OR_CHOUON_HEAD, filter.findExclusion("ゃんぴおんず"));
        assertNull(filter.findExclusion("んじゃめな"));
    }

    @Test
    public void test_optionalRules() {
        assertNull(filter.findExclusion("月"));
        assertNull(filter.findExclusion("jp"));
        assertEquals(FragmentExclusion.SINGLE_HAN, filterWithOptionalRules.findExclusion("月"));
        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, filterWithOptionalRules.findExclusion("jp"));
    }

    @Test
    public void test_latinShortRule_doesNotEnableSingleHanRule() {
        final JapaneseFragmentFilter latinShortFilter = new JapaneseFragmentFilter(true, false);

        assertEquals(FragmentExclusion.ALPHANUMERIC_SHORT, latinShortFilter.findExclusion("jp"));
        assertNull(latinShortFilter.findExclusion("月"));
    }

    @Test
    public void test_surrogatePair_isOneCharacter() {
        assertEquals(FragmentExclusion.SINGLE_HAN, filterWithOptionalRules.findExclusion("𠮷"));
        assertNull(filterWithOptionalRules.findExclusion("𠮷野"));
    }
}
